# AGENTS.md

沈阳农业大学「沈农在途」Android App（Kotlin / Jetpack Compose，包名 `cn.dkarbon.enroute`）。

## 先读这些

- `docs/项目总览与模块地图.md` —— **新接手先读**：架构图、模块表、数据流与生命周期图、5 分钟路线图
- `README.md` —— 构建方式、接口现状、测试数量
- `docs/URP-学生端接口清单.md` —— 教务接口实测结论
- `docs/SYAU-校内平台清单与可嵌入性评估.md` —— 校内站群（VSB）
- `docs/评审-*.md` —— 设计 / 代码评审
- `docs/_probe/` —— 脱敏原始 payload，可当单测夹具

## 硬规矩

1. **数据诚实**：解析不出来就留空显示「暂缺 / —」；不填 0、不猜日期、不用相近字段冒充。
   例：竞赛平台条目的 `publishedAt` 故意留空（报名起始日 ≠ 发布日）；绩点缺失显示「暂缺」。
   界面只出现真实字段可推导的内容，**禁止**阅读量 / 点赞 / 评论 / 热度 / 推荐评分这类无源数据。
2. **只读教务**：选课、退课、考试报名、评教提交、个人信息修改一律不碰。
3. **只缓存自己的数据**：不缓存他人课表 / 成绩。
4. **接口逆向留证据**：新接口写清实测日期、请求形态、返回样本位置，并配 JVM 单测锁 schema。
5. **抓取边界**：只抓公开只读页面。`FeedGuard` 保留主机白名单（校内 + 登记校外源）、http/https、
   响应大小上限、同主机限速；`download.jsp` 图形验证码附件只给「浏览器打开」。
   校内路径与查询参数**不再按 robots 拦截**（2026-12-15 主人决定，否则拿不到主站 `/info/` 正文）。
   **个人测试构建，分发需学校授权。**
6. **使用统计**（2026-12-15 放宽）：可采集更多用于开发决策的数据；公开侧（网站 / 接口）只放
   聚合统计，明细只留服务器不公开，**不得公开泄露个人身份或内容**。

## 编译与验证

- **原子批次两步编译**：同一页面/组件改完（尽量 ≤3 个文件）先跑 `python tools/release/preflight.py`
  （秒级，不过直接修、不启 Gradle），再跑 `compile-check.bat`（已接入 preflight、UTF-8 日志、只编
  Kotlin 不打包）；定位编译错误可随时重跑这两步。只在需要跑全量单测/装机/发版时才跑
  `build-test.bat` / `build-release.bat`。抽离公共组件与改页面视觉分两批做，先确认组件像素不变再换页面。
- 编译 + 单测：`cmd.exe /c build-test.bat`（日志 `build-log.txt` 为 **UTF-8**；脚本先跑
  `tools/release/preflight.py`（6 项检查，含第⑥项非 ui/kit 禁手写 `PathMeasure`/`arcTo`），失败时只写
  `[preflight] FAILED` / `EXIT=2` / `build-done.txt`，**不启动 Gradle**）。`build-release.bat` 同样先预检、日志 `build-release-log.txt` 为 UTF-8。
  `compile-check.bat` 只编译 Kotlin。
- 成败只看日志末尾：同时有 `BUILD SUCCESSFUL` 与 `EXIT=0` 才算过；**不要**用 `$LASTEXITCODE`。
- **防编译失败硬规矩（改完先自检，再编译）**：
  1. **批量改完先静态自检**：先跑 `python tools/release/preflight.py`（只读、<10 秒：语法/括号与
     拼接残留、`R.drawable.*`/`R.mipmap.*` 引用、import 与已删顶层类残留、`versionCode`
     公式、Gradle 防撞锁），或用本地 Python/脚本做语法与符号自检，过了再调 Gradle；
     preflight 不过直接停。
  2. **Gradle 运行中绝不改源码**：等构建结束再改；中间态改动曾导致编译失败（见
     `docs/交接-地图手势与标注共享-UI对齐原型与剩余任务计划-2026-12-24.md`「编译进行中绝不改源码」）。
     Gradle 8.11.1 / JDK 17；**同一时间只允许一个 Gradle 构建**；撞锁先删
     `app/build/intermediates/desugar_graph`，不要 kill 别人的进程。
  3. **整段替换函数/代码必须用精确 old/new 边界**：禁止跨行模糊删行；替换后核对成对 `{}` /
     参数列表，别留下多余 `}` / `}}` 或孤立 `Modifier` 起始行。
  4. **API 签名先查再写**：`PathMeasure` / `RadialGradient` / Compose `Path` 等先看本地源码或
     jar/官方签名，再落笔（见下方禁犯清单）。
  5. **顶层类与 R 资源增删要同步**：新增或删除顶层 `class`/`object`/`interface`/`typealias`/`enum`
     后同步清测试 `import` 与引用；删/改资源后清掉 `R.drawable.*` / `R.mipmap.*` 与 XML
     `@drawable/`、`@mipmap/` 的悬空引用。
- **编译禁犯清单（按本仓库当前代码与本地 Compose 1.7.5 / BOM 2024.10.01 jar 核对）**：
  1. **PathMeasure**：`ui/kit/Ornament.kt` 的 `EnrAstroGlyph` 用 `android.graphics.PathMeasure(ap, false)`（配
     `asAndroidPath()`），`getSegment(0f, take, piece, true)` 返回 `Boolean`，第 3 个参数必须是
     Android `Path` 且要复用/新建承接段，不能把返回值当路径；`length` 只表示当前 contour，
     遍历要靠 `nextContour()`；Compose 的 `Path` 上没有 Android 式 `getSegment`。
  2. **RadialGradient / ShaderBrush**：在 Compose 1.7.5 中
     `androidx.compose.ui.graphics.RadialGradient` 是 `ShaderBrush` 的子类，不是工厂函数；
     径向渐变用 `Brush.radialGradient(colors = …, center = …, radius = …, tileMode = …)` 或
     `RadialGradient(colors, colorStops, center, radius, tileMode)` 并用具名参数，别按
     `android.graphics.RadialGradient` 的参数顺序写；自定义 `ShaderBrush` 要实现
     `createShader(size: Size): Shader`，包现有 `Shader` 用顶层 `ShaderBrush(shader)`
     （见 `AnchoredCard.kt` 的 `ImageShader`）；本版没有 `Brush.bitmap`。
  3. **Compose Path 不是 android.graphics.Path**：`androidx.compose.ui.graphics.Path` 是接口，
     `Path()` 来自 Compose 导入；`Path.addPath(path: Path, offset: Offset = Offset.Zero)` 与
     `ImageVector.Builder.addPath(pathData = …, fill/stroke = …, pathFillType = …)`（`AppIcons.kt`）
     是不同接收者的 API；与 Android 路径互转用 `asAndroidPath()` / `asComposePath()`
     （`ui/kit/Ornament.kt`），不要把 `android.graphics.Path` 直接传给 Compose 的 `Path` 参数。
  4. **整段替换留下尾括号 / 孤立 `Modifier`**：若新函数已带 `}`，旧函数的闭合 `}` 会残留成
     多余 `}` / `}}`（或使后续 `Modifier` 行悬空）；替换必须整段精确匹配 old/new，改完先跑
     preflight——它会报 `多余的 '}'`、`疑似多余的闭括号行`、`孤立的 Modifier 起始行`。
- 真机：TYH601M（Android 10，adb 设备 `K722BA1212402612`；换机时更新这里）。
  禁止 `mobile_clear_app_data`（会清课表 / 登录态）。校内接口（10.2.0.47、cxcy）只在校内网可达。
- 装机：默认 release 包；debug 包必须先按 release 密钥重签（`local.properties` 里的
  `ENROUTE_STORE_FILE` / `ENROUTE_KEY_ALIAS`，密码用 `env:` 传，别写进命令历史）：
  `apksigner.bat sign --ks <store> --ks-key-alias <alias> --ks-pass env:KS_PASS --key-pass env:KEY_PASS --in app-debug.apk --out app-debug-release-signed.apk`。
  **绝不能为了装上而卸载**（清课表 / 地图标注 / 登录凭据）。
- 华为安装器会弹两次「继续安装」：`uiautomator dump` 后**先认 `package` 与待装包名**再点按钮；
  安装成功页只点「完成」，**不碰「值得一试」的「安装」**（曾误装一堆应用）。
- `local.properties` 逐行写、每行换行结尾（`sdk.dir` + 4 个 `ENROUTE_*` + `CMAP_API_KEY`）。

## 推送

- `origin = git@ssh.github.com:Starzzb/SYAU-enroute.git`，
  `core.sshCommand = ssh -p 443 -o StrictHostKeyChecking=accept-new`。
- 到 github.com:443 的 git 端点会被 RST；`api.github.com` 与 `ssh.github.com:443` 可用。
  凭据是仓库级 deploy key（id 173294912，私钥 `C:/Users/28759/.ssh/id_ed25519`；2026-12-15 重注册）。
- 日常直接 `git push / fetch`，不加 `-c http.proxy=`。排障：Connection reset → remote 被改回 https；
  publickey 失败 → 重新注册 deploy key。

## 视觉与文案

- **HTML→Compose 复现与公共组件约定（`Enr` 前缀）**：
  - 新建公共视觉组件统一带 `Enr` 前缀：Composable 用 `EnrXxx`，`Modifier` 扩展用 `enrXxx`。
    现有常用组件在 `ui/kit/Ornament.kt` 与 `Shadows.kt` / `PaperTexture.kt`：
    `EnrDashedBorderBox`（圆角虚线框+可选自转）、`EnrCornerBracketCard`（细描边+9dp L 角标卡）、
    `EnrDrawOnGlyphBox`（36dp 圆盘+虚线轨道+点击逐笔生长/点染/涟漪）、`EnrSectionReplayHeader`、
    `EnrAstroGlyph`（十枚星轨图标）、`Modifier.enrDotPattern`、`Modifier.enrSoftShadow`。
    老组件（`DetailScaffold` / `PaperFrame` / `AnchoredCard` / `InkTabStrip` / `paperTexture`）保持原名复用。
  - **CSS→Compose 语义照表，不自由发挥**：`border: dashed` + 圆角 → `EnrDashedBorderBox`（禁画成圆环或加无关红点）；
    `:before`/`:after` L 角标 → `EnrCornerBracketCard`（贴外层无 padding 边缘画，别被内容内边距推走）；`box-shadow: blur` →
    `Modifier.enrSoftShadow`；`stroke-dasharray` 逐笔生长 → `EnrDrawOnGlyphBox`。
  - 页面文件（`ui/**` 排除 `ui/kit/`）新增装饰几何**禁止手写 `PathMeasure` / `arcTo`**；公共组件不够用时先扩公共组件再用。
- **SVG 图标零手译圆弧**：品牌 Logo 与含负空间镂空的复杂徽标，一律用 `tools/release/render_svg_icons.py`
  （Inkscape 直出无损 WebP，`--verify` 校验像素一致）从终稿 SVG 渲染；禁手改 `A/a` 圆弧参数或拼 `evenOdd`。
- **代码侧 UI 测试优先于 adb 截图**（2026-12-25 落地，零手机、零模拟器）：
  - 组件与页面视觉/交互测试用 **Robolectric（`sdk=28`）+ Compose UI Test** 在本机 JVM 直接跑：
    点击交互测试（如 `EnrKitComponentTest` 验证「点圆盘只重播不折叠、点整行才折叠」）与像素级测试
    （`@GraphicsMode(GraphicsMode.Mode.NATIVE)` 把 ComposeView `draw` 进 `Bitmap` 导出 PNG 到
    `app/build/reports/ui-samples/`，并断言像素几何：圆角虚线框四角留白与贯穿边、L 角标贴外缘臂长等）。
  - **Robolectric 实操排障补充（2026-12-25 实测）**：
    - 页面内含常驻 `rememberInfiniteTransition`（如课表预览的幽灵/驱动动画）时，`createComposeRule()` 的
      `waitForIdle` / `performClick` 会卡到 `AppNotIdleException`（60 秒超时）；这类含无限动画页的手势测试
      优先拆纯停位规则做 JVM 单测（如 `WorkbenchDrawerDragTest`）+ 真机一次性终验，不要反复用 `ShadowLooper` 仿真硬扛。
    - **抽屉/底部面板拖拽的黄金法则**：拖动对象高度变化会改变它自身在窗口中的位置，若读相对控件自身的
      `change.position.y` 求差，会把控件自身位移反馈抵消（表现为「从下往上拉只走一半、甚至弹回起点」）；
      必须换算成窗口坐标（`change.position.y + 控件 positionInWindow().y`）求差，且 `onVerticalDrag` 内同步赋值状态、
      松手/点胶囊动画统一走单一 job 互斥 cancel，禁止每个拖动事件各开 `scope.launch`。
  - 跑法：`gradle :app:testDebugUnitTest --tests "<测试类>"`（或 `build-test.bat` 全量跑）。
    本机若配置了 `O:/dev/tools/robolectric-deps` 离线 `android-all-instrumented` jar，Gradle 会自动开启
    `robolectric.offline=true`（不联网、不写 `C:\Users` 锁文件）；其它机器无此目录则回退在线 Maven 解析。
  - Robolectric 注意事项（已实测踩坑）：
    1. 宿主 Activity 必须在 `app/src/debug/AndroidManifest.xml` 声明 `androidx.activity.ComponentActivity`，release 不合并；
    2. `Canvas.drawView` 手动测量渲染时 density 默认是 mdpi（`density=1`），断言像素长度必须用 `resources.displayMetrics.density` 换算；
    3. 语义树查找用 ASCII `Modifier.testTag`（如 `EnrGlyphIcon_0`），不要把中文 `contentDescription` 当 `testTag` 查；
    4. 模拟器/真机 adb 截图只留给必须验证硬件/系统弹窗/真实联网链路的终验，不再用于每次组件微调。
- **视觉测试只锁底线不锁死审美**：单测锁数据诚实、对比度下限（正文 ≥4.5、描边 ≥3.0）与几何规则；禁写「品牌色必须低于某对比度」这类反向断言。

- **浏览器自动化第一优先级永远是 Playwright**：页面验收、截图、点按统一走 Playwright
  （优先本会话的 `mcp__playwright__*`）；不要直接启动 `msedge` / Edge 无头，也不要自建 CDP 端口脚本，
  不要改用其它浏览器替代。
- **看得见的效果先出 HTML 原型**：放 `docs/design/`，单文件自包含、配色取自 token、
  假数据用张三 / 2024000000、用 Playwright 截图自查；确认后再写 Compose。
  数据层 / 解析器 / 缓存 / 接口 / 纯文案不用原型。
- **全功能交互原型是前端改动的硬门槛**：`docs/prototype/index.html`（配套 `proto.css` / `proto.js`）
  只记录仓库最新提交每个标签页、子页、浮层与主要交互的效果。每次改前端（页面、组件、文案、
  token、导航、状态或交互），必须在同一批改动里同步更新原型并逐页验收；新增页/浮层/交互要补进
  侧栏索引与事件处理。旧版整份归档到 `docs/prototype/archive/YYYY-MM-DD-<主题>/`，根目录不留旧版。
  原型纯假数据、不联网、不写真实账号。细则见 `docs/prototype/README.md`。
- **界面提示用设计，不用文字**：可操作性靠形态（折角、露边、渐隐、投影、动效）表达；
  禁「轻点展开」「点击查看」这类说明书文字；按钮动作名不算提示。
- **变更说明写 `docs/` 或 commit message，不写界面**（法律 / 隐私类义务告知除外）。
- 视觉风格（圆角 / 阴影 / 渐变 / 图标库）不再作为硬规则，按具体设计判断。

## 版本与发版

- 版本号**第二位 +0.1**（`0.20.x` → `0.21.0`），发布版 `versionCode` 按公式 `400 + (mNN - 32) × 10`（如 m61=690、m62=700），绝不回退；
  未经允许不上 1.x；第三位留给补丁；`+mNN` 是本轮迭代标识。改三处：`app/build.gradle.kts`、
  `CHANGELOG.md`、`releases/SYAU-enroute-mNN.apk`。
- **发版前先问**：改版本号、打 tag、`gh release create`、改 `releases/latest.json` 都要主人点头。
- Release 正文与 `latest.json` 的 `notes` 同文：**≤200 字、一句话、动词起手、逗号串接**，
  只说做了什么；不写原因 / 技术细节 / 类名 / 文件名 / 代号 / 色值。草稿先给主人确认。
  范本：「完善了资讯页显示方式，添加详细正文附件展示，优化附件显示视觉效果」。
- 发版前逐项核对：版本号 → CHANGELOG → README（版本、依赖、目录、资产、包体）→ docs →
  `latest.json`（`versionCode` / `versionName` / `url` / `sha256` / `size` / `notes` 六项，
  sha256 现算）→ 产物一致（`releases/`、tag、自建分发口 `47.95.12.198:/var/www/app/` 同 sha256，
  用 `server/telemetry/publish_app.sh` 上传）→ 单测 → 真机主路径。

## Agent skills

- Issue tracker：`.scratch/<feature-slug>/issues/<NN>-<slug>.md`（见 `docs/agents/issue-tracker.md`）。
- Triage labels：`needs-triage` / `needs-info` / `ready-for-agent` / `ready-for-human` / `wontfix`。
- Domain docs：`GLOSSARY.md` + `docs/adr/`（按需生成，见 `docs/agents/domain.md`）。
