# 调研：Compose「列表头部随滚动收纳 / 回显」的成熟实现，以及与下拉刷新的分层

> 调研对象：`FeedScreen`（资讯列表，`HorizontalPager` + 每页 `LazyColumn`，顶部浮层页眉）。
> 目标：把"自己发明阈值"换成"别人在用、经得起千万设备的手感"的写法。
> 取证口径：全部结论都落到**可复现的源码位置**（仓库 URL + 文件路径 + 函数名 + blob sha / Maven 坐标 + 行号）。
> 版本锚点严格按本项目：Kotlin 2.0.21 / **Compose BOM `2024.10.01`** / minSdk 26。

---

## 0. 一句话结论

**别再用"位置阈值 + 布尔显隐"表达一个本质可逆的连续位移。**
成熟实现（M3 `enterAlwaysScrollBehavior`、JetNews、yokai）把头部位置存成**一个可以为负的位移量**，
上滑时按 `available.y` **1:1 跟手**吃掉、下滑时**同样 1:1 立刻还回来**，只在**松手那一刻**才引入速度（`onPostFling` → `animateDecay` + 50% 吸附）。
"要滑很多次才回来"不是 Compose 的问题，是"用列表是否回到顶部来反推头部该不该出现"这个判据本身的问题。

---

## 1. 取证方法与版本事实（先把地基钉死）

| 事实 | 证据 |
|---|---|
| `2024.10.01` 里 `material3` 是 **1.3.1**（不是 1.3.0、更不是 1.4） | BOM pom 实测；`androidx.compose.material3:material3:1.3.1` |
| 同 BOM 的 `compose ui` 是 **1.7.5** | `androidx.compose.ui:ui:1.7.5` |
| M3 1.3.1 的 `AppBar.kt` 共 **2543 行**、`PullToRefresh.kt` 共 **678 行**；与 1.3.0 的对应文件行号**逐行一致** | 两个 `-sources.jar` 分别解包比对（`commonMain/androidx/compose/material3/AppBar.kt`） |
| `NestedScrollSource` 在 ui 1.7.5 里是 `value class`，只有 `UserInput` / `SideEffect`；`Drag` / `Fling` 已 `@Deprecated` 成别名 | `ui-1.7.5-sources.jar` → `commonMain/androidx/compose/ui/input/nestedscroll/NestedScrollModifier.kt:226/246/252/265/278` |
| `TopAppBarDefaults.enterAlwaysScrollBehavior(scrollableState = …)` 与 `TopAppBarScrollBehavior.isScrollingContentAtStart` 是 **1.4+** 的东西 | `androidx/androidx` main 分支 `AppBar.kt`（blob `36e68661…`）L1748 / L2098；本 BOM 上**不存在**，方案不得依赖 |

抓取方式（可复现）：GitHub 走 `gh api repos/OWNER/REPO/contents/PATH`（`raw.githubusercontent.com` 本机不通）；M3 走 `dl.google.com/android/maven2/.../-sources.jar` 解包。下文所有行号均指**上表这两个版本**的文件行号。

> 说明：`NIA` 一节推翻了提问里的一个假设 —— **`NiaTopAppBarScrollBehavior` 在 Now in Android 里不存在**（见 §3.4），这不影响四个问题的结论，但能省掉一次白跑。

---

## 2. 来源清单

| 编号 | 来源 | 路径（仓库内） | 关键符号 | 版本 / sha |
|---|---|---|---|---|
| **S1** | androidx Material3（**本项目实际编译的那一版**） | `commonMain/androidx/compose/material3/AppBar.kt` | `EnterAlwaysScrollBehavior`、`ExitUntilCollapsedScrollBehavior`、`PinnedScrollBehavior`、`settleAppBar`、`TopAppBarState` | `material3:1.3.1` sources jar，AppBar.kt 2543 行 |
| **S2** | androidx Material3 | `commonMain/androidx/compose/material3/pulltorefresh/PullToRefresh.kt` | `PullToRefreshBox`、`PullToRefreshModifierNode`、`consumeAvailableOffset`、`onRelease` | `material3:1.3.1` sources jar，PullToRefresh.kt 678 行 |
| **S3** | androidx Compose UI | `commonMain/androidx/compose/ui/input/nestedscroll/NestedScrollNode.kt` | `onPreScroll` / `onPostScroll` / `onPreFling` / `onPostFling` 的派发次序 | `ui:1.7.5` sources jar，L73–L110 |
| **S4** | android/compose-samples（**官方样例里唯一同时用折叠顶栏 + `PullToRefreshBox` 的页面**） | `JetNews/app/src/main/java/com/example/jetnews/ui/home/HomeScreens.kt` | `HomeAppBar` / `HomeTopAppBar` / `LoadingContent` / `PostList` | `android/compose-samples` 当前 main，blob `c2aa6829f11525767706d3e35b697b6d1a5e81a8`，710 行 |
| **S5** | androidx Material3 官方样例 | `compose/material3/material3/samples/.../appbar/AppBarSamples.kt` | `EnterAlwaysTopAppBar` | `androidx/androidx` main，blob `a40750729b37d2dffc13949c2f6db993a04f8981`，97269 B |
| **S6** | androidx Material3 官方样例 | 同上目录 `pulltorefresh/PullToRefreshSamples.kt` | `PullToRefreshSample` | blob `4099b66cb062d6550b2ac3986078b4b833f72bd1` |
| **S7** | null2264/yokai（真实在用的 Compose 客户端，自己扩了 M3 没做的 `EnterAlwaysCollapsed`） | `presentation/core/src/main/java/yokai/presentation/core/JayAppBarScrollBehavior.kt` | `EnterAlwaysCollapsedAppBarScrollBehavior`、`settleAppBar`、`isAtTop` | 当前 main，blob `9fb5d45d8d2f2de2502310f5d335437d02023629`，33049 B |
| **S8** | chrisbanes/tivi（成熟第三方客户端） | `common/ui/compose/src/commonMain/kotlin/app/tivi/common/compose/ui/AppBar.kt` | `TiviRootScreenAppBar(scrollBehavior: TopAppBarScrollBehavior? = null)` | main（最后 push 2024-11-12），blob `578ceee5c9fb5b9d371c767ccfc9d34263085616`，1860 B |
| **S9** | android/nowinandroid | `core/designsystem/.../component/TopAppBar.kt`；`app/.../ui/NiaApp.kt` | `NiaTopAppBar`、`shouldShowTopAppBar` | main，blob `ece8e0259222bad075b4bf1b9724f1c874fe0dec`（3285 B）/ `a0e36e723fc2cef20ab466bece27868e77546ee4`（300 行） |

URL 前缀：`https://github.com/androidx/androidx/blob/androidx-main/compose/`（S1/S2/S5/S6 对应 `material3/material3/src/commonMain/...` 与 `material3/material3/samples/...`）、`https://github.com/android/compose-samples/blob/main/`（S4）、`https://github.com/null2264/yokai/blob/main/`（S7）、`https://github.com/chrisbanes/tivi/blob/main/`（S8）、`https://github.com/android/nowinandroid/blob/main/`（S9）。

---

## 3. 问题一：成熟实现判定「该收 / 该显」用的是位移、速度，还是二者结合？

### 3.1 M3 1.3.1：**滚动过程中只用位移，速度只在松手后出现**

拖拽阶段（`onPreScroll` / `onPostScroll`）里**没有 velocity 入参**，所以这一步只可能是位移判据。
（S1，`AppBar.kt`，`private class EnterAlwaysScrollBehavior`，L2345–L2391，原文：）

```kotlin
@OptIn(ExperimentalMaterial3Api::class)
private class EnterAlwaysScrollBehavior(
    override val state: TopAppBarState,
    override val snapAnimationSpec: AnimationSpec<Float>?,
    override val flingAnimationSpec: DecayAnimationSpec<Float>?,
    val canScroll: () -> Boolean = { true }
) : TopAppBarScrollBehavior {
    override val isPinned: Boolean = false
    override var nestedScrollConnection =
        object : NestedScrollConnection {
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

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (!canScroll()) return Offset.Zero
                state.contentOffset += consumed.y
                if (state.heightOffset == 0f || state.heightOffset == state.heightOffsetLimit) {
                    if (consumed.y == 0f && available.y > 0f) {
                        // Reset the total content offset to zero when scrolling all the way down.
                        // This will eliminate some float precision inaccuracies.
                        state.contentOffset = 0f
                    }
                }
                state.heightOffset = state.heightOffset + consumed.y
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val superConsumed = super.onPostFling(consumed, available)
                return superConsumed +
                    settleAppBar(state, available.y, flingAnimationSpec, snapAnimationSpec)
            }
        }
}
```

三件事读出来：

1. **`heightOffset` 是一个可为负的位移量**，不是布尔、不是"进度"；`TopAppBarState` 的 setter 把它 clamp 在 `[heightOffsetLimit, 0]`（S1，L1331–L1335）：
   ```kotlin
   set(newOffset) {
       state = newOffset
           .coerceIn(minimumValue = heightOffsetLimit, maximumValue = 0f)
   }
   ```
2. **`onPreScroll` 不区分方向**，`state.heightOffset + available.y` —— 所以在 pre 阶段，**向下（`available.y > 0`）的位移同样第一时间把头部还回来**。这就是"一有向下位移就回"。
3. **惯性也收纳**，因为列表自身甩动的 `consumed.y` 走的是 `onPostScroll`，那里同样 `heightOffset += consumed.y`。所以"M3 的 enterAlways 本来就是'甩动也收'"，不需要额外写。

### 3.2 速度真正的落点：`settleAppBar`（松手之后）

S1，`AppBar.kt`，`private suspend fun settleAppBar`，L2479–L2529 原文：

```kotlin
private suspend fun settleAppBar(
    state: TopAppBarState,
    velocity: Float,
    flingAnimationSpec: DecayAnimationSpec<Float>?,
    snapAnimationSpec: AnimationSpec<Float>?
): Velocity {
    // Check if the app bar is completely collapsed/expanded. If so, no need to settle the app bar,
    // and just return Zero Velocity.
    // Note that we don't check for 0f due to float precision with the collapsedFraction
    // calculation.
    if (state.collapsedFraction < 0.01f || state.collapsedFraction == 1f) {
        return Velocity.Zero
    }
    var remainingVelocity = velocity
    // In case there is an initial velocity that was left after a previous user fling, animate to
    // continue the motion to expand or collapse the app bar.
    if (flingAnimationSpec != null && abs(velocity) > 1f) {
        var lastValue = 0f
        AnimationState(
                initialValue = 0f,
                initialVelocity = velocity,
            )
            .animateDecay(flingAnimationSpec) {
                val delta = value - lastValue
                val initialHeightOffset = state.heightOffset
                state.heightOffset = initialHeightOffset + delta
                val consumed = abs(initialHeightOffset - state.heightOffset)
                lastValue = value
                remainingVelocity = this.velocity
                // avoid rounding errors and stop if anything is unconsumed
                if (abs(delta - consumed) > 0.5f) this.cancelAnimation()
            }
    }
    // Snap if animation specs were provided.
    if (snapAnimationSpec != null) {
        if (state.heightOffset < 0 && state.heightOffset > state.heightOffsetLimit) {
            AnimationState(initialValue = state.heightOffset).animateTo(
                if (state.collapsedFraction < 0.5f) {
                    0f
                } else {
                    state.heightOffsetLimit
                },
                animationSpec = snapAnimationSpec
            ) {
                state.heightOffset = value
            }
        }
    }

    return Velocity(0f, remainingVelocity)
}
```

判据树：**已完全展开/完全收起 → 什么都不做**；**有速度（`|v| > 1f`）→ 先按速度继续走一段（decay）**；**还停在中间 → 按 50% 吸附到近端**。

### 3.3 yokai 的扩展版：把 `EnterAlwaysCollapsed` 补进 M3 没给的那一档

S7 文件头自述：

> `A heavily modified version of [androidx.compose.material3.SearchBarScrollBehavior]. Modified to enable EnterAlwaysCollapsed, a scroll behavior that missing from M3 library.`

它的 `onPreScroll` 比 M3 多两件事（S7，`JayAppBarScrollBehavior.kt`，`EnterAlwaysCollapsedAppBarScrollBehavior.nestedScrollConnection`）：

```kotlin
override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
    // Don't intercept if scrolling down.
    val scrollCheck = {
        available.y > 0f &&
            when {
                !isTopAndTotalPxValid -> true
                searchHeightPx > 0f -> rawTopScrollOffset + topHeightPx - insetPaddingForSearchPx >= 0f
                else -> rawTopScrollOffset >= 0f
            }
    }
    // Only gate on canScroll() while fully at rest (expanded). Gating on it at any
    // other scroll offset creates a deadlock: while the app bar is only partially
    // collapsed, the content's viewport is still shrunk by the app bar's reserved
    // padding, so the content can report "nothing left to scroll" even though there's
    // more of it to reveal once the app bar finishes collapsing. If we refuse to
    // collapse the app bar in that case, neither the app bar nor the content will ever
    // move again.
    val blockedAtRest = !canScroll() && scrollOffset == 0f
    if (blockedAtRest || scrollCheck()) return Offset.Zero

    val prevHeightOffset = scrollOffset
    scrollOffset += available.y
    val consumedY = scrollOffset - prevHeightOffset
    return if (consumedY != 0f) {
        // We're in the middle of top app bar collapse or expand.
        // Consume only the amount that was actually applied (it may have been
        // clamped), leaving the rest for the scrollable content below.
        Offset(0f, consumedY)
    } else {
        Offset.Zero
    }
}
```

> 这段话里有两个可直接搬的经验：
> ① `canScroll()` 只在**完全静止（expanded）**时才当门闸，否则会死锁（头部卡在半收状态、列表又"没得滚"，两边都不动）；
> ② **返回"实测量"而不是 `available.copy(x = 0f)`** —— 见 §7 的"黏"根因。

### 3.4 其他来源分别怎么判

- **Now in Android（S9）**：`NiaTopAppBar` 根本没有 `scrollBehavior` 参数（`TopAppBar.kt` 全文 3285 B，只有 `title` / `navigationIcon` / `actions` / `colors` / `testTag`）。`NiaApp.kt` 的顶栏显隐是布尔：L222 `var shouldShowTopAppBar = false`、L225 `shouldShowTopAppBar = true`、L251 `if (shouldShowTopAppBar)`。→ **提问里的 `NiaTopAppBarScrollBehavior` 不存在**；NIA 在这件事上不是参考答案（它的滚动收纳在 `NiaApp` 层根本没做）。
- **Tivi（S8）**：只有一层透传 —— `TiviRootScreenAppBar(..., scrollBehavior: TopAppBarScrollBehavior? = null)` 把它直接喂给 `TopAppBar`。**不自己写 `NestedScrollConnection`**。这也是个信号：成熟项目的选择是"用库给的判据，不发明"。
- **JetNews（S4）**：见 §4.1 / §6，是全套样例里唯一的"折叠顶栏 + 下拉刷新"同屏样本。

**问题一小结**：**判据 = 位移（1:1、方向无关）；速度只用于松手后的余量续走与 50% 分档。** 没有一家在拖拽期拿速度做门槛。

---

## 4. 问题二：回显门槛 —— 为什么用户觉得"要滑很多次才回来"

### 4.1 三种门槛，差别是数量级

| 行为 | 回显条件 | 代码位置 | 体感 |
|---|---|---|---|
| `enterAlwaysScrollBehavior`（M3 默认推荐） | **向下位移的第一像素就回**，1:1 | S1 L2354–L2365（`onPreScroll` 不分方向） | 最跟手；用户"想它出来它就出来" |
| `exitUntilCollapsedScrollBehavior` | **必须滑到列表最顶**才回 | S1 L2420–L2422（`if (!canScroll() || available.y > 0f) return Offset.Zero`）+ L2456–L2462（只有列表滚不动了才 `heightOffset += available.y`） | 这就是"要滑很多次"的典型 |
| NIA 式布尔 | 由业务条件直接出现/消失 | S9 `NiaApp.kt` L251 | 与手势无关 |

`exitUntilCollapsedScrollBehavior` 的那一行是整件事的钥匙（S1，`AppBar.kt`，`private class ExitUntilCollapsedScrollBehavior`，L2420–L2422 原文）：

```kotlin
override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
    // Don't intercept if scrolling down.
    if (!canScroll() || available.y > 0f) return Offset.Zero
```

**向下（`y > 0`）在 pre 阶段一律放行 → 头部一动不动**，只在 post 阶段、列表自身已经吃不下（`available.y > 0` 却有剩余）时才补偿（L2456–L2462）。所以"顶栏得等你滚回顶部"。

### 4.2 我们现在的写法，等价于第三种（更严格）

`app/src/main/java/cn/dkarbon/enroute/ui/feed/FeedScreen.kt`，L473–L483 原文：

```kotlin
LaunchedEffect(listStateSlot.value, headerPx.intValue) {
    val st = listStateSlot.value ?: return@LaunchedEffect
    val h = headerPx.intValue
    if (h <= 0) return@LaunchedEffect
    val hy = with(density) { HeaderHysteresis.toPx().toInt() }
    snapshotFlow {
        if (st.firstVisibleItemIndex > 0) Int.MAX_VALUE else st.firstVisibleItemScrollOffset
    }.collect { off ->
        headerShown.value = if (headerShown.value) off < h else off < h - hy
    }
}
```

判据是 **`firstVisibleItemScrollOffset`（列表首条相对视口的偏移）**：

- 收起要求 `off >= h`（首条被推到页眉高度之外），
- 回显要求 `off < h - 4dp` —— 也就是**列表内容必须真的退回离顶 4dp 以内**。

页眉本身是浮层、`contentPadding.top` 一直预留 `h`（L540–L541 注释、L576 `topPadding = listTopPad`），所以**头部收不收都不改变列表的坐标原点**；用户得把列表从"滚过一整块页眉"的位置**手动滚回顶部附近**，那一下注定要滑很多次（一次 fling 不一定回到 0，常常要补几下）。再加 120ms `tween`（L223 `HeaderFadeMs`、L384–L386）和 4dp 滞回（L220），观感就是"黏住 → 突然消失 → 要滑半天才回来"。

### 4.3 结论

- **回显"一有向下位移就回"是成熟做法**（M3 `enterAlways`、yokai 的 collapsed 变体同款），且**不需要累积到一定量**。
- 需要"累积"的只有下拉刷新（`PullToRefresh` 的 `distancePulled`），那属于刷新阈值，不属于头部。
- 我们的 `h - hysteresis` 判据属于 `exitUntilCollapsed` 的同族（"回到顶部才回显"），**必须换掉**。

---

## 5. 问题三：抖动抑制 —— 可抄的三段

### 5.1 已经到底 / 已经到顶 → 直接退出，不做动画

S1 `settleAppBar` L2489–L2491：`if (state.collapsedFraction < 0.01f || state.collapsedFraction == 1f) return Velocity.Zero`。
（`< 0.01f` 而不是 `== 0f`，注释写明是浮点精度考虑。）

### 5.2 只在"停在中间"时才吸附，且按 50% 近端吸附

S1 L2513–L2525（上面已贴）：`if (state.heightOffset < 0 && state.heightOffset > state.heightOffsetLimit)` 才 `animateTo(if (collapsedFraction < 0.5f) 0f else heightOffsetLimit)`。
→ 中间态**永远不会被冻结住**，也不会因为"离得远就慢慢挪"而反复过冲。

### 5.3 方向翻转不需要"清零累积量"，因为它压根没有累积量

这是最值得抄的一条思路：M3 / yokai / JetNews **都没有**"方向翻转时清零累计位移"这类补丁，因为状态本体是**可逆的位移**（`heightOffset`），反转方向只是把同一个数加回去，天然连续、天然无跳变。

真正需要"清零"的只有下拉刷新的累积量，而它的做法是**每次 post-scroll 都从 `distancePulled` 重算**，而不是跨帧累加判断"方向"（S2，`PullToRefresh.kt`，`consumeAvailableOffset`，L341–L352 原文）：

```kotlin
/** Helper method for nested scroll connection */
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
```

`coerceAtLeast(0f)` 一句同时完成"不下穿零点"和"零位吸附"。

### 5.4 yokai 的 `isAtTop` 门控：**换 clamp 区间**，而不是换显隐

S7，`JayAppBarScrollBehavior.kt`，`EnterAlwaysCollapsedAppBarScrollBehavior.scrollOffset` 的 setter：

```kotlin
override var scrollOffset: Float
    @FrequentlyChangingValue get() = _scrollOffset
    set(newOffset) {
        _scrollOffset = if (isAtTop() || !isTopAndTotalPxValid) {
            newOffset.fastCoerceIn(scrollOffsetLimit, 0f)
        } else {
            newOffset.fastCoerceIn(-totalHeightPx, if (searchHeightPx > 0f) -(topHeightPx + bottomHeightPx) + insetPaddingForSearchPx else -bottomHeightPx)
        }
    }
```

`isAtTop` 来自列表状态（S7，`enterAlwaysCollapsedAppBarScrollBehavior(listState = …)`）：

```kotlin
val canScroll by remember {
    derivedStateOf { listState.canScrollForward || listState.canScrollBackward }
}
val isAtTop by remember {
    derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
}
```

注意它用 `isAtTop` 干的事是：**允许谁被 clamp**（在顶部时允许一路回到 0；不在顶部时只允许在"收起后的余量"区间里动），**不是**拿它决定显示/隐藏。这是"状态连续、门控作用在边界上"的写法。

`canScroll` + `isAtTop` 两个 `derivedStateOf` 是本仓库可以照抄的最小形态。

### 5.5 抖动抑制的反面：**不要把"淡出动画"叠加在位移上**

我们现在的页眉位移是 `translationY = -12.dp.toPx() * (1f - headerFade)`（L591–L595）——位移由 120ms `tween` 的 alpha 驱动。位移一旦由动画驱动，就必然与手指脱钩；上滑时"先等动画"、下滑时"再等动画"，双向都慢半拍，抖动时两个动画互相追。成熟实现里**位移只有两个来源**：`available.y`（手指）和 `settleAppBar`（松手后的 spring），没有第三个。

---

## 6. 问题四：与下拉刷新共存 —— 谁先消费，官方怎么分层

### 6.1 派发次序是硬规则：pre 阶段祖先先、post 阶段子先

S3，`ui:1.7.5`，`commonMain/androidx/compose/ui/input/nestedscroll/NestedScrollNode.kt`，L73–L110 原文：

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

override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {

    val selfConsumed = connection.onPostFling(consumed, available)
    val parentConsumed = parentConnection?.onPostFling(
        consumed + selfConsumed,
        available - selfConsumed
    ) ?: Velocity.Zero
    return selfConsumed + parentConsumed
}
```

**`pre` = 外→内（祖先先看）；`post` = 内→外（子先看）。** 记住这一条，`nestedScroll` 挂在哪就等于排在队列的哪个位置，不需要"抢"。第二个人拿到的永远是**减去前一个人已消费后剩下的量**（`available - parentPreConsumed`）。

### 6.2 `PullToRefresh` 的两条取舍：**上滑在 pre 收，下滑在 post 收**

S2，`PullToRefresh.kt`，`PullToRefreshModifierNode`，L294–L324 原文：

```kotlin
override fun onPreScroll(
    available: Offset,
    source: NestedScrollSource,
): Offset =
    when {
        state.isAnimating -> Offset.Zero
        !enabled -> Offset.Zero
        // Swiping up
        source == NestedScrollSource.UserInput && available.y < 0 -> {
            consumeAvailableOffset(available)
        }
        else -> Offset.Zero
    }

override fun onPostScroll(
    consumed: Offset,
    available: Offset,
    source: NestedScrollSource
): Offset =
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
```

读法：

- **`onPreScroll` 里只会"收回"（`available.y < 0`），从不在 pre 阶段"拉出"**。于是任何挂在它**里面**（更靠近列表）的连接，在**下拉**这件事上永远先轮到 —— 这正是"头部先出、再轮到刷新圈"的机制来源，**不需要写任何互斥代码**。
- **拉出只发生在 `onPostScroll`**，也就是列表已经"滚不动"的余量。刷新圈只吃"列表已经到顶之后多出来的手指位移"，永远不会和列表滚动打架。
- 另外两处值得抄：`source == NestedScrollSource.UserInput` 过滤（动画/fling 不能误触发刷新）；`state.isAnimating` 期间两条都返回 `Offset.Zero`。

阈值与吸附（S2）：`PullToRefreshDefaults.PositionalThreshold = 80.dp`（L427）；松手判定在 `onRelease`（L355–L362）——`adjustedDistancePulled > thresholdPx` 才 `animateToThreshold() + onRefresh()`，否则 `animateToHidden()`。

### 6.3 官方样例的实际分层（JetNews，S4）

`HomeScreens.kt`，`HomeAppBar` L247–L261 原文：

```kotlin
    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(topAppBarState)
    Scaffold(
        snackbarHost = { JetnewsSnackbarHost(hostState = snackbarHostState) },
        topBar = {
            if (showTopAppBar) {
                HomeTopAppBar(
                    openDrawer = openDrawer,
                    topAppBarState = topAppBarState,
                )
            }
        },
        modifier = modifier,
    ) { innerPadding ->
        val contentModifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
```

刷新与列表在 `LoadingContent` → `PullToRefreshBox`（L358–L373 原文）：

```kotlin
        val refreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = loading,
            onRefresh = onRefresh,
            content = { content() },
            state = refreshState,
            indicator = {
                Indicator(
                    modifier = modifier
                        .align(Alignment.TopCenter)
                        .padding(),
                    isRefreshing = loading,
                    state = refreshState,
                )
            },
        )
```

而 `content()` 里最终是 `PostList`（L404–L407 `LazyColumn(modifier = modifier, contentPadding = contentPadding, state = state)`），而 `modifier` 就是上面的 `contentModifier`。

**层次因此是：`Scaffold(topBar = 顶栏)` → 内容区 → `PullToRefreshBox` → `LazyColumn(nestedScroll = 顶栏连接)`。**

由此得到的消费次序（下拉）：`PullToRefresh`（最外，pre/y>0 返回 Zero）→ 顶栏连接（pre/y>0 按 1:1 展开）→ 列表（到顶，吃不下）→ post 阶段回到 `PullToRefresh`（此时才拉出刷新圈）。
**"顶栏先出、刷新圈后出"是层级自动给出的，不是特判。**

### 6.4 这份样例有一个坑，值得单独记一笔（避免照抄）

`HomeAppBar` 把 **`pinnedScrollBehavior` 的 connection 挂到了列表**（L248 创建、L261 使用），而 `HomeTopAppBar` 的默认参数是 **`enterAlwaysScrollBehavior(topAppBarState)`**（L608–L610，L646 传给 `CenterAlignedTopAppBar`）。两者共用同一个 `topAppBarState`（L247 / L255 传入）。但 `PinnedScrollBehavior` 的 connection **只写 `contentOffset`，从不写 `heightOffset`**（S1，L2308–L2325）：

```kotlin
private class PinnedScrollBehavior(
    override val state: TopAppBarState,
    val canScroll: () -> Boolean = { true }
) : TopAppBarScrollBehavior {
    override val isPinned: Boolean = true
    override val snapAnimationSpec: AnimationSpec<Float>? = null
    override val flingAnimationSpec: DecayAnimationSpec<Float>? = null
    override var nestedScrollConnection =
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (!canScroll()) return Offset.Zero
                if (consumed.y == 0f && available.y > 0f) {
                    // Reset the total content offset to zero when scrolling all the way down.
                    // This will eliminate some float precision inaccuracies.
                    state.contentOffset = 0f
                } else {
                    state.contentOffset += consumed.y
                }
                return Offset.Zero
            }
        }
}
```

→ **代码级推断（未跑样例复核）：JetNews 这份页面的顶栏高度折叠其实没有生效，只有 `contentOffset` 带来的底色/滚动容器效果。**
教训：**"挂到列表上的 connection"和"装在 AppBar 上的 behavior"必须是同一个实例、同一种语义**，否则静默失效。我们的方案必须显式共享一个对象（见 §8）。

### 6.5 `onPreScroll` 返回 `Offset.Zero` vs 返回消费量：唯一正确的取舍

- **只返回"我真正用掉的量"**。返回 `Offset.Zero` 表示"我不要这一段，后面的可以拿"，返回超量则会让下游少收，体感"吃掉一段位移"。
- M3 `EnterAlwaysScrollBehavior` 在这里用的是 **`available.copy(x = 0f)`（全吃）**（S1 L2361），即使 `heightOffset` 已被 clamp 只挪了其中一部分 —— **这是 M3 在小位移场景"发黏"的一个真实原因**：被 clamp 掉的那部分 y 直接蒸发。
- yokai 改成返回实测量，并把理由写进注释（S7，见 §3.3）：
  ```kotlin
  val consumedY = scrollOffset - prevHeightOffset
  return if (consumedY != 0f) Offset(0f, consumedY) else Offset.Zero
  ```
  → **我们的实现照 yokai 这一版，不照 M3 那一版。**

### 6.6 `userScrollEnabled`

**结论：保持 `true`，不要拿它做"与刷新互斥"的开关。**

- `userScrollEnabled = false` 会连列表的滚动派发一起摘掉（指针输入不再进 `scrollable`），挂在它**祖先**的头部连接也就收不到任何 `available` —— 头部会一起"冻住"，而且收不起、也回不来。
- 真正的互斥应该由**层级**（§6.1/§6.3）与**`NestedScrollSource.UserInput` 过滤**（§6.2）表达，这两件事都不需要动 `userScrollEnabled`。
- 本项目当前也没设这个参数（`FeedScreen.kt` L1595 `LazyColumn(`），无需改动。

---

## 7. 四种行为对照表（选型用）

| 行为 | 上滑 | 下滑 | 松手 | 适合 |
|---|---|---|---|---|
| `pinnedScrollBehavior`（S1 L2301–L2326） | 不动，只记 `contentOffset` | 不动 | 不动 | 顶栏常驻、只要"内容在它下面滚过"的底色/阴影变化 |
| `enterAlwaysScrollBehavior`（S1 L2345–L2391） | 1:1 收 | **1:1 立刻回** | decay + 50% snap | 资讯流、社交流的"吸收式"页眉（微博/Twitter 观感） |
| `exitUntilCollapsedScrollBehavior`（S1 L2410–L2472） | 1:1 收 | **必须滑到最顶**才回 | decay + 50% snap | 只有"页面顶端才是原点"的场景（长详情页） |
| `enterAlwaysCollapsed`（yokai，S7） | 先收大块、再收小块（分档 clamp 区间） | 反向按档还回 | decay + 50% snap | 多层头部（搜索栏 + 标题 + 底栏）各自分档 |

**我们这个页面是"浮层页眉 + 列表预留高度"，语义上等于 `enterAlways`。**

---

## 8. 对我们的具体建议（**唯一方案**，不列备选）

### 8.1 方案：页眉位移状态机（自研 40 行 connection，照 yokai 的"返回实测量"写法）

一句话：**保留现在"页眉浮层 + `contentPadding.top` 预留高度 + 列表坐标不动"的骨架**（这是对的，任何一帧都不改布局尺寸），
**把"`headerShown` 布尔 + `snapshotFlow(firstVisibleItemScrollOffset)` + 120ms tween"整块换成一个 `MutableFloatState` 位移 + 一个 `NestedScrollConnection`。**

不采用 M3 的 `TopAppBar`（我们的页眉是三层结构：标题行 + 筛选 chip + 品牌区，塞不进 `TopAppBar` 的 `title`/`actions` 槽），
但**判据、吸附、门控全部照 M3/yokai**。

### 8.2 对四个问题的逐条落地

| 问题 | 方案里的处理 | 依据 |
|---|---|---|
| **1 判据** | 只用位移：`offset += available.y`，clamp 到 `[-h, 0]`；速度只在 `onPostFling` 里用（`AnimateDecay` + 50% 吸附） | S1 L2354–L2391 / L2479–L2529；S7 同构 |
| **2 回显门槛** | **向下第一像素就回**：`onPreScroll` 不区分方向（去掉现在"只在 `available.y < 0` 时才理"的分支）；**删掉 `off < h - hy` 那套"回顶才显"判据**，`HeaderHysteresis` 与 `HeaderFadeMs` 一起删 | S1 L2354；对比 S1 L2422（反面） |
| **3 抖动抑制** | ① `collapsedFraction < 0.01f \|\| == 1f` 时 `settle` 直接返回 `Velocity.Zero`；② 只有"停在中间"才 50% 吸附；③ 位移只由手指 + spring 两个来源驱动，**去掉 `translationY = -12dp * (1-fade)` 与 `tween(120)`**；④ 方向翻转无需清零（状态可逆） | S1 L2489–L2525；S7 `settleAppBar`；§5.3 |
| **4 与刷新共存** | `nestedScroll` 挂在**页眉连接**上、位置在 `PullTracker` 的**内层**（更靠近列表）：下拉时先让页眉展开，页眉到 0 后剩下的 y 才进 `PullTracker.feed()`；上滑时页眉先收，收满后剩余才给列表 | S3 L73–L110（pre 外→内）；S2 L294–L324（刷新只在 post 拉出）；S4 §6.3 |

### 8.3 代码骨架（**建议代码**，非原文；关键判据照抄 S1/S7）

```kotlin
// ① 状态：一个可为负的位移 + 一个高度上限。放 rememberSaveable，跨配置变更不丢。
class HeaderCollapseState(initialOffset: Float = 0f) {
    var offset by mutableFloatStateOf(initialOffset)   // [-limit, 0]
        private set
    var limit by mutableFloatStateOf(0f)               // = -headerPx
        private set
    val collapsedFraction: Float
        get() = if (limit != 0f) offset / limit else 0f

    fun setLimit(px: Float) {                         // onSizeChanged 里调
        limit = -px
        offset = offset.coerceIn(limit, 0f)           // 高度变了先夹住，别让旧 offset 越界
    }
    fun applyDelta(delta: Float): Float {             // 返回"真正用掉的量"
        val before = offset
        offset = (offset + delta).coerceIn(limit, 0f)
        return offset - before
    }
    fun snapTo(target: Float) { offset = target.coerceIn(limit, 0f) }
}

// ② 连接：pre 阶段双向 1:1，post 阶段只补"列表吃不下"的余量，fling 后 settle。
val headerConnection = remember(state) {
    object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // 上滑：页眉先收（吃掉能吃的部分，剩下给列表）
            if (available.y < 0f) {
                val used = state.applyDelta(available.y)
                return if (used != 0f) Offset(0f, used) else Offset.Zero
            }
            // 下滑：页眉先展开（第一像素就回），列表滚不动时才把余量交给下拉槽
            if (available.y > 0f && state.offset < 0f) {
                val used = state.applyDelta(available.y)
                return if (used != 0f) Offset(0f, used) else Offset.Zero
            }
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y <= 0f) return Offset.Zero          // 下滑余量留给 PullTracker
            if (state.offset >= 0f) return Offset.Zero         // 页眉已全出，剩下的全给下拉槽
            val used = state.applyDelta(available.y)
            return if (used != 0f) Offset(0f, used) else Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            settle(available.y)
            return Velocity.Zero
        }

        private suspend fun settle(velocity: Float) {
            if (state.collapsedFraction < 0.01f || state.collapsedFraction == 1f) return
            snapSpec?.let { spec ->
                if (state.offset < 0f) {
                    animate(state.offset, if (state.collapsedFraction < 0.5f) 0f else state.limit, spec) { v, _ ->
                        state.snapTo(v)
                    }
                }
            }
        }
    }
}
```

> 与 M3 的两处刻意差异（都是照 yokai 改的，理由见 §3.3 / §6.5）：
> ① 返回**实测量**（`applyDelta` 的返回值），不是 `available.copy(x = 0f)`；
> ② 下滑只在 `state.offset < 0f` 时介入，页眉全出后立刻 `return Offset.Zero`，把余量干净地交给下拉槽。

### 8.4 要改哪几层 / 哪几行（`FeedScreen.kt`）

| 位置 | 现在 | 改成 |
|---|---|---|
| L376 `headerPx`、L590 `onSizeChanged` | 只记高度供 padding 用 | 保留，**并且**在拿到高度时调 `state.setLimit(it.height.toFloat())` |
| L378–L379 `headerPad` / `listTopPad` | 预留高度 | **保留不动**（浮层骨架是对的，禁止改布局尺寸） |
| L383–L386 `headerShown` + `animateFloatAsState(tween(120))` | 布尔 + alpha 动画 | **删除**；改为页眉 `graphicsLayer { translationY = state.offset }`（`pager` 里的 `headerFade` 若还用于别的视觉，独立保留，但不能再驱动位移） |
| L220 `HeaderHysteresis` / L223 `HeaderFadeMs` | 4dp 滞回 + 120ms | **删除**（回显不再需要门槛） |
| L459–L468（`collapseConnection.onPreScroll` 目前在 `available.y >= 0f` 时直接 `return Offset.Zero`，见 L422） | 页眉与手指完全脱钩 | 换成上面的 `headerConnection.onPreScroll`；`PullTracker` 相关逻辑保留在"页眉已全出"之后 |
| L451–L466 `onPostScroll` | 下滑量全喂 `PullTracker` 并 `return Offset(0f, available.y)` | 先让页眉吃（`applyDelta`），剩余 y 再 `tracker.feed(...)`；返回值=页眉实测量 + 下拉实测量 |
| L473–L483 `LaunchedEffect(snapshotFlow(firstVisibleItemScrollOffset))` | "回顶才显"的根因 | **整块删除** |
| L547 `.nestedScroll(collapseConnection)` 挂在 `HorizontalPager` | 挂在 pager 外侧，对每页列表生效 | 保留位置即可（pager 是列表祖先，pre 阶段先于每页 `LazyColumn`）；不建议下沉到 `FeedPage` 的 `LazyColumn`（多页 pager 会各挂一份，切页时连接身份变化） |
| L1595 `LazyColumn(` 的 `userScrollEnabled` | 未设置 | **保持不设置**（§6.6） |

**顺带回答"状态放哪"**：放 `FeedScreen` 的 `remember`（与 `pull` 槽同级，L408 `PullTracker(...)` 旁边），
因为页眉高度、pager 页、下拉槽三者都在这一层可见；`rememberSaveable` 用 `listSaver`（照 S1 L1384–L1392 的 `TopAppBarState.Saver` 写法：`heightOffsetLimit / heightOffset / contentOffset` 三个数）。

### 8.5 验收自检（改完先自己对一遍，再找主人）

1. 上滑 1cm → 页眉位移 ≈ 1cm，**没有延迟**（没有 120ms 追赶）。
2. 下滑 1mm → 页眉立刻露出 1mm（不是"等列表回到顶部"）。
3. 上下快速抖动 3 秒 → 页眉不来回跳、不闪。
4. 页眉全出后继续下拉 → 刷新圈才开始长；页眉收起时下拉 → 先出页眉，不触发刷新。
5. 甩一下让列表 fling → 页眉跟着收（不是松手就停）。
6. 半收手松开 → 只会落到"全开"或"全收"，不会停在中途。
7. 首条内容始终不被页眉遮住（`contentPadding.top` 预留不变）。

---

## 9. 反面清单（这些是本仓库踩过 / 成熟实现都不做的）

1. ❌ 用 `firstVisibleItemScrollOffset` 和头部高度比较来决定显隐（现在的 L478–L481）——等价于 `exitUntilCollapsed`，注定"要滑很多次"。
2. ❌ 用布尔 + `tween` 表达位移（L383–L386、L591–L595）——两个源都会晚半拍，抖动时互相追。
3. ❌ `onPreScroll` 只处理 `available.y < 0`、对下行一律 `Offset.Zero`（L422）——页眉与手指脱钩，上滑"太黏"。
4. ❌ `return available.copy(x = 0f)` 这种"全吃"（M3 L2361）——clamp 掉的部分会蒸发，小位移发黏；照 yokai 返回实测量。
5. ❌ 在拖拽期拿速度做门槛（没有任何成熟实现这么做；且 ui 1.7.5 的 `NestedScrollSource` 只有 `UserInput`/`SideEffect`，`Fling` 只是 `SideEffect` 的 deprecated 别名，**做不到"只有甩动才收"的事后区分**；真要做只能在 `onPreFling`/`onPostFling` 用 `Velocity.y` 判断）。
6. ❌ 拿 `userScrollEnabled = false` 来"保护"下拉刷新——会把页眉一起冻住（§6.6）。
7. ❌ 照抄 JetNews 的 `pinnedScrollBehavior` + `enterAlwaysScrollBehavior` 混用（§6.4）。
8. ❌ 用 M3 1.4 的 `enterAlwaysScrollBehavior(scrollableState = …)` / `isScrollingContentAtStart` 做门控——本 BOM 上不存在（`isScrollingContentAtStart` 在 1.4 里是 `internal`，而且只影响 `overlappedFraction` 的视觉，不改变收纳判据）。

---

## 10. 未核实 / 待确认项（诚实标注）

1. **`android/compose-samples` 的 JetNews 顶栏是否真的不折叠** —— 结论是**读代码推出的**（pinned 的 connection 被挂上、enterAlways 只在 AppBar 侧），未跑样例；如需定论，clone 后用 Layout Inspector 看 `heightOffset` 是否始终 0。
2. **Tivi 是否有别处自己写 `NestedScrollConnection`** —— `search/code` 在 `chrisbanes/tivi` 上对 `enterAlwaysScrollBehavior` / `scrollBehavior` 均 0 命中，但 GitHub code search 对本仓库不完全可靠；已确认的是 `AppBar.kt` 只有透传一层。
3. **`android/nowinandroid` 是否有历史分支做过折叠顶栏** —— 只查了当前 main 与 tag `0.0.5` 的 `TopAppBar.kt`（都是薄封装），以及该文件的 commit 链（`fe4ebce324` / `68c15a891c` / `caa482bc71` / `a33dafccad`），未穷举全部 tag。
4. **"只有惯性才收纳"的现成 Compose 实现** —— 没找到。M3 / yokai / JetNews 全都是"拖拽期位移 1:1"；这条策略若要做，只能在 `onPostFling` 用速度补一段 decay（§9-5），属于自研，不建议。

---

*本文件仅记录调研结论与建议，未改动任何 App 代码；按仓库纪律，编译与装机验证留到需求全部落地之后。*
