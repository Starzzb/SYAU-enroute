# 「沈农在途」页面转场与动效：业界成熟做法调研

- 调研日期：2026-12-25（Asia/Hong_Kong）
- 任务性质：只读调研；**未运行构建、未启动浏览器、未修改任何源码或既有文档**，只新增本文件。
- 一手来源范围：Android Developers / AndroidX release notes 与 API 文档、Material 3 官方规范、AndroidX 官方源码产物、`android/nowinandroid`、`android/compose-samples`。
- 结论标记：
  - **【官方事实】**：来自上述一手资料、API 参考或官方源码。
  - **【适配判断】**：把官方事实对到本 App 的现状、栈版本与设备约束后的工程判断，不是官方结论。

---

## 0. 结论先行

1. **【适配判断】最值得先做的不是引入 Navigation Compose，而是用 `AnimatedContent` 给现有手写路由补转场。** 当前 `EnRouteRoot` 的三栏切换和 `UserScreen` 的二级页栈都是 `when` 直接换整棵子树，已有 `SaveableStateHolder` 负责状态；把 `SaveableStateProvider` 移到 `AnimatedContent` 的 target lambda 内，即可在不动路由模型的前提下获得稳定、可回退的页面转场。
2. **【官方事实 + 适配判断】Material 3 不建议把「底部导航顶栏」当成横向滑动页面。** M3 的 *Top level* 模式是「旧页快速淡出、新页淡入」，并明确说不要用 Lateral；Lateral 只给同级内容（Tab、轮播、画廊）用。因此本 App 的「课表 / 资讯 / 我的」应做短淡入淡出（可加极小纵向位移），不要做整屏横向推拉；底部选中指示条本身可以横滑。
3. **【官方事实】不引入 Navigation Compose 也能做 `AnimatedContent` 路由转场，但它不附带返回栈。** `AnimatedContent` 只负责「目标状态变化时切换内容」，转场期间旧、新两套内容同时存在；返回栈、深链、目的地 ViewModel 作用域、predictive back 的 `pop*Transition` 是 Navigation Compose 的职责。是否迁移是架构决策，不应只为动效迁移。
4. **【官方事实】Compose 1.7.5 已可做共享元素，但该 API 仍是实验性的。** 当前 BOM `2024.10.01` 对应 Compose `1.7.5` / Material3 `1.3.1`；`SharedTransitionLayout`、`Modifier.sharedElement/sharedBounds` 在 1.7.0 引入时是 `@ExperimentalSharedTransitionApi`，官方在 Compose Animation `1.10.0` 才宣布稳定。当前栈使用共享元素需要 `@OptIn`，且不支持和 `AndroidView`（WebView）、Dialog、ModalBottomSheet 的互操作。
5. **【官方事实】本 App 的依赖已满足基础 predictive back 接入条件，但还不是「有预测动效」。** `activity-compose:1.9.3` ≥ 官方要求的 1.8.0，`targetSdk 35`，且 `MainActivity` 已调用 `enableEdgeToEdge()`；官方说明 targetSdk 15+（API 35+）无须再为 predictive back 加 manifest flag。要做应用内跟随手势的预览，需要把相关 `BackHandler` 换成 `PredictiveBackHandler`，或在未来采用 Navigation Compose 2.8+。Android 10 真机没有预测返回手势与进度预览，只会走普通返回。
6. **【官方事实】Compose 自己已经会跟随系统「动画时长倍率」，不需要自己乘时长。** Compose UI 1.7.5 的 `WindowRecomposer` 会观察 `Settings.Global.ANIMATOR_DURATION_SCALE`，把 `MotionDurationScale` 放进 composition 的协程上下文；`scaleFactor == 0` 时动画在下一帧结束。该版本**没有**公开的 `LocalMotionDurationScale` CompositionLocal，公开的是 `androidx.compose.ui.MotionDurationScale`（`CoroutineContext.Element`）。现有 `rememberReducedMotion()` 仍可用于「减少动效时改用淡入淡出、关掉视差/持续旋转」这类语义分支，但不应再手工缩放 `tween` 时长。
7. **【官方事实 + 适配判断】共享元素应最后做，且只在「列表卡片/标题 → 详情」这一类 hero 场景做。** 官方 `Jetsnack` 示例用 `SharedTransitionLayout` + `sharedBounds` + 唯一 key 做容器变换；但本 App 的详情涉及 Canvas 重绘、WebView、PDF 渲染、弹层与多组 `BackHandler`，整屏共享元素风险高、收益低。先做页面级转场，再挑一两个内容稳定的入口试 `sharedBounds`（例如资讯列表的卡片边界/标题），不要碰 `LibrarySeatsScreen` 的 WebView 或 Dialog/BottomSheet。

---

## 1. 版本与代码基线核对（只读）

- `app/build.gradle.kts:139` 使用 `androidx.compose:compose-bom:2024.10.01`；`app/build.gradle.kts:143` 为 `activity-compose:1.9.3`；`:153` 只声明了 `material3`，**没有 `navigation-compose`**；`:39/44/45` 为 `compileSdk 35 / minSdk 26 / targetSdk 35`。
- 官方 BOM POM 映射（直接拉取 [compose-bom-2024.10.01.pom](https://dl.google.com/dl/android/maven2/androidx/compose/compose-bom/2024.10.01/compose-bom-2024.10.01.pom) 核对）：
  - `androidx.compose.animation:animation` = **1.7.5**
  - `androidx.compose.ui:ui` = **1.7.5**
  - `androidx.compose.runtime:runtime-saveable` = **1.7.5**
  - `androidx.compose.material3:material3` = **1.3.1**
  - BOM 与库版本官方映射页：[BOM to library version mapping](https://developer.android.com/develop/ui/compose/bom/bom-mapping)
- 【官方事实】Shared Element Transition API 在 Compose 1.7.0 引入时为实验性：[Compose Animation 1.7.0 release notes](https://developer.android.com/jetpack/androidx/releases/compose-animation#1.7.0)（原文：*New shared element transition APIs await your usage and feedback. These new experimental APIs…*）；1.10.0 才把共享转场 API 标为 stable：[Compose Animation 1.10.0 release notes](https://developer.android.com/jetpack/androidx/releases/compose-animation#1.10.0)。因此，**以本 App 当前 1.7.5 直接写共享元素需要 `@OptIn(ExperimentalSharedTransitionApi::class)`，并接受后续版本可能有 API 调整**。
- 【官方事实】`material3:1.3.1` 内 `androidx.compose.material3.tokens.MotionTokens` 是 `internal object`（核对官方源码产物 [material3-android-1.3.1-sources.jar](https://dl.google.com/dl/android/maven2/androidx/compose/material3/material3-android/1.3.1/material3-android-1.3.1-sources.jar)），业务代码不能直接引用这些 token 常量。应用已有自己的 `object Motion { fast=120; base=180; slow=240 }`（`HardTokens.kt:165-170`，注释「全部 ≤240ms，无回弹」）。
- 【官方事实】Material 3 的 `MotionScheme` / 弹簧动效体系是 Material 3 Expressive 之后的 API，官方 [Compose Material3 1.4.0 release notes](https://developer.android.com/jetpack/androidx/releases/compose-material3#1.4.0) 才写明「Material 3 组件现在使用新的 MotionScheme 定义运动」。**当前 material3 1.3.1 没有 `MaterialTheme.motionScheme`**，不要按新版文档写代码。
- 【适配判断】本 App 的视觉规则是「硬朗、≤240ms、无回弹」，与 M3 Expressive 的 overshoot/spring 表达相反；调研中所有「M3 时长」只作为基准，不建议把 500ms/回弹直接搬进来。

---

## 2. 方案地图：`AnimatedContent` / `Crossfade` / `Transition` / `animateContentSize` 与 Navigation Compose

### 2.1 官方事实对照

| API | 官方定位 | 是否管理返回栈/深链/状态 | 转场期间内容 | 适用场景 |
|---|---|---|---|---|
| `AnimatedContent` | 目标状态变化时对内容切换做动画；可定制 `transitionSpec`/`contentKey` | 否；只做内容容器 | 旧、新内容同时在组合中，结束后旧内容才释放 | 手写路由的整页切换、状态驱动的页面/面板切换 |
| `Crossfade` | 在两套布局之间做交叉淡入淡出；仅标准淡入淡出 | 否 | 两套内容短暂重叠 | 只需简单淡入淡出的内容切换；低端机更轻的顶层 Tab 切换备选 |
| `Transition` / `updateTransition` | 按目标状态同时驱动多个属性动画；是底层状态机 | 否 | 由你决定如何放置内容 | 指示条位移、按钮颜色/缩放、页面内多属性联动 |
| `animateContentSize` | 对单个可组合项自身尺寸变化做动画 | 否 | 同一个内容原地改尺寸 | 折叠卡片、展开/收起文字；不是换页工具 |
| `AnimatedVisibility` | 显隐动画，动画结束后会从组合移除 | 否 | 退出期间内容仍在组合 | 弹层、底部面板、提示条、可消失的覆盖层 |
| Navigation Compose `NavHost` | 有目的地、返回栈、深链、ViewModel 作用域；2.8+ 支持 predictive back 的 `pop*Transition` | 是（由库负责） | 库内部管理 | 需要长期维护的完整导航体系；不是单纯动效库 |

官方来源：[Animation modifiers and composables](https://developer.android.com/develop/ui/compose/animation/composables-modifiers)、[Compose Animation quick guide](https://developer.android.com/develop/ui/compose/animation/quick-guide)、[AnimatedContent API reference](https://developer.android.com/reference/kotlin/androidx/compose/animation/AnimatedContent.composable)、[Navigation overview](https://developer.android.com/develop/ui/compose/navigation)、[NavHost API reference](https://developer.android.com/reference/kotlin/androidx/navigation/compose/NavHost.composable)、[Set up predictive back](https://developer.android.com/develop/ui/compose/system/predictive-back-setup)。

**关键事实：**

- **【官方事实】**`AnimatedContent` 的 `content` lambda 必须实际使用传入的 `targetState` 来决定返回哪棵内容树；否则旧、新内容查找会错。频繁变化的 target 若不想触发动画，应通过 `contentKey` 映射到稳定 key。[AnimatedContent API reference](https://developer.android.com/reference/kotlin/androidx/compose/animation/AnimatedContent.composable)
- **【官方事实】**在 1.7.5 中，`AnimatedContent` 默认 `ContentTransform` 是「延迟淡入 + `scaleIn(initialScale = 0.92f)`」与「淡出」组合，并带 `SizeTransform`；`Crossfade` 才是只做标准淡入淡出。[AnimatedContent API reference](https://developer.android.com/reference/kotlin/androidx/compose/animation/AnimatedContent.composable) / [Animation quick guide](https://developer.android.com/develop/ui/compose/animation/quick-guide)。若不想要默认缩放，必须显式写 `transitionSpec`。
- **【官方事实】**`Crossfade` 的官方定位就是「如果只需要标准淡入淡出，用 Crossfade」。[Animation quick guide](https://developer.android.com/develop/ui/compose/animation/quick-guide)
- **【官方事实】**`Navigation Compose` 的 `NavHost` 具备动画能力：`enterTransition`、`exitTransition`、`popEnterTransition`、`popExitTransition`，以及 current API 中的 `predictivePopEnterTransition` / `predictivePopExitTransition`。[NavHost API reference](https://developer.android.com/reference/kotlin/androidx/navigation/compose/NavHost.composable)；`navigation-compose 2.8.0+` 在用户滑动返回时自动做淡入淡出并接入 predictive back。[Set up predictive back](https://developer.android.com/develop/ui/compose/system/predictive-back-setup)。
- **【官方事实】**`animateContentSize` 的 modifier 顺序有要求：应放在 `size` / `defaultMinSize` 等尺寸修饰符**之前**，否则收不到最终的尺寸变化。[Animation modifiers and composables](https://developer.android.com/develop/ui/compose/animation/composables-modifiers)、[Animation quick guide](https://developer.android.com/develop/ui/compose/animation/quick-guide)。

### 2.2 用 `AnimatedContent` 给手写路由补转场（骨架）

本 App 现状（只读核对）：

- `EnRouteRoot.kt:212-226`：`routeStates.SaveableStateProvider("tab:$tab") { when(tab) { 0 -> TimetableScreen(...); 1 -> FeedScreen(...); else -> UserScreen(...) } }`，三个 Tab 直接换内容，无动画。
- `UserScreen.kt:130-140`：`rememberSaveable` 保存 `SnapshotStateList<UserPage>` 栈；`BackHandler(enabled = stack.size > 1)` 弹栈；`pageStates.SaveableStateProvider("user:${current.name}")` 包裹 `when(current)`（`:169-358`），无动画。
- `FeedScreen.kt:286-307`：列表/详情用 `if (d != null) ... else ...` 两个 `SaveableStateProvider` 分支，也无动画。

【适配判断】最小侵入的改法是把 `AnimatedContent` 套在现有 `when` 外面，而不是一次性重写路由：

```kotlin
// 示意：UserScreen 的二级页栈。真实代码中 forward 由「押栈/弹栈」方向决定，
// 不要用 UserPage.ordinal 猜方向。
val pageStates = rememberSaveableStateHolder()

AnimatedContent(
    targetState = current,
    transitionSpec = {
        val dir = if (forward) AnimatedContentTransitionScope.SlideDirection.Start
                  else AnimatedContentTransitionScope.SlideDirection.End
        (
            fadeIn(tween(150, delayMillis = 90)) +
                slideIntoContainer(dir, tween(180, easing = FastOutSlowInEasing))
        ).togetherWith(fadeOut(tween(90)))
            .using(SizeTransform(clip = false))
    },
    contentKey = { it.name },     // 稳定 key；变化才触发转场
    label = "userStack",
) { target ->
    // 关键：状态保存器必须在 target lambda 内，且 key 必须区分旧/新目标
    pageStates.SaveableStateProvider("user:${target.name}") {
        UserPageContent(target, ui, vm)  // 即原来的 when(target) ...
    }
}
```

对应官方依据：`SaveableStateHolder` 的 API 文档明确给了「嵌套在 `Crossfade` 之类屏幕切换动画中，多屏同时显示」的示例；`SaveableStateProvider(key)` 负责在子树销毁前保存 `rememberSaveable` 状态，同 key 再次组合时恢复。[SaveableStateHolder API reference](https://developer.android.com/reference/kotlin/androidx/compose/runtime/saveable/SaveableStateHolder)

### 2.3 状态保留的硬坑（本 App 必须注意）

1. **【官方事实 + 源码核对】`SaveableStateProvider` 的同一个 `key` 不能同时存在两份。** 1.7.5 的实现里有 `require(key !in registryHolders) { "Key $key was used multiple times " }`（核对 [runtime-saveable 1.7.5 源码](https://dl.google.com/dl/android/maven2/androidx/compose/runtime/runtime-saveable-android/1.7.5/runtime-saveable-android-1.7.5-sources.jar)）。`AnimatedContent` 转场期间旧、新内容同时组合，所以：
   - **正确**：`SaveableStateProvider("tab:$targetTab")` 在 `AnimatedContent` 的 target lambda **里面**（旧目标 key=旧值，新目标 key=新值，天然不同）。
   - **错误**：把 `SaveableStateProvider(key = "tab:$tab")` 放在 `AnimatedContent` **外面**，或在 target lambda 内仍用外部最新 `tab` 作为 key；转场期间可能变成同一 key 两份，或把旧屏状态误挂到新屏。
2. **【官方事实】转场期间旧、新页面都会在组合树里。** 旧页的 `LaunchedEffect`、`BackHandler`、收集流逻辑不会立刻停止，直到退出动画结束才 dispose。[AnimatedContent API reference](https://developer.android.com/reference/kotlin/androidx/compose/animation/AnimatedContent.composable)
   - **【适配判断】**本 App 有大量条件启用的 `BackHandler`（如 `FeedScreen`、`DetailScaffold`、`AnchoredCard`、`UserScreen`、`Syllabus` 等）。做整页 `AnimatedContent` 后，在转场进行的 180–240ms 内，新旧页的回调可能同时注册。合并前需要检查：返回键是否命中旧页回调、`AnimatedContent` 的旧页是否在 `onBack` 后又被短暂拉回、以及 `onBackPressedDispatcher` 的回调顺序。建议先给一条栈（`UserScreen`）接入并专项测返回键，再推广到根层。
3. **【适配判断】`AnimatedContent` 会在每次目标变化时重新创建目标子树（需靠 `SaveableStateHolder` 恢复状态），不要让 `LaunchedEffect` 依赖的初始化在转场中被重复/错误触发。** 对于 `FeedScreen` 的 `vm.refreshIfEmpty()` 这类已有 VM 幂等保护的逻辑风险低；但全屏轮询、定时器类 `LaunchedEffect` 要检查。

### 2.4 什么情况下值得引入 Navigation Compose？

- **【官方事实】**Navigation Compose 负责目的地、返回栈、深链、ViewModel 作用域、返回键/Predictive Back 的 `pop*Transition`，并提供 `NavHost` 级别的默认/单目的地动画。[Navigation overview](https://developer.android.com/develop/ui/compose/navigation)、[NavHost API reference](https://developer.android.com/reference/kotlin/androidx/navigation/compose/NavHost.composable)、[Set up predictive back](https://developer.android.com/develop/ui/compose/system/predictive-back-setup)。
- **【官方事实】**当前 `android/nowinandroid` main（核对提交 `2982e63`，2026-10-20）在 `NiaApp.kt` 使用 Navigation 3 的 `NavDisplay` + `rememberListDetailSceneStrategy` 承载导航，由导航库负责场景切换/返回栈，并未在 `NiaApp.kt` 手写 `AnimatedContent` 或共享元素转场。（源码：[NiaApp.kt](https://github.com/android/nowinandroid/blob/2982e63/app/src/main/kotlin/com/google/samples/apps/nowinandroid/ui/NiaApp.kt)）
- **【适配判断】**本 App 是单 Activity、三顶层 Tab + 二级页栈 + 若干全屏详情/浮层，状态分散在 `AppState`、`TimetableViewModel`、`FeedViewModel`，且大量返回逻辑和页面状态与手写栈/条件分支绑定。只为「页面切换有动效」迁移 Navigation Compose/Navigation 3 的改动面远大于收益；**先 `AnimatedContent`，只有当团队确实需要深链、进程死亡后的多返回栈恢复、目的地级 ViewModel 生命周期或标准化 predictive back 时，才单独立项评估迁移**。

---

## 3. Material 3 / Material Motion 的转场范式与 Compose 映射

### 3.1 M3 官方六类 transition patterns

【官方事实】Material 3 将常见转场归为六类：[Transitions — transition patterns](https://m3.material.io/styles/motion/transitions/transition-patterns)（本次抓取官方页面内容数据，2026-12-25）

| M3 pattern | 官方用途/典型组件 | Compose 实现映射（官方 API） | 对本 App 的判断 |
|---|---|---|---|
| **Container transform** | 把元素无缝变成更多细节，如 Card → 详情页；常用于卡片、列表、图片、搜索框、Sheet、FAB、Chip | `SharedTransitionLayout` + `Modifier.sharedBounds()`（不同内容共享区域）/ `sharedElement()`（相同内容）+ `sharedElement` 的唯一 key；通常与 `AnimatedContent` / `NavHost` 联用 | 只适合 hero 场景；Feed 卡片 → 详情可作为候选，但要先解决实验 API + WebView/重绘限制 |
| **Forward and backward** | 层级前后导航（Inbox → Message thread）；常用列表、卡片、按钮、链接 | `AnimatedContent` 或 `NavHost` 的 `slideIntoContainer/slideOutOfContainer` + `fadeIn/fadeOut`；方向由押栈/弹栈决定 | **二级页栈（UserScreen、课程大纲、考试详情）的首选**；滑动距离应短，避免整屏推拉 |
| **Lateral** | 同级内容之间（Tab、轮播、图库）；滑动无淡入/视差，整组一起动，暗示可横滑 | `HorizontalPager` 或横向 `AnimatedContent`/`slide*` | 只用于同级内容（如 Feed 分类 Pager、课表周 Pager、子页内同级 Tab）；**不要用于底部导航的三个顶层目的地** |
| **Top level** | 底部导航栏/导航轨/抽屉的顶层目的地切换；旧屏快速淡出、新屏淡入，不建立强关联 | `AnimatedContent`/`Crossfade` 的短 fade-through（淡出→淡入） | **课表/资讯/我的切换按此做**；不要做整屏横向推拉 |
| **Enter and exit** | 组件在屏内出现/消失（对话框、菜单、Snackbar、Tooltip、FAB）或跨屏边缘进出（Drawer、Bottom Sheet、App bar） | `AnimatedVisibility`（含 `enter`/`exit`、`animateEnterExit`）或现有 `AnimatedContent` 局部；跨边界用 slide/expand，避免无意义缩放 | 现有的弹层/提示/大纲浮层继续用显隐动画，不与整页转场混在一起 |
| **Skeleton loaders** | 临时加载态 → 完整 UI；顶部到右下脉冲；加载完快速淡入真实内容 | 骨架屏 + `Crossfade`/`AnimatedContent`，在数据稳定后切换 | 本 App 已有自己的加载态/骨架；只在数据确实未到时使用，不要用假动画掩盖真实状态 |

补充官方规则（同页）：

- **【官方事实】**Material 3 的 transitions 仍使用旧 easing & duration 体系，官方注明将在后续更新到 motion physics；这意味着「M3 transition 表单值」目前仍是官方可用的设计起点，而不是已被 spring 完全取代。
- **【官方事实】**减少动效时，transitions 应改用更柔和的 fade，而不是大幅滑动/缩放；视差、形状变形等装饰效果应关闭。[Transitions — applying transitions](https://m3.material.io/styles/motion/transitions/transition-patterns)
- **【适配判断】**本 App 的 `Motion` 是 120/180/240ms 且无回弹；这比 M3 推荐值短，但符合现有视觉体系。应保持 App token 作为上限，用 M3 仅决定「该用哪种 pattern」，而不是照抄时长/回弹。

### 3.2 Shared Axis / Shared Element / Container Transform 的术语对齐

- **【官方事实】**较新的 M3 文档使用 `Forward and backward`、`Lateral`、`Top level`、`Container transform` 等场景名；Shared Axis（X/Y）、Fade through、Container transform、Shared element 是 Material Motion 体系中的常见实现/旧称。当前 Compose API 仍由 `slideIn*/slideOut*/fadeIn/fadeOut` 与 `SharedTransitionScope` 这些原语拼装。[Transitions](https://m3.material.io/styles/motion/transitions/transition-patterns)、[Animation modifiers and composables](https://developer.android.com/develop/ui/compose/animation/composables-modifiers)
- **【官方事实】**`Modifier.sharedElement()` 期望两个可组合项内容相同；`Modifier.sharedBounds()` 用于「视觉内容不同但应共享同一区域」的容器变换，文本/字体/颜色变化优先用 `sharedBounds()`。[Shared element transitions in Compose](https://developer.android.com/develop/ui/compose/animation/shared-elements)
- **【官方事实】**两者都要求所有参与元素位于同一个 `SharedTransitionLayout` / `SharedTransitionScope` 下，且通常还需在 `AnimatedVisibilityScope`（来自 `AnimatedContent`、`AnimatedVisibility` 或 `NavHost`）中；可用 `CompositionLocal` 或显式参数把两个 scope 传下去。[Shared element transitions in Compose](https://developer.android.com/develop/ui/compose/animation/shared-elements)
- **【官方事实】**Modifier 顺序很重要：共享元素之前的 modifier 决定共享边界约束，之后的 modifier 用动画后的尺寸布局子项；两边不一致会出现跳动。文本用 `sharedBounds`，且建议用 `wrapContentWidth` 而不是 `textAlign` 来让布局看到实际文字边界。[Shared element transitions in Compose — Modifier ordering](https://developer.android.com/develop/ui/compose/animation/shared-elements)

### 3.3 官方样例 `Jetsnack` 的共享元素/容器变换做法

【官方事实】`android/compose-samples` 的 `Jetsnack`（核对 main 提交 `924e1b5`，2026-12-04）是共享元素与容器变换的一手参考：

- `JetsnackApp.kt` 在根部包 `SharedTransitionLayout { CompositionLocalProvider(LocalSharedTransitionScope provides this) { NavHost(...) } }`，并通过 `LocalNavAnimatedVisibilityScope` 把 `NavHost` 的 `AnimatedContentScope` 传下去。[JetsnackApp.kt](https://github.com/android/compose-samples/blob/924e1b5/Jetsnack/app/src/main/java/com/example/jetsnack/ui/JetsnackApp.kt)
- `SnackDetail.kt` 使用 `sharedBounds(...)` 做容器/图片/标题的边界过渡，使用 `SnackSharedElementKey(snackId, origin, type)` 这种**数据类 key** 避免字符串冲突；并配 `OverlayClip`、`BoundsTransform`、自定义 `enter/exit`（fade + expressive spring）。[SnackDetail.kt](https://github.com/android/compose-samples/blob/924e1b5/Jetsnack/app/src/main/java/com/example/jetsnack/ui/snackdetail/SnackDetail.kt)
- `SnackSharedElementKey.kt` 把 key 类型化为 `data class` + enum（Bounds/Image/Title/Tagline/Background）。[SnackSharedElementKey.kt](https://github.com/android/compose-samples/blob/924e1b5/Jetsnack/app/src/main/java/com/example/jetsnack/ui/SnackSharedElementKey.kt)
- `NavHost` 的目的地 `composable` 用 `enterTransition/exitTransition/popEnterTransition/popExitTransition`（fade + non-spatial spring）。[Home.kt](https://github.com/android/compose-samples/blob/924e1b5/Jetsnack/app/src/main/java/com/example/jetsnack/ui/home/Home.kt)

**注意**：`Jetsnack` 是官方 showcase，用了 expressive spring（有回弹/空间物理）；这不能直接照搬到「无回弹」的本 App。可借鉴的是 **scope 组织、唯一 key、sharedBounds 用于边界容器变换、Modifier 顺序**，不是它的曲线和时长。

### 3.4 Now in Android 的一手观察

- **【官方事实】**Now in Android 当前 main（`2982e63`）的 `NiaApp.kt` 用 `NavDisplay` + `rememberListDetailSceneStrategy()` 管理顶层/详情导航，没有显见的手写 `SharedTransitionLayout` 或 `sharedElement`；它在 `MainActivity.kt` 中接入 `JankStats` 追踪卡顿，并使用 `enableEdgeToEdge()`。[NiaApp.kt](https://github.com/android/nowinandroid/blob/2982e63/app/src/main/kotlin/com/google/samples/apps/nowinandroid/ui/NiaApp.kt)、[MainActivity.kt](https://github.com/android/nowinandroid/blob/2982e63/app/src/main/kotlin/com/google/samples/apps/nowinandroid/MainActivity.kt)、[JankStatsModule.kt](https://github.com/android/nowinandroid/blob/2982e63/app/src/main/kotlin/com/google/samples/apps/nowinandroid/di/JankStatsModule.kt)
- **【官方事实】**Now in Android 的导航栏/导航轨抽象在 `core/designsystem/.../Navigation.kt` 使用 Material3 Adaptive 的 `NavigationSuiteScaffold`、`NavigationBar`/`NavigationRail`，而不是自绘 Tab。[Navigation.kt](https://github.com/android/nowinandroid/blob/2982e63/core/designsystem/src/main/kotlin/com/google/samples/apps/nowinandroid/core/designsystem/component/Navigation.kt)
- **【适配判断】**可以借鉴 NiA 的「导航交给成熟组件/库 + 用 JankStats 量化卡顿 + edge-to-edge」做法；但本 App 已有强烈定制的 `InkNavBar` 视觉与手写路由，直接替换成 `NavigationSuiteScaffold` 会破坏设计与状态模型，不建议为了动效替换导航栏。

### 3.5 M3 Expressive / Motion Physics（为什么本 App 暂不采用）

- **【官方事实】**M3 的 motion physics system 用 spring（stiffness/damping/initial velocity）取代旧 easing+duration，官方称 2025 年 5 月起随 M3 Expressive 推出，Jetpack Compose 可用；expressive scheme 有 overshoot，standard scheme 更克制、几乎不弹。[Motion physics system](https://m3.material.io/styles/motion/overview)
- **【官方事实】**旧 easing & duration 体系仍用于 transitions，并已不再维护/更新；`MotionTokens` 的 duration 为 50–1000ms，推荐组合如下表。[Easing and duration — tokens & specs](https://m3.material.io/styles/motion/easing-and-duration/tokens-specs)

| M3 推荐组合 | 时长 | 用途 |
|---|---:|---|
| Emphasized | 500ms | 在屏内开始并结束 |
| Emphasized decelerate | 400ms | 从屏外进入 |
| Emphasized accelerate | 200ms | 退出屏幕 |
| Standard | 300ms | 在屏内开始并结束 |
| Standard decelerate | 250ms | 进入屏幕 |
| Standard accelerate | 200ms | 退出屏幕 |

- **【官方事实】**M3 duration token 档位：short 50/100/150/200ms，medium 250/300/350/400ms，long 450/500/550/600ms，extra-long 700/800/900/1000ms。[Easing and duration — tokens & specs](https://m3.material.io/styles/motion/easing-and-duration/tokens-specs)
- **【适配判断】**本 App 的 120/180/240ms 分别可映射为「微反馈/顶层与指示条/二级与全屏过渡」，远短于 M3 推荐值。保留 App 自己的 token，不引入 `MotionScheme` 或回弹，避免违背现有视觉规则并增加低端机耗时。

---

## 4. 列表项 → 详情页：共享元素 / 容器变换

### 4.1 选型与官方限制

【官方事实】共享元素最佳用法是配合 `AnimatedContent`、`AnimatedVisibility` 或 `NavHost`，由它们自动管理进出场。官方当前限制：[Shared element transitions in Compose — Current limitations](https://developer.android.com/develop/ui/compose/animation/shared-elements)

- **不支持 View 与 Compose 互操作**：任何 `AndroidView` 包裹的可组合项（包括 `Dialog`、`ModalBottomSheet`）都不能作为共享元素一端。
- **`Shared Image` 的 `ContentScale` 默认不参与动画**，会跳到目标 `ContentScale`。
- **形状裁剪（clip shape）不自动做形变动画**（如方形 → 圆形）；文本/形状变化场景应改用 `sharedBounds()` + `animateEnterExit()`。
- 共享元素可以搭配 Navigation Compose 2.8+ 做 predictive back；`NavHost` 外层包 `SharedTransitionLayout`，并在 `composable` scope 里传 `SharedTransitionScope` 与 `AnimatedVisibilityScope`。[Shared elements with Navigation](https://developer.android.com/develop/ui/compose/animation/shared-elements/navigation)

### 4.2 对本 App 的具体判断

【适配判断】按「内容是否稳定、两端是否有相同元素、是否有 AndroidView/重负载」筛选：

| 入口 | 是否适合共享元素/容器变换 | 原因 |
|---|---|---|
| `FeedScreen` 列表卡片 → `FeedDetailView`（标题/来源/卡片边界） | **有限适合，优先级 P2** | 列表项与详情有可对应的标题/卡片边界；但这是同一页面内的条件分支（`FeedScreen.kt:286-307`），要先在 `FeedScreen` 内部加 `AnimatedContent` 才能包 `SharedTransitionLayout`；且详情可能有网页/PDF/本地预览等重负载，先做「卡片边界 + 标题」的轻量 `sharedBounds`，不要把正文整个共享 |
| 资讯类目 Pager / 课表周 Pager | **不适合** | 已经是 `HorizontalPager` 手势切换，不需要跨页共享元素；别叠加竞争性的动画 |
| `UserScreen` 的桌面图标 → 二级页 / 教师/课程列表 → 详情 | **可选但收益一般，P2** | 桌面图标是 48dp 圆形小按钮，目标页是整屏列表/表单，缺少稳定 persistent element；强行做容易变成「整页缩放」，不符合 M3 的 Container transform 语义 |
| `LibrarySeatsScreen` 的 WebView / `LocalPreviewScreen`（PDF/图片查看） / `ModalBottomSheet` | **不要做** | `AndroidView`/Dialog/ModalBottomSheet 不受共享元素 API 支持（官方明确声明）；且 WebView、PDF renderer 本身就在低端机上昂贵，共享元素 overlay 会放大卡顿 |
| 全屏课程大纲/考试详情 | **优先用页面级转场** | 详情内容多为长文本/列表/自适应布局，没有稳定的 hero 元素；`AnimatedContent` 的 slide+fade 足够，且不会触发共享元素的 lookahead 重测成本 |

### 4.3 共享元素骨架（仅在确认采用时）

```kotlin
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun FeedWithSharedBounds(selectedKey: String?, onOpen: (String) -> Unit, onBack: () -> Unit) {
    SharedTransitionLayout {
        AnimatedContent(
            targetState = selectedKey,
            label = "feedShared",
        ) { id ->
            val visibleScope = this@AnimatedContent
            if (id == null) {
                FeedList(
                    modifier = Modifier,
                    cardModifier = { itemId ->
                        with(this@SharedTransitionLayout) {
                            Modifier.sharedBounds(
                                rememberSharedContentState("feed-card-$itemId"),
                                animatedVisibilityScope = visibleScope,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
                            )
                        }
                    },
                    onClick = onOpen,
                )
            } else {
                with(this@SharedTransitionLayout) {
                    FeedDetail(
                        modifier = Modifier.sharedBounds(
                            rememberSharedContentState("feed-card-$id"),
                            animatedVisibilityScope = visibleScope,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
                        ),
                        onBack = onBack,
                    )
                }
            }
        }
    }
}
```

说明：上面是结构示意，不是可直接编译的最终实现；真实代码要把 `FeedList` 的每张卡片放到 `SharedTransitionScope` 里并给统一 key 工厂，`sharedBounds` 在列表/详情两侧的 modifier 顺序要一致，key 必须唯一（建议 `data class FeedSharedKey(val itemId: String, val kind: Kind)`，不要用「列表 index」）。官方要求：[Shared element transitions in Compose](https://developer.android.com/develop/ui/compose/animation/shared-elements)

**【官方事实】**共享元素在匹配后只要尺寸/位置变化就会开始过渡；用 `sharedElementWithCallerManagedVisibility` 手工管理可见性时，隐藏元素仍在 UI 树中，需观察 `SharedTransitionScope.isTransitionActive`，结束后把不可见节点移除。[Shared element transitions in Compose](https://developer.android.com/develop/ui/compose/animation/shared-elements)

---

## 5. 底部导航 Tab 切换、指示条与状态保留

### 5.1 官方结论：顶层选 Fade，不选 Lateral

- **【官方事实】**M3 *Top level* 模式：退出屏幕快速淡出，然后进入屏幕淡入；因为顶层目的地内容不一定相关，故意不使用 grouping 或 persistent elements 来建立强关系；**Lateral pattern is not recommended for this type of navigation**，因为它暗示可以横滑切换顶层页面，与轮播/可横滑列表冲突。[Transitions — choosing a transition pattern](https://m3.material.io/styles/motion/transitions/transition-patterns)
- **【官方事实】**M3 *Lateral* 模式：用于同级内容（Tab、轮播、画廊），元素成组同步横向滑动，没有 fade/parallax，暗示可手势横滑；不要用于层级导航。[Transitions — Lateral](https://m3.material.io/styles/motion/transitions/transition-patterns)
- **【官方事实】**Compose 顶层的 `AnimatedContent` 若只想要标准 fade，可用 `Crossfade`；要纯 fade-through 可自定义 `transitionSpec`。默认 `AnimatedContent` 会带 `scaleIn`，不是纯 fade。[Animation quick guide](https://developer.android.com/develop/ui/compose/animation/quick-guide)、[AnimatedContent API reference](https://developer.android.com/reference/kotlin/androidx/compose/animation/AnimatedContent.composable)

### 5.2 对本 App 的落地建议

【适配判断】

1. **根三栏内容**（`EnRouteRoot.kt:212-226`）：使用 `AnimatedContent` 或 `Crossfade`，时长总预算约 **180ms**：
   - 旧内容 `fadeOut(tween(90))`
   - 新内容 `fadeIn(tween(150, delayMillis = 90))`，可加 `slideInVertically { it / 40 }`（约 8–12dp）显得更「落纸」，但**不要**横向整屏推。
   - 不附加 scale/回弹；`SizeTransform(clip = false)`，或者如果两栏都占满屏，直接不设置 `SizeTransform` 也可。
   - 若 TYH601M 上 180ms 期间双屏渲染导致掉帧，优先降到 120ms 的短 fade，或使用 `Crossfade` 并省略任何位移。
2. **指示条/选中态**（`InkNavBar.kt:90-96` 当前是直接切换 `.background(if (selected) t.key else Color.Transparent)` 与 tint 文字）：可加：
   - 最低成本：`animateColorAsState(if (selected) t.key else Color.Transparent, tween(Motion.base, easing = FastOutSlowInEasing))`，图标/文字 tint 同步 `animateColorAsState`；总时长 180ms。
   - 若要做「一根指示条平移」：用 `BoxWithConstraints` 计算三等分槽位 + `animateDpAsState` 的 `offsetX`；仅移动指示条，不让页面内容跟着横滑。注意 `BoxWithConstraints` 的测量与 RTL（当前中文 LTR，但用 `LayoutDirection` 计算更稳）。
   - 注意 `EnRouteRoot.kt:76-77` 的注释仍描述「橙色实心条平移 180ms」，但当前 `InkNavBar.kt` 实际是选中项整块 `t.key` 底色、无平移动画；实现时以现行视觉/设计文件为准，不要被陈旧注释带偏。
3. **状态保留**：现有 `routeStates = rememberSaveableStateHolder()` 与 `SaveableStateProvider("tab:$tab")` 已在 `EnRouteRoot.kt:115, 212`。接入 `AnimatedContent` 时**只调整 provider 的位置到 target lambda 内**，key 逻辑保持 `"tab:$targetTab"`；不要另建第二个 holder，也不要在 `AnimatedContent` 外层保留同名 provider。
4. **不要对 `HorizontalPager` 再包一层横向转场**：`FeedScreen` 的分类 Pager 和 `TimetableScreen` 的周 Pager 自身已有横向手势/动画；再加横向页面转场会和手势方向冲突。只有「Tab 内容整体替换」用 fade。
5. **返回方向**：Tab 切换没有「押栈/弹栈」概念，不需要 direction；`UserScreen`/全屏详情才有 forward/backward，方向应由 push/pop 事件显式记录。

### 5.3 参考代码：根 Tab 淡入淡出 + 状态保留

```kotlin
// EnRouteRoot 内部示意；RootRoute 需扩展覆盖「全屏详情」时再统一建模
AnimatedContent(
    targetState = tab,
    transitionSpec = {
        fadeIn(tween(150, delayMillis = 90)) togetherWith fadeOut(tween(90))
    },
    contentKey = { it },
    label = "rootTab",
) { targetTab ->
    routeStates.SaveableStateProvider("tab:$targetTab") {
        when (targetTab) {
            0 -> TimetableScreen(ui = ui, vm = vm)
            1 -> FeedScreen(ui = feedUi, vm = feedVm)
            else -> UserScreen(ui = ui, vm = vm, /* ... */)
        }
    }
}
```

（这里省略了 `UserScreen` 的一堆回调参数；重点是 provider 的位置和 `contentKey`。）

---

## 6. Predictive Back（Android 13+）与低版本回退

### 6.1 实际存在的 API 与版本要求

- **【官方事实】**预测返回手势从 Android 13（API 33）引入：[Android 13 predictive back feature](https://developer.android.com/about/versions/13/features/predictive-back-gesture)。Android 15 起，已迁移到支持的返回 API 的应用默认获得「返回主屏/跨 Activity/跨任务」系统动画；Android 13/14 上用户可在开发者选项开启「Predictive back animations」测试。[Set up predictive back](https://developer.android.com/develop/ui/compose/system/predictive-back-setup)、[Add support for predictive back](https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture)
- **【官方事实】**Compose 应用内自定义返回手势的 API 是：`PredictiveBackHandler(enabled = ..., onBack = suspend (Flow<BackEventCompat>) -> Unit)`；`activity-compose` 1.8.0+ 可用，本 App 已是 1.9.3。[Add support for predictive back](https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture)、[PredictiveBackHandler API reference](https://developer.android.com/reference/kotlin/androidx/activity/compose/PredictiveBackHandler.composable)
- **【官方事实】**如果只需要拦截返回、不需要跟随进度，用 `BackHandler`；`PredictiveBackHandler` 收到的是 `Flow<BackEventCompat>`，其中 `backEvent.progress` 为 0..1 的手势进度，手势取消时协程收到 `CancellationException`。[Add support for predictive back](https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture)、[Add custom in-app transitions and animations](https://developer.android.com/guide/navigation/custom-back/support-animations)
- **【官方事实】****没有名为 `predictiveBack` 的 `AnimatedContent` 参数。** `AnimatedContent` 1.7.5 的公开签名只有 `targetState/modifier/transitionSpec/contentAlignment/label/contentKey/content`；Compose 1.7 新增的是 `SeekableTransitionState` 等底层能力，Navigation Compose 2.8+ 用其做 predictive pop。[AnimatedContent API reference](https://developer.android.com/reference/kotlin/androidx/compose/animation/AnimatedContent.composable)、[Compose Animation 1.7.0 release notes](https://developer.android.com/jetpack/androidx/releases/compose-animation#1.7.0)
- **【官方事实】**若采用 Navigation Compose：`navigation-compose 2.8.0+` 在滑动返回时自动做屏幕淡入淡出，支持 `popEnterTransition`/`popExitTransition` 以及 API 参考中的 `predictivePopEnterTransition`/`predictivePopExitTransition`。[Set up predictive back](https://developer.android.com/develop/ui/compose/system/predictive-back-setup)、[NavHost API reference](https://developer.android.com/reference/kotlin/androidx/navigation/compose/NavHost.composable)
- **【官方事实】**`targetSdk 35`（Android 15）不需要再在 manifest 设置 `android:enableOnBackInvokedCallback="true"`；官方在共享元素 + predictive back 指南里写明：target Android 14 或更低才需要加这个 flag，target 15+ 不必。[Shared elements with Navigation — Predictive back](https://developer.android.com/develop/ui/compose/animation/shared-elements/navigation)；本 App `AndroidManifest.xml` 未设置该 flag，`targetSdk = 35`，符合这条规则。
- **【官方事实】**`enableEdgeToEdge()` 能让应用内 predictive back 动画呈现得最好；本 App `MainActivity.kt:71-80` 已调用（透明状态栏/导航栏 + `SystemBarStyle.auto`），不需额外补。[Predictive back codelab](https://developer.android.com/codelabs/predictive-back)、[Set up edge-to-edge](https://developer.android.com/develop/ui/compose/system/setup-e2e)

### 6.2 低版本（TYH601M / Android 10）回退

- **【官方事实】**预测返回是 Android 13+ 的系统手势能力；Android 13/14 还要用户开启开发者选项，Android 15 才默认对迁移应用显示系统动画。[Set up predictive back](https://developer.android.com/develop/ui/compose/system/predictive-back-setup)
- **【适配判断】**TYH601M（Android 10，API 29）上不会有预测返回的手势进度/系统预览；应确保：
  - 所有页面仍用 `BackHandler`（或 `PredictiveBackHandler` 的普通完成路径）正常返回；
  - 不要因为拿不到 `progress` 而卡住导航；`PredictiveBackHandler` 的 `onBack` 在普通返回时仍会走完 flow 的完成逻辑，之后执行 `onBack()`；
  - 预测返回的视觉增强只作为 Android 13+ 的增量，不作为核心功能回归的验收前置。真实机验收仍以 TYH601M 的普通返回为准。

### 6.3 最小 `PredictiveBackHandler` 骨架（页面进度缩放/位移）

```kotlin
@Composable
fun PredictiveDetail(onBack: () -> Unit, content: @Composable () -> Unit) {
    var progress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = true) { events: Flow<BackEventCompat> ->
        try {
            events.collect { e ->
                progress = e.progress          // 0f..1f，可用于 scale/offset/alpha
            }
            // flow 正常收集完成：手势已提交
            onBack()
        } catch (e: CancellationException) {
            // 手势取消：恢复 UI 后必须重新抛出或结束
            progress = 0f
            throw e
        }
    }
    Box(
        Modifier.graphicsLayer {
            // 只做轻微跟随；低端机也不要整屏 3D/大幅位移
            val s = 1f - 0.04f * progress
            scaleX = s
            scaleY = s
        }
    ) { content() }
}
```

说明：官方样例通常把取消后的恢复效果写成 `animate(…, targetValue)`；这里用 `progress = 0f` 是最小示意；`throw e` 是协程取消的正确传播方式。官方 API 说明要求处理 start/progress/completion/cancellation，且如果只需拦截不跟踪进度就用 `BackHandler`。[Add support for predictive back](https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture)、[Add custom in-app transitions and animations](https://developer.android.com/guide/navigation/custom-back/support-animations)

### 6.4 本 App 接入的风险点

【适配判断】

- **【官方事实】**回调栈从内到外评估，只有前面的回调被禁用时外层才运行；在根 Activity 拦返回会禁用「返回主屏」预测动画，官方建议不要为记录/业务逻辑拦截返回。[Add support for predictive back — Callback guidelines](https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture)、[Predictive back codelab](https://developer.android.com/codelabs/predictive-back)
- **【适配判断】**`UserScreen` 的栈返回、`FeedScreen` 的详情关闭、`DetailScaffold`/`AnchoredCard`/`LocalPreview` 的关闭、`Syllabus`/`Exam` 全屏页关闭，各自都有 `BackHandler`。做 predictive back 时只能逐页替换并保证启用条件由可观察 UI 状态驱动；不要在多处同时注册互相竞争的 `PredictiveBackHandler`。优先从一条独立页面栈（例如 `UserScreen` 的 `stack.size > 1`）开始，用 `PredictiveBackHandler(enabled = stack.size > 1)` 替换该处 `BackHandler`，调用 `onBack` 仍复用原弹栈逻辑；验证取消手势后页面不消失、动画恢复。
- **【适配判断】**若与 `AnimatedContent` 组合：手势进度期间需要 `SeekableTransitionState` 或手动 `graphicsLayer`；单纯用 `AnimatedContent` 的 `AnimatedContentScope` 无法直接按 `backEvent.progress` seek，别把 `progress` 当 `targetState` 传给 `AnimatedContent`（那会每次进度都触发一次完整 transition，性能灾难）。

---

## 7. 点击反馈、微交互与 Motion token

### 7.1 官方事实：Ripple / Indication

- **【官方事实】**Material3 1.3.0+ 改用新的 `ripple()` API，`rememberRipple` 已弃用，`RippleTheme`/`LocalRippleTheme` 不再被 Material 组件查询；Material3 主题会把 `LocalIndication` 提供为 `ripple()`，自定义组件可用 `Modifier.indication(interactionSource, ripple())` 或 `clickable(indication = ripple())`。[Migrate to Indication and Ripple APIs](https://developer.android.com/develop/ui/compose/touch-input/user-interactions/migrate-indication-ripple)、[Indicate focus state](https://developer.android.com/develop/ui/compose/touch-input/focus/focused-state)
- **【官方事实】**`ripple()` 不再需要 `remember`（不是 composable），可提到顶层复用；`LocalRippleConfiguration` 只用于单组件/子树配置，不能当全局主题替换。[Migrate to Indication and Ripple APIs](https://developer.android.com/develop/ui/compose/touch-input/user-interactions/migrate-indication-ripple)
- **【官方事实】**`Modifier.graphicsLayer { }` 在绘制阶段运行，动画缩放/平移/透明度时可跳过组合和布局；`Modifier.graphicsLayer` 不改变组件的测量尺寸/位置，只影响绘制。[Graphics modifiers](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers)、[Compose phases and performance](https://developer.android.com/develop/ui/compose/performance/phases)

### 7.2 本 App 现状

【适配判断】本 App **并非没有点击反馈**，而是按压反馈已经用在不同路线：

- `UserScreen.kt:758-777` 的 `DeskIconButton` 已有 `collectIsPressedAsState()` → `animateFloatAsState(0.92f / 1f)` → `graphicsLayer { scaleX/scaleY }`，且 `clickable(indication = null)`——视觉上故意不用水波纹。
- `LedgerKit.kt:78-121` 的 `Modifier.ledgerPress` 已有「无 ripple、整行 +2% 墨」的按压态，并用 `drawBehind` 直接读 `pressed.value`，把按压重绘限制在绘制阶段（源码注释明确写了性能审计原因）。
- `InkNavBar.kt:90-96` 则只有选中/未选中直接换背景色，无动画；这是更明显的落差点。
- 多处 `clickable(indication = null)` 是有意设计（清单/卡片/账页），**不要为了「加动效」全局换成 Material3 ripple**，会破坏现有「无胶囊、无水波纹」的设计语言。

### 7.3 微交互建议（改动小、感知明确）

【适配判断】

1. **底部导航选中态**：用 `animateColorAsState` 分别过渡选中项底色、图标 tint、文字颜色（180ms，`FastOutSlowInEasing`）。不改变结构、不增加 overlay，低端机最稳。
2. **主操作按钮/桌面图标**：已有 `DeskIconButton` 的 0.92 缩放；可为未来新增的 CTA 按钮沿用「`animateFloatAsState` + `graphicsLayer`」模式，缩放幅度 0.97–0.98，退出/按下回弹用 `Motion.fast` 120ms，避免 0.92 用在所有列表行。
3. **页面标题/内容入场错峰**：只对页头做「淡入 + 4–8dp 上移」的单次 180ms 入场；不要在 LazyColumn 每一行上用 `LaunchedEffect` 做 stagger。官方明确警告：`LaunchedEffect` 放在 Lazy 列表项里会因滚动进出组合而重启动画，导致每次滚回来都重播；状态应提升到 lazy layout 外。[Animation quick guide — Start animation on launch](https://developer.android.com/develop/ui/compose/animation/quick-guide)
4. **展开/收起**（如课程卡片配置的折叠区）：`Modifier.animateContentSize(tween(Motion.base, easing = FastOutSlowInEasing))` 或 `AnimatedContent` + `SizeTransform`；注意 `animateContentSize` 放在 `height`/`size` 等 modifier **之前**。已有 `CourseDetail` 的 `animateDpAsState` 可继续沿用。

### 7.4 参考代码：选中态 + 按压微交互

```kotlin
// InkNavBar 内部：选中态渐变色（无位移动画，低端机最稳）
val bg by animateColorAsState(
    targetValue = if (selected) t.key else Color.Transparent,
    animationSpec = tween(durationMillis = Motion.base, easing = FastOutSlowInEasing),
    label = "navItemBg",
)
val tint by animateColorAsState(
    targetValue = if (selected) t.ink else t.inkFaint,
    animationSpec = tween(durationMillis = Motion.base, easing = FastOutSlowInEasing),
    label = "navItemTint",
)

// 主按钮/桌面图标：按压缩放只进 graphicsLayer（draw 阶段）
val interaction = remember { MutableInteractionSource() }
val pressed by interaction.collectIsPressedAsState()
val scale by animateFloatAsState(
    targetValue = if (pressed) 0.98f else 1f,
    animationSpec = tween(durationMillis = Motion.fast, easing = FastOutSlowInEasing),
    label = "pressScale",
)
Box(
    Modifier
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = interaction, indication = ripple()) { /* onClick */ }
)
```

依据：[Focus & indication docs](https://developer.android.com/develop/ui/compose/touch-input/focus/focused-state)、[Graphics modifiers](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers)、[Animation quick guide](https://developer.android.com/develop/ui/compose/animation/quick-guide)。注意：`ripple()` 用于仍需要水波纹的 Material 组件；已有 `indication = null` 的自绘行保持原样，不要混改。

---

## 8. 系统「减弱动态效果」、测试与性能陷阱

### 8.1 实际 API：`MotionDurationScale`，不是 `LocalMotionDurationScale`

- **【官方事实】**`androidx.compose.ui.MotionDurationScale` 是 `CoroutineContext.Element`，`scaleFactor` 非负；`scaleFactor == 0f` 时动画在下一帧回调结束；1f 实时；10f 表示 100ms 动画实际 1000ms。[MotionDurationScale API reference](https://developer.android.com/reference/kotlin/androidx/compose/ui/MotionDurationScale)
- **【官方事实】**Compose UI 1.7.5 的 Android `WindowRecomposer` 会监听 `Settings.Global.ANIMATOR_DURATION_SCALE`（通过 `ContentObserver`）并更新内部的 `MotionDurationScale`；这不是应用层自己乘倍率，而是 Compose 将 scale 放入 composition 协程上下文。核对源码：[ui-android-1.7.5-sources.jar](https://dl.google.com/dl/android/maven2/androidx/compose/ui/ui-android/1.7.5/ui-android-1.7.5-sources.jar)（`WindowRecomposer.android.kt`、`MotionDurationScale.kt`）。
- **【官方事实】**在 Compose UI 1.7.5 的公开源码中**没有** `LocalMotionDurationScale` 这个 CompositionLocal；只有 `androidx.compose.ui.MotionDurationScale` 接口及 `MotionDurationScale.Key`。不要写 `LocalMotionDurationScale.current`，会编译失败。（同上官方 artifact；API 参考：[MotionDurationScale](https://developer.android.com/reference/kotlin/androidx/compose/ui/MotionDurationScale)）
- **【官方事实】**测试想控制时长，可给 `runComposeUiTest` / `create*ComposeRule` 的 `effectContext` 传入自定义 `MotionDurationScale` 实现；动画测试可关闭 `mainClock.autoAdvance` 后逐帧 `advanceTimeBy` / `advanceTimeByFrame`。[MotionDurationScale API reference — Testing](https://developer.android.com/reference/kotlin/androidx/compose/ui/MotionDurationScale)、[Test animations in Compose](https://developer.android.com/develop/ui/compose/animation/testing)
- **【官方事实】**系统设置常量语义：`ANIMATOR_DURATION_SCALE` 影响 Animator 动画的起始延迟与时长，0 立即结束；`TRANSITION_ANIMATION_SCALE` 是 Activity 过渡缩放，0 禁用窗口过渡；`WINDOW_ANIMATION_SCALE` 是普通窗口动画。[Settings.Global API reference](https://developer.android.com/reference/android/provider/Settings.Global)
- **【官方事实】**Android 无障碍里所谓「移除动画 / Remove animations」的开关确实存在，官方无障碍深链页把它列为 `https://g.co/android/animations` 的目标设置。[Android accessibility deep links](https://support.google.com/accessibility/android/answer/16635954)

### 8.2 对现有 `rememberReducedMotion()` 的判断

本 App `FeedScreen.kt:3056-3080` 有私有 `rememberReducedMotion()`，通过 `ContentObserver` 监听 `ANIMATOR_DURATION_SCALE` 和 `TRANSITION_ANIMATION_SCALE` 是否为 0。它的源码注释「Compose 无原生等价物」是不准确的。

【适配判断】

- **Compose 原生动画已经自动跟随 `ANIMATOR_DURATION_SCALE`**（通过 `MotionDurationScale`），因此不需要在代码里再乘倍率或手写 `if (reduced) 0ms else ...` 的时长缩放；重复缩放会造成行为不一致。
- **仍保留 `rememberReducedMotion()` 的价值**：M3 对减少动效的指导不是「全部瞬间跳变」，而是「用柔和 fade 替代大幅滑动/缩放、关闭视差/形态变形等装饰效果」。[Transitions — applying transitions](https://m3.material.io/styles/motion/transitions/transition-patterns) 本 App 也有一些无限循环/视差/装饰动画（如 `SunwheelLoader`、`AboutScreen` 的 Canvas 旋转、`MathBackdrop`、`AboutOrrery` 等），这些可以用该布尔值切到静态图/极简 fade。建议未来把此 helper 提到公共文件复用（当前是 `FeedScreen` 私有），但这是后续代码改动，不在本次调研范围。
- **检查项**：`rememberReducedMotion` 同时检查 `ANIMATOR_DURATION_SCALE` 和 `TRANSITION_ANIMATION_SCALE` 是对系统「移除动画」的保守判据；Compose 自身只直接读前者。若用户只把 `ANIMATOR_DURATION_SCALE` 调为 0（常见开发者选项路径），Compose 动画会立即结束；若只把 `TRANSITION_ANIMATION_SCALE` 调为 0，Compose 动画仍可能运行，这时自建 helper 可让装饰动画也停下。两者并存是合理的。

### 8.3 性能陷阱与低端机验收（TYH601M / Android 10）

【官方事实】Compose 一帧分 Composition → Layout → Draw 三阶段；把频繁变化的读取放到 Layout/Draw 可跳过 Composition，把频繁变化的状态传给 `Modifier.offset { }`、`graphicsLayer { }`、`drawBehind { }` 等 lambda 版 modifier 比传值更省；避免「向后写」（在组合中写已读取的状态），否则可能每帧重组。[Compose phases and performance](https://developer.android.com/develop/ui/compose/performance/phases)、[Compose performance best practices](https://developer.android.com/develop/ui/compose/performance/bestpractices)、[Animation quick guide — Optimize animation performance](https://developer.android.com/develop/ui/compose/animation/quick-guide)

【适配判断】针对本 App：

1. **`AnimatedContent` 下旧/新屏同时组合是最大风险**：从「课表」切到「资讯」或「我的」时，`TimetableScreen` 可能同时持有 Canvas 周视图、`HorizontalPager`、`LazyColumn`；`FeedScreen` 持有多个 page + `LazyColumn`；`UserScreen` 有大量卡片。180–240ms 内双份重组/绘制在 TYH601M 上可能掉帧。建议：
   - 先给根 Tab 用 120–180ms 短 fade（必要时 `Crossfade`），不要加 blur/阴影/视差/大位移；
   - 不同时做 `AnimatedContent` + `SharedTransitionLayout` + 无限循环动画；
   - 不在转场期间启动新网络的 `LaunchedEffect`；先让 VM 已有缓存生效，再在首帧后刷新。
2. **避免每帧重组**：新增的转场/按压/选中态读取要尽量放进 `graphicsLayer { }`、`drawBehind { }`、`offset { }` lambda 或 `animate*AsState` 后只在该 lambda 里读 `by` 值；现有 `LedgerKit.ledgerPress` 已是正面样例。
3. **谨慎在 Lazy 列表项里做进入/错峰动画**：官方警告 `LaunchedEffect` 在 lazy layout item 中会因滚出/滚回重新启动；`AnimatedVisibility` / `AnimatedContent` 在 lazy item 里也会随 item 复用/销毁反复触发。要做只做列表容器/页头，不在每个滚动项上做「入场」。
4. **`animatedContentSize` / `SizeTransform` 的布局代价**：尺寸动画会让父布局参与重新测量；长列表、全屏页面不要用 `SizeTransform` 做无意义的高度变化；全屏路由是等尺寸，交给 fade/slide 即可。
5. **`LocalPreviewScreen` PDF/图片、`LibrarySeatsScreen` WebView、地图/Canvas 页面**：不要作为共享元素端；这些页面也不建议由复杂的全屏转场带入，输入进详情前先确认首帧已可用；必要时直接无动画切换（可访问性和流畅性优先）。
6. **测量而非猜测**：使用 release 构建在 TYH601M 上记录 jank。官方提供 JankStats 跟踪超长绘制帧和 UI 状态上下文，Macrobenchmark `FrameTimingMetric` 可测关键路径；Now in Android 也在 `MainActivity` 注入 `JankStats`。[Benchmarking overview](https://developer.android.com/topic/performance/benchmarking/benchmarking-overview)、[Now in Android MainActivity.kt](https://github.com/android/nowinandroid/blob/2982e63/app/src/main/kotlin/com/google/samples/apps/nowinandroid/MainActivity.kt)。本 App 已有 `DebugLog`/调试页，可先只打本地 log/帧耗时，不增加公开遥测。
7. **无障碍/语义**：`AnimatedContent` 转场期间旧屏仍在组合；屏幕阅读器可能看到过渡中的旧内容。官方 `AnimateVisibility` 说明「透明度方案会让内容仍留在组合和阅读器里；`AnimatedVisibility` 最终会从组合移除」。[Animation modifiers and composables](https://developer.android.com/develop/ui/compose/animation/composables-modifiers) 优先 `AnimatedContent`/`AnimatedVisibility` 而不是手动 alpha；转场结束后确认 TalkBack 焦点落在新页标题，且返回键/触控在转场期间不会命中旧页（需真机测）。
8. **测试**：新增转场可用 `mainClock.autoAdvance = false` + `advanceTimeByFrame()` 检查中间帧；但不要让单元测试依赖 spring/时长精确值（更容易不稳定）。官方动画测试文档：[Test animations in Compose](https://developer.android.com/develop/ui/compose/animation/testing)、[Synchronized tests](https://developer.android.com/develop/ui/compose/testing/synchronization)。

---

## 9. 对本 App 的实施优先级（建议）

| 优先级 | 动作 | 改动面 | 依赖/风险 | 验收 |
|---|---|---|---|---|
| **P0** | `InkNavBar` 选中态加 180ms 颜色/图标 tint 过渡 | 单文件 `InkNavBar.kt`，低风险 | 无新增依赖；只动选中项 | 三栏切换目视有过渡，无回弹，不闪烁；对比度不变 |
| **P0** | 根三栏内容加短 fade-through（`AnimatedContent` 或 `Crossfade`），`SaveableStateProvider` 移入 target lambda | `EnRouteRoot.kt` 小改 | 转场期间双页共存；需核对 BackHandler、滚动位置；TYH601M 需测帧率 | 三栏往返后列表/pager 位置保留；返回键仍正常；无 ANR/jank；系统动画缩放 0 时即时切换 |
| **P0/P1** | `UserScreen` 二级页栈加 forward/backward slide+fade（≤240ms），方向由 push/pop 显式记录 | `UserScreen.kt` 中等 | 页面多、返回逻辑多；需逐一验证 `pageStates`、BackHandler、转场中的重复 key | 任意二级页进入/返回动画方向正确、不重播滚动、返回键不误触旧页 |
| **P1** | 根三栏/二级页的返回改为 `PredictiveBackHandler` 试点（先 1 条栈） | 单点改造 + 手势状态 | Android 10 无预览；需处理取消手势、转场中回调优先级；不能根层拦截 | Android 13/14/15 手势预览/取消正常；Android 10 返回正常；不破坏原有 `BackHandler` |
| **P1** | 为新增 CTA / 重点卡片加按压缩放（沿用 `graphicsLayer` + `Motion.fast`）；不要全局换 ripple | 点状 | 现有 `indication=null` 路径多，避免误改 | 按压态 120ms 内可见、抬起恢复；不改变低端机帧率 |
| **P2** | 资讯列表 → 详情的 `sharedBounds`（仅卡片边界/标题）试点 | `FeedScreen` 内局部，实验 API opt-in | Compose 1.7.5 共享转场实验性；详情含 WebView/PDF 时不可用；需唯一 key + modifier 顺序 | 仅在两端内容稳定时开启；无共享元素匹配时自动退化为普通转场；不出现跳变/遮挡/白屏 |
| **P3（暂不做）** | 引入 Navigation Compose / Navigation 3 重构路由 | 全 App 架构级 | 与现有手写栈/VM/图标/返回逻辑深度耦合；只为动效不划算 | 若未来有深链、进程恢复、多返回栈需求，单独立项 |
| **P3（暂不做）** | 升级 Compose 1.10+ / Material3 1.4+ 以稳定共享元素、启用 MotionScheme | 全依赖链 | 需重新评估 AGP/Kotlin/compileSdk/依赖矩阵；且 M3 Expressive 回弹与现有「无回弹」冲突 | 另立版本升级任务，独立基准与回归 |

---

## 10. 一手来源索引（全部为本次 2026-12-25 核对）

**AndroidX / Compose 动画与共享元素**

- [Animation modifiers and composables](https://developer.android.com/develop/ui/compose/animation/composables-modifiers)
- [Animation quick guide](https://developer.android.com/develop/ui/compose/animation/quick-guide)
- [Shared element transitions in Compose](https://developer.android.com/develop/ui/compose/animation/shared-elements)
- [Shared elements with Navigation](https://developer.android.com/develop/ui/compose/animation/shared-elements/navigation)
- [AnimatedContent API reference](https://developer.android.com/reference/kotlin/androidx/compose/animation/AnimatedContent.composable)
- [SharedTransitionLayout API reference](https://developer.android.com/reference/kotlin/androidx/compose/animation/SharedTransitionLayout.composable)
- [SaveableStateHolder API reference](https://developer.android.com/reference/kotlin/androidx/compose/runtime/saveable/SaveableStateHolder)
- [Compose Animation 1.7.0 release notes](https://developer.android.com/jetpack/androidx/releases/compose-animation#1.7.0)
- [Compose Animation 1.10.0 release notes](https://developer.android.com/jetpack/androidx/releases/compose-animation#1.10.0)
- [Compose Animation release notes（总览）](https://developer.android.com/jetpack/androidx/releases/compose-animation)
- [Compose BOM 2024.10.01 POM（官方 Maven 产物）](https://dl.google.com/dl/android/maven2/androidx/compose/compose-bom/2024.10.01/compose-bom-2024.10.01.pom)
- [BOM to library version mapping](https://developer.android.com/develop/ui/compose/bom/bom-mapping)
- [Compose UI 1.7.5 sources（官方 Maven 产物）](https://dl.google.com/dl/android/maven2/androidx/compose/ui/ui-android/1.7.5/ui-android-1.7.5-sources.jar)
- [runtime-saveable 1.7.5 sources](https://dl.google.com/dl/android/maven2/androidx/compose/runtime/runtime-saveable-android/1.7.5/runtime-saveable-android-1.7.5-sources.jar)
- [material3 1.3.1 sources](https://dl.google.com/dl/android/maven2/androidx/compose/material3/material3-android/1.3.1/material3-android-1.3.1-sources.jar)

**Navigation / Predictive Back**

- [Navigation overview](https://developer.android.com/develop/ui/compose/navigation)
- [NavHost API reference](https://developer.android.com/reference/kotlin/androidx/navigation/compose/NavHost.composable)
- [Set up predictive back](https://developer.android.com/develop/ui/compose/system/predictive-back-setup)
- [Add support for predictive back gesture](https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture)
- [Add custom in-app transitions and animations](https://developer.android.com/guide/navigation/custom-back/support-animations)
- [PredictiveBackHandler API reference](https://developer.android.com/reference/kotlin/androidx/activity/compose/PredictiveBackHandler.composable)
- [Predictive back codelab](https://developer.android.com/codelabs/predictive-back)
- [Android 13 predictive back feature](https://developer.android.com/about/versions/13/features/predictive-back-gesture)
- [Set up edge-to-edge](https://developer.android.com/develop/ui/compose/system/setup-e2e)

**Material 3 / 动效规范**

- [Material 3 Transitions（transition patterns）](https://m3.material.io/styles/motion/transitions/transition-patterns)
- [Material 3 Easing and duration（应用指导）](https://m3.material.io/styles/motion/easing-and-duration)
- [Material 3 Easing and duration（tokens & specs）](https://m3.material.io/styles/motion/easing-and-duration/tokens-specs)
- [Material 3 Motion physics system（overview）](https://m3.material.io/styles/motion/overview)
- [Compose Material3 1.4.0 release notes](https://developer.android.com/jetpack/androidx/releases/compose-material3#1.4.0)

**交互反馈 / 性能 / 无障碍**

- [Migrate to Indication and Ripple APIs](https://developer.android.com/develop/ui/compose/touch-input/user-interactions/migrate-indication-ripple)
- [Indicate focus state](https://developer.android.com/develop/ui/compose/touch-input/focus/focused-state)
- [Graphics modifiers](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers)
- [MotionDurationScale API reference](https://developer.android.com/reference/kotlin/androidx/compose/ui/MotionDurationScale)
- [Settings.Global API reference](https://developer.android.com/reference/android/provider/Settings.Global)
- [Android accessibility deep links（Remove animations 入口）](https://support.google.com/accessibility/android/answer/16635954)
- [Compose phases and performance](https://developer.android.com/develop/ui/compose/performance/phases)
- [Compose performance best practices](https://developer.android.com/develop/ui/compose/performance/bestpractices)
- [Test animations in Compose](https://developer.android.com/develop/ui/compose/animation/testing)
- [Synchronized tests in Compose](https://developer.android.com/develop/ui/compose/testing/synchronization)
- [Benchmarking overview（JankStats / Macrobenchmark）](https://developer.android.com/topic/performance/benchmarking/benchmarking-overview)

**官方源码 / 示例**

- [Now in Android — NiaApp.kt @ 2982e63](https://github.com/android/nowinandroid/blob/2982e63/app/src/main/kotlin/com/google/samples/apps/nowinandroid/ui/NiaApp.kt)
- [Now in Android — MainActivity.kt @ 2982e63](https://github.com/android/nowinandroid/blob/2982e63/app/src/main/kotlin/com/google/samples/apps/nowinandroid/MainActivity.kt)
- [Now in Android — JankStatsModule.kt @ 2982e63](https://github.com/android/nowinandroid/blob/2982e63/app/src/main/kotlin/com/google/samples/apps/nowinandroid/di/JankStatsModule.kt)
- [Now in Android — Navigation.kt @ 2982e63](https://github.com/android/nowinandroid/blob/2982e63/core/designsystem/src/main/kotlin/com/google/samples/apps/nowinandroid/core/designsystem/component/Navigation.kt)
- [Compose samples — JetsnackApp.kt @ 924e1b5](https://github.com/android/compose-samples/blob/924e1b5/Jetsnack/app/src/main/java/com/example/jetsnack/ui/JetsnackApp.kt)
- [Compose samples — SnackDetail.kt @ 924e1b5](https://github.com/android/compose-samples/blob/924e1b5/Jetsnack/app/src/main/java/com/example/jetsnack/ui/snackdetail/SnackDetail.kt)
- [Compose samples — Home.kt @ 924e1b5](https://github.com/android/compose-samples/blob/924e1b5/Jetsnack/app/src/main/java/com/example/jetsnack/ui/home/Home.kt)
- [Compose samples — SnackSharedElementKey.kt @ 924e1b5](https://github.com/android/compose-samples/blob/924e1b5/Jetsnack/app/src/main/java/com/example/jetsnack/ui/SnackSharedElementKey.kt)

**本仓库只读核对点（非网络来源）**

- 依赖：`app/build.gradle.kts:39,44,45,139,143,153`；根 `build.gradle.kts:2-4`（AGP 8.7.3 / Kotlin 2.0.21）。
- 根导航：`app/src/main/java/cn/dkarbon/enroute/ui/EnRouteRoot.kt:115,212-226`（`SaveableStateHolder`，无 `AnimatedContent`）。
- 二级页栈：`.../ui/user/UserScreen.kt:130-140,154-170,758-777`（手写栈 + `SaveableStateProvider`；桌面图标按压 0.92 缩放）。
- 列表/详情：`.../ui/feed/FeedScreen.kt:266-307,3056-3080`（条件分支 + `SaveableStateHolder`；私有 `rememberReducedMotion`）；`SunwheelLoader.kt` 已接收 `reducedMotion`。
- 底部导航：`.../ui/kit/InkNavBar.kt:44-128`（当前无显式选中动画；`indication = null` 的条目见全仓 grep 结果）。
- 触控/微反馈：`.../ui/ledger/LedgerKit.kt:78-121`（`ledgerPress` 使用 `drawBehind` 读取按压态，无 ripple）。
- 动效 token：`.../ui/theme/HardTokens.kt:165-170`（`Motion.fast=120 / base=180 / slow=240`，无回弹）。
- 系统/手势：`MainActivity.kt:67-80`（`enableEdgeToEdge`）、`AndroidManifest.xml`（未设置 `enableOnBackInvokedCallback`，targetSdk 35 按官方规则无需设置）。

---

## 11. 最终建议（一句话版）

**先把「根 Tab 短淡入淡出 + 用户栈前后方向转场 + 底部选中态颜色过渡」做成 180–240ms、无回弹、可被系统时长倍率自动关闭的 P0；用 `SaveableStateProvider` 留在 target lambda 内保住现有状态；predictive back 在一条栈上试点；共享元素/容器变换留到 P2，并只在无 `AndroidView`/WebView、内容稳定的 Feed 卡片边界上试。不要为了动效重写导航，也不要为了 M3 规范破坏本 App 的硬朗无回弹 token。**
