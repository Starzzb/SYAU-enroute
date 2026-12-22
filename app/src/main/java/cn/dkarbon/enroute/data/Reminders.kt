package cn.dkarbon.enroute.data

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import cn.dkarbon.enroute.MainActivity
import cn.dkarbon.enroute.R
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * 上课提醒：AlarmManager 精确闹钟负责投递，WorkManager 每天只负责补齐 7 天滚动窗口。
 * 不使用前台服务，也不保留常驻通知：到点时由系统闹钟唤醒 [ReminderReceiver] 投递，
 * 投递后进程可以随时被系统回收。
 *
 * 课前 60 / 30 分钟各一次；Android 12+ 未授「闹钟和提醒」时退化为非精确闹钟。
 * 旧版 WorkManager 的单次提醒不再发通知（[ReminderWorker] 仅作升级兼容的空任务），
 * 所以升级后不会和闹钟重复提醒，也不会补发堆积的旧通知。
 */
object Reminders {
    const val CHANNEL_ID = "class_reminder"
    private const val DAILY_WORK = "reminder-daily"
    private const val ALARM_PREFS = "enroute_reminder_alarms"
    private const val KEY_ALARM_IDS = "scheduled_ids"
    private const val SCHEME = "enroute"
    private const val HOST = "reminder"
    private const val LEGACY_GUARD_CHANNEL = "reminder_guard"
    private const val LEGACY_GUARD_NOTIFICATION_ID = 4071

    val LEADS_MIN: List<Int> = ReminderPlanner.LEADS_MIN

    private fun alarmPrefs(ctx: Context) =
        ctx.getSharedPreferences(ALARM_PREFS, Context.MODE_PRIVATE)

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = ctx.getSystemService(NotificationManager::class.java) ?: return
        cleanupLegacyGuard(mgr)
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "上课提醒",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "课前 60 / 30 分钟各提醒一次"
            },
        )
    }

    /**
     * 旧版曾用前台服务维持进程，留下过「提醒后台守护」通道和常驻通知。
     * 新版不再启动该服务；升级后顺手把旧通道与通知清掉，通知栏只留真正的上课提醒。
     */
    private fun cleanupLegacyGuard(mgr: NotificationManager) {
        mgr.cancel(LEGACY_GUARD_NOTIFICATION_ID)
        if (mgr.getNotificationChannel(LEGACY_GUARD_CHANNEL) != null) {
            mgr.deleteNotificationChannel(LEGACY_GUARD_CHANNEL)
        }
    }

    fun canNotify(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    /** Android 12+ 必须能在系统设置里开启精确闹钟；未开启仍可提醒，但系统可能延迟。 */
    fun canScheduleExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return false
        return am.canScheduleExactAlarms()
    }

    private fun uriFor(id: String): Uri =
        Uri.Builder().scheme(SCHEME).authority(HOST).appendPath(id).build()

    private fun pending(ctx: Context, id: String): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_REMINDER
            data = uriFor(id)
        }
        return PendingIntent.getBroadcast(
            ctx,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun scheduledIds(ctx: Context): Set<String> =
        alarmPrefs(ctx).getStringSet(KEY_ALARM_IDS, emptySet())?.toSet().orEmpty()

    private fun cancelScheduled(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        scheduledIds(ctx).forEach { id -> am?.cancel(pending(ctx, id)) }
        alarmPrefs(ctx).edit().putStringSet(KEY_ALARM_IDS, emptySet()).apply()
    }

    /**
     * 重排未来 7 天。旧闹钟按记录的 id 逐条取消，随后整套替换；
     * 不使用 cancelAllWorkByTag，避免每日续排任务把自己取消掉。
     */
    fun reschedule(
        ctx: Context,
        tt: Timetable,
        week: Int?,
        enabled: Boolean = true,
    ): Int {
        cancelScheduled(ctx)
        if (!enabled || tt.courses.isEmpty()) return 0

        val events = ReminderPlanner.plan(tt, week, ZonedDateTime.now())
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return 0
        val exact = canScheduleExact(ctx)
        val ids = LinkedHashSet<String>()
        var scheduled = 0

        for (event in events) {
            val intent = Intent(ctx, ReminderReceiver::class.java).apply {
                action = ReminderReceiver.ACTION_REMINDER
                data = uriFor(event.id)
                putExtra(ReminderReceiver.EXTRA_TRIGGER_AT, event.triggerAt)
                putExtra(ReminderReceiver.EXTRA_STARTS_AT, event.startsAt)
                putExtra(ReminderReceiver.EXTRA_NAME, event.name)
                putExtra(ReminderReceiver.EXTRA_ROOM, event.room)
                putExtra(ReminderReceiver.EXTRA_TIME, event.time)
                putExtra(ReminderReceiver.EXTRA_LEAD, event.lead)
            }
            val pi = PendingIntent.getBroadcast(
                ctx,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            try {
                if (exact) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, event.triggerAt, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, event.triggerAt, pi)
                }
                ids += event.id
                scheduled++
            } catch (_: SecurityException) {
                runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, event.triggerAt, pi) }
                    .onSuccess {
                        ids += event.id
                        scheduled++
                    }
            }
        }
        alarmPrefs(ctx).edit().putStringSet(KEY_ALARM_IDS, ids).apply()
        android.util.Log.i(
            "EnRouteReminder",
            "已排 $scheduled 条提醒（未来 ${ReminderPlanner.DAYS_AHEAD} 天，${if (exact) "精确" else "系统调度"}）",
        )
        return scheduled
    }

    /** 清掉已排闹钟、每日续排任务，以及旧版本可能留下的守护通知。 */
    fun cancelAll(ctx: Context) {
        cancelScheduled(ctx)
        runCatching { WorkManager.getInstance(ctx).cancelUniqueWork(DAILY_WORK) }
        runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.let { cleanupLegacyGuard(it) }
        }
    }

    /**
     * 每天补一次窗口；使用独立 unique name，不与已清的一次性提醒共用 tag。
     * WorkManager 由系统 JobScheduler 托管，不要求应用进程常驻，也没有常驻通知。
     */
    fun ensureDailyReschedule(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            DAILY_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DailyRescheduleWorker>(1, TimeUnit.DAYS)
                .addTag(DAILY_WORK)
                .build(),
        )
    }

    /** 从系统时钟取得的当前时间判断；绝不在打开 App 时补发过期的旧提醒。 */
    fun show(ctx: Context, event: ReminderEvent, nowMs: Long = System.currentTimeMillis()) {
        if (!ReminderPlanner.shouldDeliver(nowMs, event.triggerAt, event.startsAt)) return
        if (event.name.isBlank() || !canNotify(ctx)) return
        ensureChannel(ctx)

        val open = PendingIntent.getActivity(
            ctx,
            0,
            Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val minutes = ReminderPlanner.minutesRemaining(nowMs, event.startsAt).coerceAtLeast(1)
        val title = "$minutes 分钟后上课 · ${event.name}"
        val text = buildString {
            append(event.time)
            if (event.room.isNotBlank()) append(" · ").append(event.room)
        }

        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(ctx).notify(event.id.hashCode(), n)
        }
    }
}
