# 调研 · Compose 下拉刷新的成熟实现（对齐 compose-bom 2024.10.01）

调研日期：2026-12-11。只读研究，未改 App 代码、未跑 Gradle。

取证方式，先说清楚，因为下面每条数值都要能追回去：

- **AndroidX 源码**取自官方 sources jar（`https://dl.google.com/dl/android/maven2/...-sources.jar`），解包在
  `O:\dev\enroute-android\.tmp\m3\src131\`（material3 1.3.1）、`.tmp\m3\m3-121\`（material3 1.2.1）、
  `.tmp\ui-src.jar`（compose-ui 1.7.5）、`.tmp\m3\anim\`（animation-core）。
  文中行号即这些文件的行号，可逐行核对。
- **GitHub 仓库原文**经 `gh api`（`api.github.com:443`，按 AGENTS.md 记录的通路；`raw.githubusercontent.com` 与
  `github.com` 本体在本机不通）。抓下来的文件在 `.tmp\refs\`。
- `developer.android.com` 本次**连不上**（40 s 超时），所以官方 Release Notes 的原话未联网核实，
  **1.3 与 1.2 的差异全部用源码差分给出**（这比 release notes 更硬）。

---

## 0. 结论前置

| 问题 | 结论 | 证据 |
|---|---|---|
| BOM 2024.10.01 解析到哪个 material3 | **1.3.1** | `compose-bom-2024.10.01.pom` 第 232–234 行 |
| `PullToRefreshBox` 在我们仓库可用吗 | **可用，依赖一个不用改**；只需 `@OptIn(ExperimentalMaterial3Api::class)` | 同上 + `PullToRefresh.kt:119-143` |
| 1.2 的那套写法还能编译吗 | **不能**。`PullToRefreshContainer` 在 1.3.x 源码里 0 命中 | 1.3.0/1.3.1 源码全量 grep |
| 阈值 / 阻尼真值 | 阈值 **80 dp**、`DragMultiplier = 0.5f`（手指行程 = 2 × 阈值）、越线另有 tension 公式 | `PullToRefresh.kt:427, 677, 382-397` |
| 松手回弹 | `Animatable.animateTo()` 默认 `SpringSpec(1f, 1500f)`：临界阻尼、无过冲 | `Animatable.kt:131-132, 234`；`AnimationSpec.kt:145-149` |
| 刷新中的最小停留 | 官方无；成熟 App 自加：Feeder **700 ms**、Proton **1.5 s**、Metrolist 等 loading 出现 | §2.5 |
| 与折叠头部谁在外层 | **头部 connection 在外层、`PullToRefreshBox` 在内层**；preScroll 祖先先跑、postScroll 自己先跑 | `NestedScrollNode.kt:73-94` |
| 我们要怎么做 | §6：拔掉自写手势，用 `Modifier.pullToRefresh` + 自绘槽指示器；依赖不动 | — |

一句话：**我们不是"用不上官方"，是"一直在自己造一个更差的官方"**——`pull` 那一套（累加位移、阈值、`Animatable` 回弹、
200 ms 静默判松手）在 material3 1.3.1 里全都有，而且已经被 1.2→1.3 的一次大改重写过（改成节点 + 外部
`isRefreshing`），改的动机正是 1.2 那版"状态自己管刷新、调用方抢着写 offset"的毛病。

---

## 1. 验收 1：Material3 `PullToRefreshBox` 的确切签名（BOM 2024.10.01 → material3 1.3.1）

### 1.1 BOM 实际解析到的版本

`app/build.gradle.kts:139` 用的是 BOM 平台依赖，`:153` 的 material3 **不带版本号**：

```kotlin
139:    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
140:    implementation(composeBom)
...
153:    implementation("androidx.compose.material3:material3")
```

仓库里**没有** `gradle/libs.versions.toml`（版本内联在 `app/build.gradle.kts`），所以 BOM 是唯一版本来源。
BOM 的 pom（`.../androidx/compose/compose-bom/2024.10.01/compose-bom-2024.10.01.pom`）写着：

```xml
232:			<groupId>androidx.compose.material3</groupId>
233:				<artifactId>material3</artifactId>
234:				<version>1.3.1</version>
```

同 pom 第 168–169 行：`material-icons-core` = **1.7.5**（与 §图标纪律一致，不受影响）。

自己再确认一次的三条路（任选，**互不依赖 Gradle 构建**）：

1. 直接看 pom：把上面那个 URL 打开，搜 `material3</artifactId>`；
2. `./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency androidx.compose.material3:material3`
   （只解析依赖图，不编译代码；仍算一次 Gradle 调用，需避开别人的构建窗口）；
3. 装过机的包反查：`unzip -l app-release.apk | grep material3` 只能看到合并后的类，不可靠，别用。

**结论：不需要显式升级，不需要动 BOM。** `material3 1.3.1` 已经在 classpath 上。

### 1.2 `PullToRefreshBox` 完整签名（1.3.1 原文）

`androidx/compose/material3/pulltorefresh/PullToRefresh.kt:119-143`：

```kotlin
@Composable
@ExperimentalMaterial3Api
fun PullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    state: PullToRefreshState = rememberPullToRefreshState(),
    contentAlignment: Alignment = Alignment.TopStart,
    indicator: @Composable BoxScope.() -> Unit = {
        Indicator(
            modifier = Modifier.align(Alignment.TopCenter),
            isRefreshing = isRefreshing,
            state = state
        )
    },
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier.pullToRefresh(state = state, isRefreshing = isRefreshing, onRefresh = onRefresh),
        contentAlignment = contentAlignment
    ) {
        content()
        indicator()
    }
}
```

注意两点，都很关键：

- 它在内部调的是 `Modifier.pullToRefresh(...)`，**阈值走默认**，这个 Box 不暴露 `threshold` 参数；
- `indicator` 是 `BoxScope` 的槽，**先画 content 再画 indicator**，所以指示器天然压在自己的内容上。

### 1.3 默认指示器 `PullToRefreshDefaults.Indicator`

同文件 `434-470`：

```kotlin
@Composable
fun Indicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
    containerColor: Color = PullToRefreshDefaults.containerColor,
    color: Color = PullToRefreshDefaults.indicatorColor,
    threshold: Dp = PositionalThreshold,
) {
    Box(
        modifier = modifier.pullToRefreshIndicator(
            state = state, isRefreshing = isRefreshing,
            containerColor = containerColor, threshold = threshold,
        ),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(targetState = isRefreshing, animationSpec = tween(durationMillis = CrossfadeDurationMs)) { ... }
    }
}
```

配套常量全是硬编码，值在 `655-677`：

| 常量 | 值 | 出处 |
|---|---|---|
| 容器尺寸 `SpinnerContainerSize` | **40.dp** | `662` |
| 图标 `SpinnerSize` | **16.dp** | `661` |
| 描边 `StrokeWidth` | **2.5.dp** | `659` |
| 弧半径 `ArcRadius` | **5.5.dp** | `660` |
| 箭头圆心角上限 `MaxProgressArc` | **0.8f** | `655` |
| 刷新中/待机 `Crossfade` | `MotionTokens.DurationShort2` = **100 ms** | `656` |
| 箭头透明度 | `tween(DurationMedium2)`, `MinAlpha 0.3f ↔ MaxAlpha 1f` | `667-669` |
| 圆形容器色 | `surfaceContainerHigh`；图标色 `onSurfaceVariant` | `419-424` |
| 高度 | `ElevationTokens.Level2` | `430` |

`PullToRefreshDefaults.PositionalThreshold = 80.dp`（`427`）。

自绘指示器要用的公开修饰符（`159-186`）——**只走图层，不重组**：

```kotlin
fun Modifier.pullToRefreshIndicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    threshold: Dp = PullToRefreshDefaults.PositionalThreshold,
    shape: Shape = PullToRefreshDefaults.shape,
    containerColor: Color = Color.Unspecified,
    elevation: Dp = PullToRefreshDefaults.Elevation,
): Modifier =
    this.size(SpinnerContainerSize)
        .graphicsLayer {
            val showElevation = state.distanceFraction > 0f || isRefreshing
            translationY = state.distanceFraction * threshold.roundToPx() - size.height
            shadowElevation = if (showElevation) elevation.toPx() else 0f
            this.shape = shape
            clip = true
        }
        .background(color = containerColor, shape = shape)
```

### 1.4 `state.distanceFraction` / `isAnimating` 的语义

`483-508`：

```kotlin
@Stable
@ExperimentalMaterial3Api
interface PullToRefreshState {
    /**
     * Distance percentage towards the refresh threshold. 0.0 indicates no distance, 1.0 indicates
     * being at the threshold offset, > 1.0 indicates overshoot beyond the provided threshold.
     */
    @get:FloatRange(from = 0.0) val distanceFraction: Float

    /** Whether the state is currently animating */
    val isAnimating: Boolean get() = false

    suspend fun animateToThreshold()
    suspend fun animateToHidden()
    suspend fun snapTo(@FloatRange(from = 0.0) targetValue: Float)
}
```

实现（`524-555`）就是一层 `Animatable`，没有别的魔法：

```kotlin
internal class PullToRefreshStateImpl
private constructor(private val anim: Animatable<Float, AnimationVector1D>) : PullToRefreshState {
    override val distanceFraction get() = anim.value
    override val isAnimating: Boolean get() = anim.isRunning
    override suspend fun animateToThreshold() { anim.animateTo(1f) }
    override suspend fun animateToHidden() { anim.animateTo(0f) }
    override suspend fun snapTo(targetValue: Float) { anim.snapTo(targetValue) }
}
```

语义记住三条：

1. `distanceFraction` 是**归一化到阈值**的比例，不是像素；`1.0` = 刚好到触发线，`>1.0` = 越线（橡皮筋段）。
2. 拖动期间状态是**每帧 `snapTo`**（下面 `onPostScroll` 里那行），没有动画参与——所以"跟手"是设计保证，不是调参出来的。
3. `isAnimating` 为真时，节点**直接返回 `Offset.Zero`，一个 delta 都不收**。这一条就是"动画期间不抢手势"的官方实现：谁在动画谁闭嘴。

### 1.5 与 1.2 的 API 差异（源码差分，不是转述）

1.2.1 那版只有容器、没有 Box，状态自己管刷新，nested scroll 也要**调用方自己挂**。`PullToRefresh.kt`（1.2.1，557 行）：

```kotlin
// 1.2.1: PullToRefresh.kt:104-140
@Composable
@ExperimentalMaterial3Api
@Suppress("ComposableLambdaParameterPosition")
fun PullToRefreshContainer(
    state: PullToRefreshState,
    modifier: Modifier = Modifier,
    indicator: @Composable (PullToRefreshState) -> Unit = { pullRefreshState -> Indicator(state = pullRefreshState) },
    shape: Shape = PullToRefreshDefaults.shape,
    containerColor: Color = PullToRefreshDefaults.containerColor,
    contentColor: Color = PullToRefreshDefaults.contentColor,
) { ... }
```

```kotlin
// 1.2.1: PullToRefresh.kt:200-239（接口节选）
interface PullToRefreshState {
    val positionalThreshold: Float
    val progress: Float
    val isRefreshing: Boolean
    fun startRefresh()
    fun endRefresh()
    val verticalOffset: Float
    /** A NestedScrollConnection that should be attached to a Modifier.nestedScroll ... */
    var nestedScrollConnection: NestedScrollConnection
}
```

| 维度 | 1.2.1 | 1.3.x |
|---|---|---|
| 入口 | `PullToRefreshContainer(state, …)` | `PullToRefreshBox(isRefreshing, onRefresh, …)` / `Modifier.pullToRefresh(…)` |
| 手势接线 | 调用方 `.nestedScroll(state.nestedScrollConnection)` | 框架自己接（`PullToRefreshModifierNode` 内部 `delegate(nestedScrollModifierNode)`） |
| 刷新态归属 | **状态自己管**：`startRefresh()/endRefresh()`，手势里直接置位 | **外部传入** `isRefreshing`，手势只回调 `onRefresh()` |
| 进度 | `progress`（除以 `positionalThreshold`）+ `verticalOffset`（像素） | `distanceFraction`（归一化）+ `isAnimating`，像素量不外露 |
| 松手动画 | 状态内部 `animateTo()` 抢着写 | 节点 `update()` 里 `animateToThreshold()/animateToHidden()`，且 `isAnimating` 时拒收 delta |
| 阈值可调 | `rememberPullToRefreshState(positionalThreshold = …)` | `Modifier.pullToRefresh(threshold = …)` / `Indicator(threshold = …)`（Box 不透传） |
| 1.2 的类还在吗 | — | **不在**。1.3.0/1.3.1 源码 grep `PullToRefreshContainer` = 0 命中 |

最后一行的现实含义：**按 1.2 写法写的代码在 1.3.1 上直接编译失败**（不是 deprecated 警告，是符号不存在）。

### 1.6 是否要显式升级 material3

不用。BOM 已给 1.3.1。想锁死版本时才需要 `implementation("androidx.compose.material3:material3:1.3.1")`，
但那会绕开 BOM 的统一管理，没必要。

唯一必须加的是 opt-in，因为 `PullToRefreshBox` 和方法本身都是 `@ExperimentalMaterial3Api`：

```kotlin
@OptIn(ExperimentalMaterial3Api::class)
```

---

## 2. 验收 2：真实数值（阈值 / 阻尼 / 回弹 / 最小停留）

### 2.1 阈值：主流实现一律 **80 dp**，没人用屏高比例

| 实现 | 阈值 | 出处 |
|---|---|---|
| material3 1.3.1 | `PositionalThreshold = 80.dp` | `PullToRefresh.kt:427` |
| material3 1.2.1 | `PositionalThreshold = 80.dp` | 1.2.1 `PullToRefresh.kt:157` |
| Accompanist 0.34.0 | `refreshTriggerDistance: Dp = 80.dp` | `accomp_SwipeRefresh.kt:259-273` |
| Feeder | `PullRefreshDefaults.RefreshThreshold = 80.dp`（+ `MaxDistance = 160.dp`） | `feeder_PullRefreshState.kt:398-404` |
| JetNews / Metrolist / Proton | 都用默认 80 dp，不传 | 三仓原文，见 §5 |

我们的 `PullTriggerScreenFraction = 0.333`（`FeedScreen.kt:198`，1080×2400 上 = **800 px ≈ 267 dp**）是
**行业值的 3.3 倍像素行程**。这是主人 2026-12-06 明确定的（`docs/设计-下拉刷新手感.md`），本调研**不改这个决定**，
只是把事实摆出来：没有任何一个成熟实现这么做，所以"照抄 M3 就自动解决手感"只在 80 dp 前提下成立（见 §6 方案取舍）。

### 2.2 阻尼：`DragMultiplier = 0.5f`，即手指 2 px = 位移 1 px

`PullToRefresh.kt:271-281, 677`：

```kotlin
    private var distancePulled by mutableFloatStateOf(0f)

    private val adjustedDistancePulled: Float
        get() = distancePulled * DragMultiplier

    private val thresholdPx
        get() = with(currentValueOf(LocalDensity)) { threshold.roundToPx() }

    private val progress
        get() = adjustedDistancePulled / thresholdPx
...
private const val DragMultiplier = 0.5f
```

所以**手指要下拉 160 dp 才到 80 dp 的触发线**。Accompanist 同一个系数（`accomp_SwipeRefresh.kt` 的
`private const val DragMultiplier = 0.5f`），M3 的注释也自认这套箭头数学"Calculations based on SwipeRefreshLayout
specification"（`PullToRefresh.kt:621`）。

### 2.3 越线后的橡皮筋：二次收敛，最多再多一个阈值

`PullToRefresh.kt:382-397`：

```kotlin
    private fun calculateVerticalOffset(): Float =
        when {
            // If drag hasn't gone past the threshold, the position is the adjustedDistancePulled.
            adjustedDistancePulled <= thresholdPx -> adjustedDistancePulled
            else -> {
                // How far beyond the threshold pull has gone, as a percentage of the threshold.
                val overshootPercent = abs(progress) - 1.0f
                // Limit the overshoot to 200%. Linear between 0 and 200.
                val linearTension = overshootPercent.coerceIn(0f, 2f)
                // Non-linear tension. Increases with linearTension, but at a decreasing rate.
                val tensionPercent = linearTension - linearTension.pow(2) / 4
                // The additional offset beyond the threshold.
                val extraOffset = thresholdPx * tensionPercent
                thresholdPx + extraOffset
            }
        }
```

阈值内 **1:1（乘 0.5）纯跟手**；越线后 `L - L²/4`，L 取到 2 时 `tensionPercent = 1`，
即**指示器最远停在 2 × 阈值**，再拉手指也拉不动了。这条可以拿来对照我们 `FeedPullGesture.kt` 的
`rubber = 0.32f / cap = 1.6f`：官方等效是"过线后最多再多 100%"，我们是"过线后最多再多 60%"。

刷新中的位置固定为阈值高度（`animateToThreshold` 里 `distancePulled = thresholdPx`，`399-403`）。

### 2.4 回弹：临界阻尼 spring，`stiffness = 1500`

`PullToRefreshStateImpl` 的 `anim` 是 `Animatable(0f, Float.VectorConverter)`（`527`），
`animateTo(1f)` 不传 spec → 用 `defaultSpringSpec`：

```kotlin
// Animatable.kt:131-132
    internal val defaultSpringSpec: SpringSpec<T> =
        SpringSpec(visibilityThreshold = visibilityThreshold)
// Animatable.kt:234
        animationSpec: AnimationSpec<T> = defaultSpringSpec,
```

```kotlin
// AnimationSpec.kt:145-149
class SpringSpec<T>(
    val dampingRatio: Float = Spring.DampingRatioNoBouncy,
    val stiffness: Float = Spring.StiffnessMedium,
    val visibilityThreshold: T? = null
) : FiniteAnimationSpec<T> {
```

```kotlin
// VectorizedAnimationSpec.kt（Spring 常量）
    const val StiffnessMedium = 1500f
    const val StiffnessMediumLow = 400f
    const val DampingRatioNoBouncy = 1f
```

也就是 **dampingRatio = 1.0（不回弹、不过冲）、stiffness = 1500（快、约 200 ms 级收敛）**。
想要"有点回弹"就得自己传 spec，官方默认是**不**回弹的。这点直接否掉一种常见误解：
"回弹生硬 = spring 没调好"——M3 的默认恰恰是最"干脆"的那一档，生硬来自我们用的 `tween(180)`。

### 2.5 刷新中的最小停留：官方没有，成熟 App 自己加

**Feeder**（`feeder_PullRefreshState.kt:300-335, 396-430`）——最完整的一套：

```kotlin
    private fun finish() {
        if (phase != PullRefreshPhase.Refreshing) return
        confirmJob?.cancel()
        if (finishJob?.isActive == true) return

        finishJob =
            scope.launch {
                val remaining = MinRefreshDuration - refreshStartedAt.elapsedNow()
                if (remaining > Duration.ZERO) delay(remaining)
                ...
                pendingOutcome?.let { result ->
                    outcome = result
                    phase = PullRefreshPhase.Result
                    haptics.performHapticFeedback(
                        when (result) {
                            PullRefreshOutcome.Success -> HapticFeedbackType.Confirm
                            PullRefreshOutcome.Failure -> HapticFeedbackType.Reject
                        },
                    )
                    delay(ResultHoldDuration)
                }
                hideRequested = true
                if (!dragging) launchSettle(target = 0f, spec = HideSpec) { resetToIdle() }
```

```kotlin
private val SettleSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
private val HideSpec = tween<Float>(durationMillis = 320, easing = FastOutLinearInEasing)
private val MinRefreshDuration = 700.milliseconds
private val ResultHoldDuration = 650.milliseconds
private val OutcomeGrace = 150.milliseconds
private val ConfirmWindow = 5.seconds
```

**Proton Mail**（`MailboxPullToRefreshBox.kt:51, 93-119`）——把"最短停留"抽成一个可复用的 Composable：

```kotlin
@Composable
fun rememberWithMinRefreshingDuration(
    input: Boolean,
    minRefreshingDurationMs: Long = MIN_REFRESHING_DURATION_MS
): Boolean {
    var isUiRefreshing by rememberSaveable { mutableStateOf(false) }
    var refreshingStartedAtMs by rememberSaveable { mutableLongStateOf(0L) }

    LaunchedEffect(input) {
        if (input) {
            if (!isUiRefreshing) {
                isUiRefreshing = true
                refreshingStartedAtMs = SystemClock.elapsedRealtime()
            }
        } else {
            if (isUiRefreshing) {
                val elapsed = SystemClock.elapsedRealtime() - refreshingStartedAtMs
                val remaining = minRefreshingDurationMs - elapsed
                if (remaining > 0) delay(remaining)
            }
            isUiRefreshing = false
        }
    }
    return isUiRefreshing
}

private const val MIN_REFRESHING_DURATION_MS = 1_500L
```

**Metrolist**（`HistoryContent.kt:429-436`）——另一种思路：不设下限，而是"等 loading 真的开始（最多 1.5 s），
再等它结束"：

```kotlin
            var userRefreshing by remember { mutableStateOf(false) }
            val isLoadingNow by rememberUpdatedState(isLoading)
            LaunchedEffect(userRefreshing) {
                if (!userRefreshing) return@LaunchedEffect
                withTimeoutOrNull(1_500L) { snapshotFlow { isLoadingNow }.first { it } }
                snapshotFlow { isLoadingNow }.first { !it }
                userRefreshing = false
            }
```

结论落成一张表：

| 量 | 官方/成熟值 | 我们的现状 | 是否要改 |
|---|---|---|---|
| 触发阈值 | 80 dp（+0.5 系数 → 手指 160 dp） | 1/3 屏 ≈ 267 dp（+1.0 系数 → 手指 ≈ 269 dp） | 主人已定，保留；见 §6 |
| 拖动阻尼 | 阈值内 1:1（乘 0.5），无二次曲线 | 1:1（follow 1.00） | 已达标 |
| 越线橡皮筋 | `L - L²/4`，上限 +100% 阈值 | `rubber 0.32 / cap 1.6` | 建议换官方式（同一套公式，换掉手调系数） |
| 松手回弹 | `spring(1.0, 1500)` ≈ 200 ms | `tween(180)` 线性 | **必须换** |
| 刷新最短停留 | Feeder 700 ms / Proton 1500 ms | 无（`PullResultHoldMs 2600` 是结果槽驻留，不是最短停留） | 加 700 ms |
| 结果驻留 | Feeder 650 ms + 150 ms grace | 2 600 ms（且 PARTIAL/FAIL 不自动收） | 保留（产品决定） |

---

## 3. 验收 3：指示器"不跟手"的根因与修法

先看官方节点怎么处理手势，再逐条对照我们的实现。`PullToRefresh.kt:294-328`：

```kotlin
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        when {
            state.isAnimating -> Offset.Zero
            !enabled -> Offset.Zero
            // Swiping up
            source == NestedScrollSource.UserInput && available.y < 0 -> consumeAvailableOffset(available)
            else -> Offset.Zero
        }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        when {
            state.isAnimating -> Offset.Zero
            !enabled -> Offset.Zero
            // Swiping down
            source == NestedScrollSource.UserInput -> {
                val newOffset = consumeAvailableOffset(available)
                coroutineScope.launch { state.snapTo(verticalOffset / thresholdPx) }
                newOffset
            }
            else -> Offset.Zero
        }

    override suspend fun onPreFling(available: Velocity): Velocity {
        return Velocity(0f, onRelease(available.y))
    }
```

`341-352`（`consumeAvailableOffset`）与 `355-380`（`onRelease`）：

```kotlin
    private fun consumeAvailableOffset(available: Offset): Offset {
        val y =
            if (isRefreshing) 0f
            else {
                val newOffset = (distancePulled + available.y).coerceAtLeast(0f)
                val dragConsumed = newOffset - distancePulled
                distancePulled = newOffset
                verticalOffset = calculateVerticalOffset()
                dragConsumed
            }
        return Offset(0f, y)
    }

    private suspend fun onRelease(velocity: Float): Float {
        if (isRefreshing) return 0f // Already refreshing, do nothing
        // Trigger refresh
        if (adjustedDistancePulled > thresholdPx) {
            animateToThreshold()
            onRefresh()
        } else {
            animateToHidden()
        }
        ...
```

对照我们的 `FeedScreen.kt`，根因四条，逐条有代码位置：

**根因 1：拖动过程中还有动画在写同一个值 → 动画帧和手势帧互相拽。**

`FeedScreen.kt:425-431`：`onPreScroll` 里一旦有结果槽，就 `scope.launch { animate(pull.floatValue, 0f, tween(Motion.base)) { v, _ -> pull.floatValue = v } }`；
`523-528` 同样在 `LaunchedEffect` 里写 `pull.floatValue`。手指还在动、动画也在动，每帧两个写入源，
观感就是"指示器黏、跟不上、偶尔跳"。
官方做法是**拖动期间根本没有动画**：`onPostScroll` 里每帧 `snapTo`，`isAnimating` 为真时连 delta 都拒收（`299, 314`），
`onRelease` 之后才 `animateTo*`。Accompanist 用 `MutatorMutex` 表达同一件事：拖动 `mutate(MutatePriority.UserInput)`、
动画默认优先级（`accomp_SwipeRefresh.kt:122-135`），拖动一起动画自动取消。

**根因 2：松手不是"检测到的"，是"等出来的"。**

`FeedScreen.kt:487-507`：靠 `snapshotFlow { touchTick }.collectLatest { delay(PullSettleMs /* 200 */) … }` 判定手势结束，
`LaunchedEffect` 里先 `delay(200)` 再 `tracker.release(nowMs())` 再 `animate(p0, holdAt, tween(180))`。
后果两层：松手后**先空转 200 ms**（手指离开到指示器开始动之间有肉眼可见的迟滞）；
手指在底部停住 200 ms 也会被当成松手（于是"还按着就刷了"）。
官方只有一条路径：`onPreFling` → `onRelease`（`326-328`），松手即判定，无计时器。

**根因 3：回弹是 180 ms 线性 tween，不是弹簧。**

`Motion.base = 180`（`ui/theme/HardTokens.kt:166-169`），`animate(p0, 0f, tween(Motion.base))`。
从 ≈800 px 收到 64 dp（≈190 px 量级）要在 180 ms 内走完六百多像素，等于瞬移 + 硬停；官方是 `spring(1.0, 1500)`，
加速度从大变小、末段自然收住（§2.4）。这不是参数微调能救的，是**曲线族不同**。

**根因 4：阈值判定又叠了一层速度门限，同一个手势会给出不同结果。**

`FeedPullGesture.kt` 的 `PullTracker`：`maxReleasePxPerS = 1400`、`armDwellMs = 120`；
`FeedScreen.kt:496` 用 `tracker.release(nowMs())` 决定"抓不抓"。于是"拉到 1/3 屏"并不足以触发，
还要"松手时速度 < 1400 px/s"且"拉满后停够 120 ms"。慢慢地拉到 800 px 再松=抓；同样拉到 800 px 稍快一点松=弹回。
用户学不会规律 → 被描述成"阈值飘"。官方规则只有一条：`adjustedDistancePulled > thresholdPx`（`358`）。

对应修法（一次说清，不逐条散落）：

| 症状 | 修法 |
|---|---|
| 黏 / 不跟手 | 删掉所有在拖动路径里写 `pull.floatValue` 的 `animate(...)`；拖动只 `snapTo`，动画只在 `onRelease` 后发生 |
| 松手后迟滞 200 ms | 删 `PullSettleMs` + `touchTick` + `collectLatest`；用 `onPreFling` 判松手（用 M3 就自动有了） |
| 回弹生硬 | 把 `tween(180)` 换成 `SpringSpec(DampingRatioNoBouncy, StiffnessMedium)`；或直接用 M3 的状态，它自带 |
| 阈值飘 | 删掉速度/驻留门限；触发条件只留"超过阈值"和"不在刷新中" |
| 每帧重组 | 位移只走 `graphicsLayer { translationY }`/`height` 的 lambda 供给器；M3 的 `pullToRefreshIndicator` 就是这么做的（`179-186`） |

---

## 4. 验收 4：与折叠头部共存的分层顺序

### 4.1 派发顺序的源码事实（这是整套结论的地基）

`androidx.compose.ui:ui:1.7.5` 的 `NestedScrollNode.kt:73-100`：

```kotlin
    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource
    ): Offset {
        val parentPreConsumed = parentConnection?.onPreScroll(available, source) ?: Offset.Zero
        val selfPreConsumed = connection.onPreScroll(available - parentPreConsumed, source)
        return parentPreConsumed + selfPreConsumed
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource
    ): Offset {
        val selfConsumed = connection.onPostScroll(consumed, available, source)
        val parentConsumed = parentConnection?.onPostScroll(
            consumed + selfConsumed,
            available - selfConsumed,
            source
        ) ?: Offset.Zero
        return selfConsumed + parentConsumed
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val parentPreConsumed = parentConnection?.onPreFling(available) ?: Velocity.Zero
        val selfPreConsumed = connection.onPreFling(available - parentPreConsumed)
        return parentPreConsumed + selfPreConsumed
    }
```

翻成中文，三句：

- **`onPreScroll`：祖先（外层）先吃，自己吃剩下的。**
- **`onPostScroll`：自己（内层）先吃，祖先吃剩下的。**
- **`onPreFling`：同 preScroll，外层先。**

M3 的 AppBar 正是靠第一条把自己变成"外层拦截器"（`AppBar.kt:2354-2365`，`EnterAlwaysScrollBehavior`）：

```kotlin
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!canScroll()) return Offset.Zero
                val prevHeightOffset = state.heightOffset
                state.heightOffset = state.heightOffset + available.y
                return if (prevHeightOffset != state.heightOffset) {
                    // We're in the middle of top app bar collapse or expand.
                    // Consume only the scroll on the Y axis.
                    available.copy(x = 0f)
                } else {
                    Offset.Zero
                }
            }
```

它 `onPreScroll` 里对**任何方向**的 y 都先吃（改 `heightOffset`），吃不下了才返回 `Zero` 把 delta 漏给列表。
而 `PullToRefresh` 的下拉是在 **`onPostScroll`** 里吃（`308-324`），上推回弹在 `onPreScroll` 里吃（`294-306`）。

### 4.2 谁在外层：成熟实现的定法

**Metrolist**（`HistoryContent.kt:233-241` + `428-455`）——`nestedScroll(头部 behavior)` 挂在**同时包住大标题栏和列表的外层
Column** 上，`PullToRefreshBox` 在**里面**：

```kotlin
    val largeTopBar = !isSelectMode && onNavigateBack != null
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Column(
        modifier
            .fillMaxSize()
            // Without a composed bar the behavior has no height limit and would swallow upward scrolls.
            .then(if (largeTopBar) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier)
            .windowInsetsPadding(if (largeTopBar) WindowInsets(0) else WindowInsets.statusBars),
    ) {
        ...
            val refreshState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = userRefreshing,
                onRefresh = { userRefreshing = true; if (!isLoadingNow) onRefresh() },
                state = refreshState,
                indicator = {
                    RefreshIndicator(
                        state = refreshState,
                        isRefreshing = userRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                },
                modifier = Modifier.weight(1f),
            ) {
                historyBodyContent()
            }
```

连起来读就是答案：**外层（祖先）= 头部；内层 = `PullToRefreshBox`。**
于是下拉时 preScroll 先到头部 → 头部先展开/先收起，吃完了才轮到 `PullToRefreshBox` 的 postScroll → 指示器才动。
**取舍结论：头部没收完时，下拉先展开头部；头部展开到位之后才触发刷新。** 这不是"某种偏好"，是派发顺序直接导出的唯一自洽结果。

JetNews（`HomeScreens.kt:358-375`）更简单：`TopAppBar` 用 `rememberTopAppBarState()` + `nestedScroll`，
内容区就是裸的 `PullToRefreshBox`，也没有反过来放：

```kotlin
        val refreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = loading,
            onRefresh = onRefresh,
            ...
            indicator = {
                Indicator(
                    modifier = modifier
                        .align(Alignment.TopCenter)
                        ...
```

### 4.3 `onPreScroll` 在 `isRefreshing` 时要不要 `return Offset.Zero`

官方答案：**要返回 `Offset.Zero`，但位置别涨**。`consumeAvailableOffset`（`341-352`）里 `if (isRefreshing) 0f`——
刷新期间 `distancePulled` 不增，返回 `Offset(0f, 0f)`，于是 delta 原样漏给列表，**刷新中照常能滚**。
我们自己那版在刷新期间用 `pullHold` 挡住（`FeedScreen.kt:459`），效果近似，但多了"手动回弹"这一档（`436-440`），
那属于产品加法，不是必需品。

### 4.4 验收 4 的"一个"推荐做法

**头部 connection 放最外层容器；`PullToRefreshBox`（或其 `Modifier.pullToRefresh` 等价物）放内层；不要在
`isRefreshing` 时额外吃 delta；指示器用一层 `padding(top = headerPx)` 避开浮层页眉。**

第三条容易被忽略、但在我们 App 上是硬约束：`PullToRefreshBox` 的指示器是 **Box 内的顶层**，我们的页眉是
**外层 Box 里后画的浮层**（`FeedScreen.kt:585` 的 `if (headerOn) { Column(...) }` 画在 pager 之后）。
指示器 `translationY = distanceFraction * 80dp - 40dp`（`181`）在刚过阈值时才到 +40 dp，
**如果页眉有 100 dp 高，指示器整段都在页眉底下，用户什么都看不见**。JetNews 那种
`Indicator(modifier = …align(TopCenter))` 之所以不用管，是因为它的 TopAppBar 是真实布局、指示器在它下面。
我们页眉是浮层，必须手动让位。

---

## 5. 其他真实在用的实现（作为对比面）

### 5.1 Accompanist `SwipeRefresh`（已 deprecated，但仍是最容易读到的一份）

`accomp_SwipeRefresh.kt:259-283` 签名与副作用：

```kotlin
@Composable
fun SwipeRefresh(
    state: SwipeRefreshState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    swipeEnabled: Boolean = true,
    refreshTriggerDistance: Dp = 80.dp,
    indicatorAlignment: Alignment = Alignment.TopCenter,
    indicatorPadding: PaddingValues = PaddingValues(0.dp),
    indicator: @Composable (SwipeRefreshState) -> Unit = { ... },
    clipIndicatorToPadding: Boolean = true,
    content: @Composable () -> Unit,
) {
    ...
    LaunchedEffect(state.isSwipeInProgress) {
        if (!swipeEnabled) return@LaunchedEffect
        if (state.isSwipeInProgress && state.indicatorOffset >= ...
```

KDoc 自己写着（`92-98`）：

> SwipeRefresh is deprecated. The androidx.compose equivalent of `SwipeRefreshState` is `PullRefreshState`.

它比 1.2 版 M3 强、比 1.3 版弱的地方：**它已经用了 `MutatorMutex` 分优先级**（拖动 `UserInput`），
但刷新态仍由自己管、`onPreFling` 里直接 `onRefresh()`。也就是说 1.3 的 Box 设计吸收了它的优点，
同时把手势放进 Modifier.Node（可以同时挂多个、可以在编译期保证 `isAnimating` 期间拒收 delta）。

### 5.2 nowinandroid / tivi / compose-samples

- **nowinandroid**：仓库里**没有**下拉刷新组件（全树扫 `pull`/`refresh` 只命中 PR 模板），`NiaPullToRefresh` 不存在。
  它走的是"刷新按钮 + 自动刷新"，别把它当样板。
- **tivi**：也没有下拉刷新。`common/ui/compose/.../RefreshButton.kt` 是按钮式刷新：
  `RefreshButton(refreshing: Boolean, onClick: () -> Unit, …)` 里 `ScrimmedIconButton(enabled = !refreshing)` +
  `Crossfade(refreshing)` 换转圈。**这点对我们有参考价值**：如果某页数据是"抓一次全校资讯"，
  一个 `enabled = !loading` 的动作钮比手势更省事，也不用跟头部打架。
- **compose-samples**：只有 JetNews 一处用 `PullToRefreshBox`（§4.2）；`androidx` 自己的主分支 sample
  `PullToRefreshSamples.kt` 里 `PullToRefreshScalingSample`（`231-257`）给了一个很好的"跟手驱动其它效果"的写法：

```kotlin
    val scaleFraction = {
        if (isRefreshing) 1f
        else LinearOutSlowInEasing.transform(state.distanceFraction).coerceIn(0f, 1f)
    }

    Scaffold(
        modifier =
            Modifier.pullToRefresh(
                state = state,
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
            ),
```

注意它把 `Modifier.pullToRefresh` 挂在 **`Scaffold`** 外层——又一处"外层容器"的证据。
另外主分支 sample 里出现的 `PullToRefreshDefaults.LoadingIndicator` 在 **1.3.1 里不存在**（grep 0 命中），
是从更新的版本抄过来的 API：**别照主分支 sample 抄类名**，会编译不过。

### 5.3 自绘指示器 + M3 手势的组合（我们最可能的落点）

Proton 的 `MailboxPullToRefreshBox`（`44-86`）就是"不改官方手势、只换指示器"：

```kotlin
    PullToRefreshBox(
        modifier = modifier,
        state = state,
        isRefreshing = isUiRefreshing,
        onRefresh = onRefresh,
        indicator = {
            ProtonPullToRefreshIndicator(
                state = state,
                isRefreshing = isUiRefreshing,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    ) {
        content()
    }
```

外加它把 haptic 做成"每轮刷新只触发一次"（`57-69`），比"每帧触发"稳。

---

## 6. 验收 5 + 对我们的具体建议

### 6.1 先回答"若 BOM 的 M3 不支持 Box"

**支持**（§1.1），所以不需要 X。但两条备选写在这里备案，免得将来 BOM 被降级或换仓库时无路可走。

**备选 A：1.2 写法（`PullToRefreshContainer` + 手动 nestedScroll）**——在 1.3.1 上会编译失败，只适用于 1.2.x BOM：

```kotlin
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegacyPullToRefresh(isRefreshing: Boolean, onRefresh: () -> Unit, content: @Composable () -> Unit) {
    // 1.2.x：需要 rememberPullToRefreshState(initialRefreshing = …, positionalThreshold = 80.dp)
    val state = rememberPullToRefreshState(initialRefreshing = isRefreshing)
    LaunchedEffect(state.isRefreshing) { if (state.isRefreshing) onRefresh() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().nestedScroll(state.nestedScrollConnection)) { content() }
        PullToRefreshContainer(state = state, modifier = Modifier.align(Alignment.TopCenter))
    }
}
```

**备选 B：Accompanist `SwipeRefresh`（`com.google.accompanist:accompanist-swiperefresh:0.34.0`）**——
API 稳定、80 dp 默认、内部 `MutatorMutex` 分级，但已 deprecated，且会多一条依赖；
在我们这个"上一条依赖都要向主人报备"的仓库，不建议引入。

### 6.2 推荐方案（一个，不再分 A/B）

**换掉自写手势，改用 material3 1.3.1 的手势节点；`threshold` 保留主人定的 1/3 屏；指示器自绘，外观不动。**

具体形状（关键在"用 `Modifier.pullToRefresh` 而不是 `PullToRefreshBox`"这一句，原因见下）：

```kotlin
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedPullContainer(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    headerHeight: Dp,          // = headerPx，浮层页眉的实际高度
    state: PullToRefreshState = rememberPullToRefreshState(),
    content: @Composable BoxScope.() -> Unit,
) {
    val threshold = with(LocalConfiguration.current) { screenHeightDp.dp / 3 }
    Box(
        Modifier
            .fillMaxSize()
            .pullToRefresh(state = state, isRefreshing = isRefreshing, threshold = threshold, onRefresh = onRefresh)
    ) {
        content()
        // 自绘槽：只读 state.distanceFraction，位移走 graphicsLayer，避免每帧重组
        PullSlotIndicator(
            state = state,
            isRefreshing = isRefreshing,
            threshold = threshold,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = headerHeight),
        )
    }
}
```

三处必须这样写、不能换别的写法：

1. **`Modifier.pullToRefresh(state=…, isRefreshing=…, threshold=…, onRefresh=…)` 而不是 `PullToRefreshBox`**：
   只有前者能传 `threshold`（`201-216`），Box 把阈值写死在默认 80 dp（`137`）。要保住"至少三分之一屏"，
   就得自己写这 10 行 Box —— 但**手势、动画、`isAnimating` 拒收 delta 全部还是 M3 的**，没有一行自写物理。
2. **指示器必须 `padding(top = headerHeight)`**：页眉是浮层（§4.4），不让位就整段藏在纸底下。
3. **`PullSlotIndicator` 只读 `state.distanceFraction`**，用 `Modifier.graphicsLayer { translationY = … }`（或
   `Modifier.pullToRefreshIndicator(state, isRefreshing, threshold)`，见 `159-186`）驱动，
   **不要**再往任何 `mutableFloatStateOf` 里写每帧值。

还有一处**观感差异必须先跟主人讲清**：现在的槽是**页眉的一部分**（`FeedScreen.kt:697-706` 在页眉 Column 里），
槽长高 → `onSizeChanged` 更新 `headerPx` → 列表的 `contentPadding.top`（`listTopPad`）跟着变大，
所以"下拉会把内容一起推下去"。**官方 M3 和 Accompanist 都不推内容**：指示器浮在内容之上滑下来（`136-142` 只有一层 Box，
.content 上没有任何 offset）。想保留"推内容"就在 content 外层补一行、且只走图层：

```kotlin
Box(Modifier.fillMaxSize()
    .graphicsLayer { translationY = state.distanceFraction * threshold.toPx() }) { content() }
```

建议第一版**先不补**，让 M3 的原样手感落地（内容不位移、只有指示器下探），主人看过真机再决定要不要这一行——
补上就等于"用官方手势 + 自绘推动作"，物理仍然只有一套。

### 6.3 要动的文件/层

| 文件 | 动什么 | 层 |
|---|---|---|
| `app/src/main/java/cn/dkarbon/enroute/ui/feed/FeedScreen.kt` | 删 402–412 的 `pull/pullHold/pullArmed`、419–468 的 `collapseConnection`、487–507 的 settle `LaunchedEffect`、523–528 的收槽效果；`697-706`（页眉 Column 里的 `PullSlot(heightPx = { pull.floatValue })`）改由 `distanceFraction` 驱动 | UI 手势层 |
| 同上 | 在 `Box { HorizontalPager(...) }`（542）里，用 §6.2 的 `FeedPullContainer` **包住 `HorizontalPager`**（一份 state 管全部频道；不要每页一个 Box，否则切频道会各转一个圈） | UI 布局层 |
| same | `isRefreshing` 用 `ui.loading` 包一层最短停留（§2.5 的 `rememberWithMinRefreshingDuration(700)`），`onRefresh = vm::refresh` | UI → VM |
| `app/src/main/java/cn/dkarbon/enroute/ui/feed/FeedPullGesture.kt` | `PullTracker` 的位移累加/`release()` 判定整段作废；**只保留**（可选）一个 `isArmed` 的辅助公式给自绘槽读——但更干净的做法是直接删，`FeedPullGestureTest.kt` 相应改成测 `tensionPercent` 纯函数 | 手势判定层 |
| `app/src/main/java/cn/dkarbon/enroute/ui/feed/PullSlot.kt`（新）或 FeedScreen 内私有 Composable | 自绘槽：`distanceFraction` → 高度/球位/摆角；刷新中停在阈值高度；结果槽（`pullResult`）与它解耦，照旧作为列表顶部一行 | 视觉层 |
| 页眉显隐（473–483） | **不动**。现在是"列表滚过页眉高度就收起"，与手势无关，也就没有 §4.2 那种"先展开头部"的分支 | — |
| `app/src/test/java/cn/dkarbon/enroute/FeedPullGestureTest.kt` | 依赖 `PullTracker` 的断言删掉/重写；新增"tensionPercent 在 L=2 时恰为 1、越线位移单调"这类纯函数测试 | 测试 |

**依赖：不改。** 不用升 BOM、不用加 material3 版本号、不用装 accompanist；`material-icons-core` 不受影响。
唯一新增的是文件里加 `@OptIn(ExperimentalMaterial3Api::class)`。

### 6.4 页眉那块的取舍，明确写一遍

我们的页眉是**两态浮层**（滚过就收、退回 4 dp 才放），它不参与手势、也不跟手位移。这意味着：

- 采用 `Modifier.pullToRefresh` 后，**不存在"下拉先展开页眉"**这个分支——页眉本来就归列表滚动管，下拉只属于刷新。
  这比 Metrolist 那套"大标题栏跟手折叠 + 下拉刷新"更简单，也就更不容易互相打架；
- 如果将来页眉要改成**跟手折叠**，顺序必须按 §4.2 固定：**页眉 connection 在最外层 Box，pullToRefresh 在内层**，
  且页眉的 `onPreScroll` 要保持"改 `heightOffset` 并吃 y、吃不下了返回 Zero"（`AppBar.kt:2354-2365` 那 12 行），
  否则会出现"下拉时页眉和指示器同时动"的双头马车。
- `onPreScroll` 在 `isRefreshing` 时不要额外吃 delta（§4.3）：让 delta 漏给列表，刷新中照常滚动。

### 6.5 参数清单（写代码时照这个填）

| 参数 | 取值 | 来源 |
|---|---|---|
| `threshold` | `screenHeightDp.dp / 3`（主人 2026-12-06 口径；等效行业值是 80 dp） | `docs/设计-下拉刷新手感.md` + `PullToRefresh.kt:427` |
| 拖动阻尼 | 不自己乘系数，交给 `DragMultiplier=0.5`（手指 2 px → 1 px） | `PullToRefresh.kt:677` |
| 越线橡皮筋 | 官方 `tensionPercent = L - L²/4`，上限 +100% 阈值 | `PullToRefresh.kt:382-397` |
| 松手回弹 | `spring(DampingRatioNoBouncy=1f, StiffnessMedium=1500f)` | `AnimationSpec.kt:145-149` |
| 刷新最短停留 | 700 ms（Feeder）；想更稳用 1500 ms（Proton），但我们的抓取常 >1 s，700 够 | §2.5 |
| 结果槽驻留 | 2 600 ms（现状，只有全成功才自动收） | `FeedScreen.kt:211, 516-519` |
| 刷新中行为 | `distanceFraction` 固定在 1.0（阈值高度），delta 不吃，列表可滚 | `PullToRefresh.kt:341-352` |
| 触发条件 | `adjustedDistancePulled > thresholdPx`，**仅此一条**（删掉速度/驻留门限） | `PullToRefresh.kt:358` |
| 指示器让位 | `padding(top = headerPx)` | §4.4 |

### 6.6 为什么这套能在"不改视觉"的前提下救手感

- **位移曲线**：`snapTo` 每帧 = 真正 1:1，没有动画参与（我们现在的 `animate` 抢写就是"不跟手"的主因）；
- **松手判定**：`onPreFling` 一次到位，没有 200 ms 静默窗口；
- **回弹**：临界阻尼 spring，末段自然减速，而不是 180 ms 线性瞬移；
- **刷新中**：指示器钉在阈值高度、不吃 delta（`isRefreshing` 分支），用户能滚也能看见；
- **视觉**：槽的高度/球位/摆角仍由我们自己画，`HardTokens` 不动，页眉浮层不动。

代价说清楚：**`threshold = 1/3 屏` 时，手指仍要拉 ≈ 269 dp 才触发**——这是主人的口径，不是 M3 的锅。
若哪天主人觉得"太远"，只需把这一行改成 `80.dp`，其余代码一行不动（这正是把阈值做成参数的价值）。

---

## 7. 未联网核实项

- `developer.android.com` 的 material3 Release Notes 原文（页面 40 s 超时）。§1.5 的 1.2→1.3 差异**全部由源码差分得出**，
  不引用官方措辞；若需要"官方说改了什么"，补一次联网即可，结论不会变。
- Compose 官方文档里"samples 指向哪个版本"未核实；已知 1.3.1 里**没有** `PullToRefreshDefaults.LoadingIndicator`，
  主分支 sample 抄不得（§5.2）。
- JetNews / Metrolist / Proton / Feeder 的 **commit 级**版本没有逐仓 tag 化（用默认分支 HEAD 读的），
  但它们都 import `androidx.compose.material3.pulltorefresh.PullToRefreshBox`，说明用的是 1.3+ 的 API，结论不受影响。

## 8. 参考清单（可逐条复核）

| 主题 | 位置 | 函数/类 |
|---|---|---|
| M3 1.3.1 入口 | `androidx/compose/material3/pulltorefresh/PullToRefresh.kt:119-143` | `PullToRefreshBox` |
| M3 1.3.1 手势 | 同文件 `256-410` | `PullToRefreshModifierNode`（`onPreScroll/onPostScroll/onPreFling/onRelease/calculateVerticalOffset`） |
| M3 1.3.1 默认值 | 同文件 `413-471, 655-677` | `PullToRefreshDefaults`、`DragMultiplier` |
| M3 1.3.1 状态 | 同文件 `483-555` | `PullToRefreshState`、`PullToRefreshStateImpl` |
| M3 1.2.1 旧 API | `material3-1.2.1/PullToRefresh.kt:104-140, 200-239, 314-343` | `PullToRefreshContainer`、`nestedScrollConnection` |
| 派发顺序 | `compose-ui-1.7.5/NestedScrollNode.kt:73-100` | `NestedScrollNode.onPreScroll/onPostScroll` |
| AppBar 拦截 | `material3-1.3.1/AppBar.kt:2345-2390` | `EnterAlwaysScrollBehavior` |
| spring 常量 | `animation-core/VectorizedAnimationSpec.kt`、`AnimationSpec.kt:145-149, 826-831`、`Animatable.kt:131-132, 234` | `Spring`、`SpringSpec` |
| Accompanist | github.com/google/accompanist `navigation-material/swiperefresh/.../SwipeRefresh.kt`（v0.34.0） | `SwipeRefresh`、`SwipeRefreshState` |
| JetNews | github.com/android/compose-samples `JetNews/.../home/HomeScreens.kt:358-375` | `PullToRefreshBox` + `Indicator` |
| androidx sample | github.com/androidx/androidx `compose/material3/material3/samples/PullToRefreshSamples.kt:231-257` | `PullToRefreshScalingSample` |
| Metrolist（头部+PTR 同页） | github.com/MetrolistGroup/Metrolist `shared/.../screens/HistoryContent.kt:233-241, 428-455` | `PullToRefreshBox` + `exitUntilCollapsedScrollBehavior` |
| Proton Mail（最短停留） | github.com/ProtonMail/android-mail `.../mailbox/MailboxPullToRefreshBox.kt:44-119` | `rememberWithMinRefreshingDuration` |
| Feeder（参数最全） | github.com/spacecowboy/Feeder `.../PullRefreshState.kt:300-335, 396-430` | `PullRefreshDefaults`、`SettleSpec`、`MinRefreshDuration` |
| tivi（按钮式） | github.com/chrisbanes/tivi `common/ui/compose/.../RefreshButton.kt` | `RefreshButton` |
| BOM 解析 | `https://dl.google.com/dl/android/maven2/androidx/compose/compose-bom/2024.10.01/compose-bom-2024.10.01.pom:232-234` | material3 1.3.1 |
