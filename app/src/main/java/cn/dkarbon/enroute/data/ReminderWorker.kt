package cn.dkarbon.enroute.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.Worker
import androidx.work.WorkerParameters
import cn.dkarbon.enroute.ui.timetable.TermCalendar

/** 闹钟到点后的实际投递入口；只读 Intent 里冻结的事件，不联网、不重新抓课表。 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REMINDER) return
        val event = ReminderEvent(
            id = intent.dataString.orEmpty(),
            triggerAt = intent.getLongExtra(EXTRA_TRIGGER_AT, 0L),
            startsAt = intent.getLongExtra(EXTRA_STARTS_AT, 0L),
            name = intent.getStringExtra(EXTRA_NAME).orEmpty(),
            room = intent.getStringExtra(EXTRA_ROOM).orEmpty(),
            teacher = "",
            time = intent.getStringExtra(EXTRA_TIME).orEmpty(),
            lead = intent.getIntExtra(EXTRA_LEAD, 0),
        )
        Reminders.show(context.applicationContext, event)
    }

    companion object {
        const val ACTION_REMINDER = "cn.dkarbon.enroute.action.CLASS_REMINDER"
        const val EXTRA_TRIGGER_AT = "trigger_at"
        const val EXTRA_STARTS_AT = "starts_at"
        const val EXTRA_NAME = "name"
        const val EXTRA_ROOM = "room"
        const val EXTRA_TIME = "time"
        const val EXTRA_LEAD = "lead"
    }
}

/**
 * 重启、改时间/时区、应用更新和精确闹钟授权变化后重排。
 * 不能只靠 WorkManager：部分 ROM 重启后要等很久才轮到 Worker。
 * 这里只写回系统闹钟，不启动服务或常驻进程。
 */
class ReminderRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in RESTORE_ACTIONS) return
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                val prefs = Prefs(app)
                if (prefs.remindersEnabled) {
                    val tt = TimetableStore(app).load()
                    Reminders.ensureChannel(app)
                    if (tt != null && tt.courses.isNotEmpty()) {
                        val week = TermCalendar(app).currentWeek()
                        Reminders.reschedule(app, tt, week, enabled = true)
                    }
                    if (prefs.shouldRescheduleDaily()) {
                        Reminders.ensureDailyReschedule(app)
                        prefs.markDailyRescheduled()
                    }
                }
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        private val RESTORE_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )
    }
}

/**
 * 旧版单次 WorkManager 提醒的兼容壳。升级时系统可能仍存有旧任务，
 * 新闹钟接管后这里不再补通知，避免重复与打开 App 时堆积。
 */
class ReminderWorker(
    ctx: Context,
    params: WorkerParameters,
) : Worker(ctx, params) {
    override fun doWork(): Result = Result.success()
}

/** 每天补齐未来 7 天窗口；它只排闹钟，不是通知投递者。 */
class DailyRescheduleWorker(
    ctx: Context,
    params: WorkerParameters,
) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val prefs = Prefs(app)
        if (!prefs.remindersEnabled) return Result.success()
        val tt = TimetableStore(app).load() ?: return Result.success()
        if (tt.courses.isEmpty()) return Result.success()
        val week = TermCalendar(app).currentWeek()
        Reminders.ensureChannel(app)
        Reminders.reschedule(app, tt, week, enabled = true)
        return Result.success()
    }
}
