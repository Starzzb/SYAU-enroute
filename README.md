# 青途 · EnRoute

沈阳农业大学学生用的个人 Android 应用（应用名「青途」，原名「沈农在途」，包名 `cn.dkarbon.enroute`）。

课表、空闲教室、教师信息、考试、成绩与学业细读、培养方案、课程大纲、校园地图、图书馆选座与定时抢座、校园网网费、校内资讯都在一个 App 里。

界面是墨洗纸本语汇：纸面底色、墨色层次、细线分隔。外观设置提供三套预设主题（分段按钮标 A / B / C，对应「硬朗农业 / 学院纸本 / 笺」），明暗跟随所选模式（跟随系统 / 浅色 / 深色），点选即刻生效；当前不提供自由取色。

## 下载

| | |
| --- | --- |
| 最新版（GitHub Release 直达） | https://github.com/Starzzb/SYAU-enroute/releases/latest |
| 全部公开版本（m62 起，含发版说明） | https://github.com/Starzzb/SYAU-enroute/releases |

- 支持 Android 8.0（API 26）及以上。
- 正式包沿用同一张 release 证书签名（证书 SHA-256 指纹 `538ef010bee7e9a5125d0ea4f78c00e156f24ad9d7c043bda148e8aa2af1e8b6`，已实测 m60 / m62 / m66 一致），覆盖安装即可升级，不会清掉课表、地图标注与已保存的登录凭据。
- **应用内更新顺序**（m66 起，仓库为公开仓库）：
  - 更新清单 `latest.json`：国内镜像 `gh-proxy.com` → `ghproxy.net` → 自建分发口 `47.95.12.198:18082` → 备用口 `18081`。
  - 安装包下载：镜像 Release（`gh-proxy.com` → `ghproxy.net`）→ 自建分发口 APK 兜底 → GitHub 直连兜底。
  - 安全约束：`latest.json` 的入口地址只放行本仓库 GitHub Releases 前缀（兼容 m65 下发的自建口地址），下载跳转只认 GitHub 与已登记的镜像域；下载完成后必须过 `sha256` 校验与 Android 签名校验，任何一步不符直接删包。

## 数据来源与内置资产

- **教务与课程数据**（教务 `http://10.2.0.47`，仅校园网可达，全程只读）：课表 / 历年课表 / 空闲教室 / 考试 / 成绩 / 培养完成情况 / 课程大纲 / 全校开课。
  - **课程大纲不内置在 APK 里**（2026-12-25 起移除了 14 册 2066 门离线大纲资产，包体因此缩小约 4.2 MB）。现在登录后从教务在线大纲接口 `syllabus_show` 按本人课程后台批量拉取（单次上限 120 门，可在「我的 → 课程大纲」手动同步或单门重试），只缓存到本机 `filesDir/curriculum_cache/syllabus/`；点开课程可切换中 / 英文大纲（英文大纲按需单独下载），教务未填写的如实提示，不拿别的课或中文冒充英文。列表页只搜索本机已缓存的本人大纲。
  - 内置培养方案：教务处《2023 / 2024 / 2025 级本科人才培养方案》PDF 离线解析后 brotli q11 压缩打进 APK，共 **168 份**（2023 级 55 份、2024 级 67 份、2025 级 46 份），`.br` 文件合计 **171,417 B**（含 5,574 行课程共享池与索引）。「培养目标 / 毕业要求」压成一句话并标注原 PDF 页码范围，方便回看原件。
- **校内公开网页**：21 个资讯源（`FeedSources.ALL`，其中 10 个标了 `campusOnly` 仅校园网可达），以及 16 个院部官网的公开师资栏目（`FacultySources`）与教师头像。资讯正文与附件本地缓存；带图形验证码的 `download.jsp` 附件只提供「浏览器打开」。评教提交等写操作一律不做。
- **校园地图**：本地矢量化 190 个纯 Polygon（`assets/map/campus.geojson`，保留原 173 个 id 并补回漏拆的 17 块背景 / 道路）叠在 WebP 底图 `base@1x.webp` 上，自绘命中测试。支持本地编辑标注与远端共建同步（远端在 `47.95.12.198:18082/map/api/*`，上传学号走 RSA 公钥信封加密）。没有用任何地图 SDK。
- **图书馆座位与定时抢座**：独立顶层包 `library/` 与远端调度服务。图形验证码由用户手动输入（手机端不带 OCR 模型）。
  - 立即预约：严格按源站实时下发的区域规则执行（本站实测：06:30–23:30 开放、单次 2–5 小时、每天 06:30 只开放预约今天到明天）。
  - 座位分时占用详情：点选任意座位弹出全天比例时间轴与源站 `resvInfo` 实时明细，姓名 / 学号 / 状态 / 主题在源站返回非空时原样展示、源站脱敏置空时如实显示「预约人已隐藏」（仅内存渲染，不写本机缓存、不写日志），可一键填入空闲时段或加入候选。
  - 定时抢座（与立即预约同样遵守门户放号窗口、单次时长与开放时段规则，服务器作为受委托方执行）：支持「组合兜底」（多选未来目标日期 × 多个合规时段，同波内顺序兜底，任一波成功后续全部作废）与「周期重复」（每周几多选 / 每月几号多选，每期各抢一轮并自动滚下一期）。每个未来目标日期自动对齐到它在门户放号窗口内放出那一天的开馆前 1 分钟（06:29）上线，服务器等到放号开放时刻再提交预约；单波内多座位按选择顺序「前者成功后面不再试」，提交结果不确定（`UNCERTAIN`）立即停止防重复预约。
- **页面导航与转场**：根级采用官方 `androidx.navigation:navigation-compose`（`2.8.3`）`NavHost`（三栏主页 + 资讯正文 / 考试详情 / 课程大纲路由），「我的」内部保留 `UserPage` 栈；统一转场库 `ui/motion/EnrTransitions.kt` 提供纸页平推（A）、宣纸淡墨（B）、展卷揭幕（C）与承物子标签（D）四套动效，支持系统「减弱动态效果 / 关闭动画时长」时即时跳切。
  - 远端托管入口 `http://47.95.12.198:18082/api/seat/v1`（内层 RSA-OAEP + AES-256-GCM 信封，另需开启二次授权才上传统一身份凭据用于自动续登）；预约 / 取消座位是用户主动发起的图书馆写操作。
- **校园网（深澜）**：`data/srun/` 直连 `a.syau.edu.cn:8800` 查余额 / 流量、登录与下线。

## 零件构成

| | |
| --- | --- |
| 语言与工具链 | Kotlin 2.0.21、AGP 8.7.3、Gradle 8.11.1、JDK 17 |
| 界面 | Jetpack Compose（BOM 2024.10.01）、Material 3、material-icons-core、Navigation Compose 2.8.3 |
| 最低与目标版本 | minSdk 26、targetSdk 35（compileSdk 35、build-tools 35.0.0） |
| 当前版本 | `0.33.0+m70`／versionCode 780（版本规则 `400 + (mNN - 32) × 10`） |
| 协程与并发 | kotlinx-coroutines 1.9.0 |
| 序列化 | kotlinx-serialization-json 1.7.3 |
| 生命周期 | lifecycle 2.8.7（runtime／viewmodel-compose／runtime-compose） |
| 后台任务 | work-runtime-ktx 2.9.1 |
| 桌面小组件 | Glance AppWidget 1.1.1 |
| 基础库 | core-ktx 1.13.1、activity-compose 1.9.3 |
| 资产解压 | org.brotli:dec 0.1.2（纯 Java，仅用于解培养方案 `.br`） |
| 仅测试依赖（不进 APK） | JUnit 4.13.2、kotlinx-coroutines-test 1.9.0、Robolectric 4.13、Compose ui-test-junit4 |

没有用 Room，本地数据是 SharedPreferences 加 `filesDir/` 下的 JSON 文件（经 `SafeWrite` 临时文件改名原子写入）；凭据与会话用 Android Keystore AES-GCM 加密。没有引依赖注入框架，ViewModel 手工构造；没有引第三方 PDF / 图片库，用系统 `PdfRenderer` 与 `BitmapFactory`。

## 代码树总览

```
app/src/main/java/cn/dkarbon/enroute/
├── MainActivity.kt         启动 Activity（Compose 宿主）
├── EnRouteApp.kt           Application：每日一次静默查更新、遥测初始化、崩溃兜底
├── debug/                  调试广播桥（仅响应显式 adb 广播导出脱敏快照或清内存日志，不常驻、不联网、不写业务数据）
├── data/                   抓取、解析、存储
│   ├── UrpClient.kt / UrpHttp.kt / UrpHomeApi.kt / Academic.kt  教务会话、课表、空闲教室、考试、成绩
│   ├── UrpSyllabusApi.kt / UrpSyllabusAndPlanTree.kt / UrpAcademicInsights.kt  在线大纲、培养课组树与学业细读
│   ├── SessionCrypto.kt / CredentialStore.kt / SessionStore.kt / ReloginPolicy.kt  Keystore 加密与会话续期
│   ├── UpdateCenter.kt / UpdateManifest.kt / UpdateDialogPolicy.kt  应用内更新（多通道、白名单、sha256）
│   ├── curriculum/         培养方案离线资产读取（CurriculumAssets）+ 在线课程大纲本机缓存（SyllabusCacheStore / UrpSyllabusRepository）
│   ├── custom/             自定义课程（本机增删改）
│   ├── map/                地图解析、投影、命中、本地标注、共建同步与信封加密上传
│   ├── feed/               资讯多源抓取（FeedGuard 闸门、FeedParser、正文与附件缓存、质量哨兵）
│   ├── faculty/            16 个院部官网教师公开信息与头像缓存
│   ├── srun/               校园网（深澜）登录、查询与凭据
│   ├── telemetry/          匿名使用统计（白名单字段、队列与延迟上传）
│   └── DebugLog*.kt        调试日志（内存 + 落盘）
├── library/                图书馆座位独立领域包（CAS 认证、门户客户端、解析与规则、预约服务、RemoteSeat 远端托管）
├── ui/
│   ├── EnRouteRoot.kt      三个 Tab：课表 / 资讯 / 我的，二级整页与浮层挂载
│   ├── AppState.kt / TimetableViewModel.kt  全局状态总线与教务状态
│   ├── kit/                墨洗公共零件与 Enr 前缀装饰组件（底栏 InkNavBar、纸纹、虚线框、角标卡、叶鸟图标）
│   ├── theme/              三套主题 token（硬朗农业 HARD / 学院纸本 SCHOLAR / 笺 EDITORIAL）
│   ├── timetable/          课表网格、16 轴卡片与 12 套预设（TtPreset.kt，默认「农事」）、数学图形背景、历年课表
│   ├── academic/           考试（时间轴与详情）、成绩
│   ├── insights/           成绩细读、全校开课、培养完成情况面板
│   ├── curriculum/         培养方案（CurriculumScreen）、大纲缓存列表（SyllabusSearchScreen）与大纲详情（SyllabusSheet）
│   ├── home/               首页卡片、课程课表目录、空闲教室、教师列表与详情
│   ├── custom/             自定义课程编辑
│   ├── feed/               资讯列表与频道、编辑式正文详情、附件本地预览 / PDF 预览
│   ├── user/               「我的」案头页、登录页、图书馆选座与定时抢座页、木鱼
│   ├── map/                校园地图（CampusMapScreen）
│   ├── srun/               校园网登录与网费页
│   ├── settings/           设置（预设主题 A/B/C、格线/底纹样张、桌面图标 4 选 1、课表卡片工作台、检查更新）
│   ├── ledger/             学业账本零件与入口
│   ├── auth/               登录卡与凭据确认更新弹窗
│   ├── update/             阻塞式下载浮层与安装权限引导
│   ├── about/              关于页（叶鸟入场、超立方体背景、更新卡与 5 张折叠说明卡）
│   ├── debug/              调试页
│   ├── common/ / icons/    公共工具、数学图形与自绘图标
│   └── widget/             木鱼交互组件
└── widget/TodayWidget.kt   Glance 桌面小组件（桌面名称「青途 · 课表」）
```

桌面图标是「叶饰·鸟形」4 款配色（默认 V16 暖纸陶红，另有苍绿月白、暖纸竹青、松针陶红），通过 4 个 `activity-alias` 切换。

## 构建

需要 JDK 17 与 Android SDK 35。在 `local.properties`（不入库）中配置：

```
sdk.dir=...
ENROUTE_STORE_FILE=...
ENROUTE_STORE_PASSWORD=...
ENROUTE_KEY_ALIAS=...
ENROUTE_KEY_PASSWORD=...
CMAP_API_KEY=...
```

常用入口（Windows 批处理，构建日志均为 UTF-8，末尾同时出现 `BUILD SUCCESSFUL` 与 `EXIT=0` 才算成功）：

| 命令 | 作用 |
| --- | --- |
| `python tools/release/preflight.py` | 秒级静态预检（语法残留、R 资源引用、import 残留、versionCode 公式、Gradle 进程锁、非 kit 手写装饰几何） |
| `compile-check.bat` | 只编译 Kotlin，不打包 |
| `cmd.exe /c build-test.bat` | 预检 + JVM 全量单测（含 Robolectric Compose UI 测试）+ 打 debug 包 |
| `build-release.bat` | 预检 + 打正式签名 release 包（缺正式密钥直接报错；内测可用 `:app:assembleInternal` 打 debug 签名的同配置包） |

内置培养方案资产位于 `app/src/main/assets/curriculum/plans/`，用 `noCompress("br")` 原样进包，运行时用 `BrotliInputStream` 在 IO 线程解压。注意 `tools/curriculum/pack.py` 是早期旧格式脚本，已加默认拦截保护，不会再把旧 JSON 或旧大纲写回 `assets/`。

## 规模与包体

截至 2026-12-28（`0.33.0+m70`）：

- Kotlin 主代码 **245 个 `.kt` 文件**（含 `ui/RootRoutes.kt` 与 `ui/motion/EnrTransitions.kt`，预检计数含单测为 366 个）。
- JVM 单测：**1,197 个用例、123 个测试套件**（1 条跳过，0 失败、0 错误，`BUILD SUCCESSFUL / EXIT=0`；含 Robolectric Compose UI 像素与点击测试，Robolectric 仅 `testImplementation` 不进 APK）。
- 正式签名 release 包 `releases/SYAU-enroute-m70.apk`：**4,558,099 B（4.35 MiB）**，SHA-256 `933c1f9be4d1ee6183a65cd11ab56474e88bdde108d870ec5346eae095aedf0f`。
- APK 内体积大头依次是 dex、`res/`、`resources.arsc` 与内置资产；内置资产主要是地图 WebP + GeoJSON（约 0.20 MiB 原始）与培养方案 `.br`（0.17 MiB），课程大纲与验证码模型都不在包里。debug 包未混淆压缩，体积更大。
- `releases/` 在本地留有 m29–m68 等历史包，但 `.gitignore` 忽略 `*.apk`，公开仓库只跟踪 `releases/latest.json` 与说明文件；历史安装包请去 GitHub Releases 下载。

## 仓库目录与「仅本机」文件

公开仓库（GitHub `Starzzb/SYAU-enroute`，SHA-256 object format）跟踪：App 源码与资源、`app/src/main/assets/`、`server/campusmap` 与 `server/telemetry`（均为公开匿名版本，不含私有用户档案服务）、`tools/`（图标源 SVG、数据管线、发版预检与 Robolectric 离线配置脚本）、Gradle wrapper 与 `releases/latest.json`。私有用户档案服务及座位调度器仅在服务器与本机私有目录维护，不进入公开仓库。

为了公开仓库精简与不泄露本地资料，`.gitignore` 把以下目录只留在本机工作区、**不推到 GitHub**：`AGENTS.md`、`docs/`（含 `docs/prototype/` 交互原型与 `docs/_probe/` 探针底稿）、`在途/`（含培养方案结构化源数据与压包脚本）、`server/seat_scheduler/`（图书馆座位远端托管服务源码）。本地工作区的架构说明与本机交互原型见 `docs/项目总览与模块地图.md` 和 `docs/prototype/index.html`（均仅本机，不在 GitHub 仓库内，外部贡献者无需它们即可编译 App）。

## 第三方资源与许可

- 木鱼图形来自 IvanHanloth/wooden-fish，MIT（木鱼界面底部与关于页均有署名）。
- 食物图标来自 Twemoji（jdecked/twemoji），CC-BY 4.0，转成了 16 个 VectorDrawable；IBM Plex Mono（OFL-1.1）打包在 `res/font` 三个字重。
- 「我的」案头题签用 Noto Serif SC Bold 固定字形子集（OFL-1.1，许可全文在 `assets/licenses/NotoSerifSC-OFL.txt`）；其余正文与标题走系统字体，不打包整套中文字体。
- 项目代码以 MIT 许可发布，见仓库根目录 `LICENSE`；第三方组件与素材遵循各自许可证（关于页「免责与许可」已列出）。

> 个人非官方项目，与沈阳农业大学及其任何部门无关。教务与校内接口只读使用，面向他人分发需学校授权。数据以教务系统与学院通知原文为准。
