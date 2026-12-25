# 沈农在途 · SYAU En Route

沈阳农业大学学生用的 Android 应用

课表、空闲教室、考试、成绩、培养方案、课程大纲、校园地图、图书馆座位、校内资讯都在一个 App 里。

界面是墨洗纸本语汇：纸面底色、墨色层次、细线分隔；提供硬朗农业、学院纸本、笺三套预设主题，各自分明暗两档，外观设置里直接选，不再取色。

## 交互原型

[`docs/prototype/index.html`](docs/prototype/index.html) 是全功能可交互手机原型：课表、资讯、我的三个标签页，全部子页、浮层、弹窗与主要交互都能直接点按，三套预设主题可即时切换。纯假数据、不联网、无需构建，浏览器直接打开即可。它只记录仓库最新提交的界面效果；每次改前端必须同步更新，往期设计归档在同目录 `archive/`。约定见 [`docs/prototype/README.md`](docs/prototype/README.md)。

## 下载

|                                 |                                                         |
| ------------------------------- | ------------------------------------------------------- |
| 最新版（Release 直达）             | https://github.com/Starzzb/SYAU-enroute/releases/latest  |
| 全部版本（含历史包与发版说明）       | https://github.com/Starzzb/SYAU-enroute/releases         |

Android 8.0（API 26）及以上。安装包用同一张 release 证书签名，覆盖安装即可升级，不会清掉课表、地图标注与已保存的登录凭据。

App 内的「检查更新」读的是仓库里的 `releases/latest.json`，因此每一版都要把 `versionCode` 与 APK 的 `sha256`、字节数写进这份清单，它和 Release 上的资产必须对得上。

> **新接手（人或 Agent）先看**：[docs/项目总览与模块地图.md](docs/项目总览与模块地图.md)（总体架构图、模块表、数据流与生命周期图、5 分钟上手指南）。

## 零件构成

|         |                                                                    |
| ------- | ------------------------------------------------------------------ |
| 语言与工具链  | Kotlin 2.0.21、AGP 8.7.3、Gradle 8.11.1、JDK 17                       |
| 界面      | Jetpack Compose（BOM 2024.10.01）、Material 3、material-icons-core |
| 最低与目标版本 | minSdk 26、targetSdk 35                                             |
| 版本      | `0.23.0+m61`／versionCode 690（源码与本地验证包；公开发布已撤回，更新口为 m60） |
| 协程与并发   | kotlinx-coroutines 1.9.0                                           |
| 序列化     | kotlinx-serialization-json 1.7.3                                   |
| 生命周期    | lifecycle 2.8.7（runtime／viewmodel-compose／runtime-compose）         |
| 后台任务    | work-runtime-ktx 2.9.1                                             |
| 桌面小组件   | Glance AppWidget 1.1.1                                             |
| 基础库     | core-ktx 1.13.1、activity-compose 1.9.3                             |

没有用 Room，本地数据是 SharedPreferences 加 JSON 文件。没有引依赖注入框架，ViewModel 手工构造。地图没有用任何地图 SDK，只是一张底图叠上 GeoJSON 矢量层和自绘的命中测试。

## 代码树总览

```
app/src/main/java/cn/dkarbon/enroute/
├── MainActivity.kt         启动入口
├── EnRouteApp.kt           Application：全局状态与启动初始化
├── data/                   抓取、解析、存储
│   ├── UrpClient.kt        教务登录与会话
│   ├── UrpHomeApi.kt       课表 / 空闲教室 / 教师 / 历年课表
│   ├── Academic.kt         考试与成绩
│   ├── SessionCrypto.kt    Keystore 密钥与 AES-GCM 加解密
│   ├── curriculum/         培养方案与课程大纲（读内置资产）
│   ├── custom/             自定义课程（本机）
│   ├── map/                地图解析、投影、命中、标注
│   ├── feed/               资讯多源抓取与正文缓存
│   ├── faculty/            学院官网教师公开信息
│   ├── srun/               校园网（深澜）登录材料与凭据
│   ├── telemetry/          启动与崩溃上报
│   └── DebugLog*.kt        调试日志（内存 + 落盘）
├── ui/
│   ├── EnRouteRoot.kt      三个 Tab：课表 / 资讯 / 我的，细节换页与浮层也在这里
│   ├── kit/                墨洗零件：底栏、压印、纸纹、加载、详情骨架
│   ├── theme/              墨洗一套 token（InkTokenSet 明暗两档）
│   ├── timetable/          课表网格与卡片
│   ├── academic/           考试、成绩
│   ├── curriculum/         培养方案、课程大纲
│   ├── map/                校园地图
│   ├── feed/               资讯三层漏斗
│   ├── user/               我的
│   ├── update/             阻塞式更新浮层
│   ├── auth/               登录卡
│   ├── home/               首页卡片、空闲教室、教师详情
│   ├── ledger/             学业账本零件与入口
│   ├── srun/               校园网（深澜）登录与网费
│   ├── common/             数学图形背景、滚动记忆等公共件
│   ├── icons/              自绘图标（core 里没有的几个）
│   ├── debug/              调试页
│   ├── about/              关于
│   └── settings/           设置（含取色与更新）
└── widget/TodayWidget.kt   Glance 桌面小组件
```

## 数据来源

三类。第一类是学校教务系统，通过网页表单登录后读页面；第二类是教务处和学院发的 PDF，离线解析成 JSON 打进安装包，不需要网络；第三类是校内各站点的公开页面，按源抓取并缓存正文。

培养方案的资产是 2023 到 2025 三个年级共 168 份，课程大纲是 14 份学院册共 2066 门课——覆盖 13 个学院加马克思主义学院、体育教学部、外语教学部；继续教育学院与国际教育学院没有全日制本科课程，不在此列。地图是校园规划示意图矢量化出来的 90 个多边形，目前精力的妥协方案。

## 规模

Kotlin 主代码与单测的最终数量以构建报告为准：2026-12-25 17:09 全量 `build-test.bat` 单测为 **1,150 个用例、110 个测试套件**（1 条既有跳过，0 失败、0 错误，`BUILD SUCCESSFUL / EXIT=0`）。其中 `EnrKitComponentTest` 使用 Robolectric（仅 `testImplementation`，不进 APK）在本机 JVM 直接渲染组件像素 PNG 与模拟点击，不依赖 adb 与手机；装饰公共组件统一在 `ui/kit/Ornament.kt` 与 `ui/kit/Shadows.kt`（`Enr` 前缀），约定见 `AGENTS.md` 与 `docs/规划-前端复现组件库与防返工约定-2026-12-25.md`。未发版的 release 验证包 8.24 MiB（8,642,651 B，SHA-256 `A0EF8941D9DA1F232ECF0ECD195E70930677539CD937E00BDF7782875A1E2C94`）；APK 内压缩后条目分布：内置业务资产约 4.38 MiB、dex 约 2.39 MiB、res 约 0.73 MiB、resources.arsc 约 0.54 MiB、其它约 0.05 MiB。手机端已不再携带验证码模型，改手动输入；它保留 m61 的版本号用于覆盖安装验证，但只在本机安装，不是公开发布包。设置与「我的」已改为紧凑纸页工具带：外观直接选预设主题（硬朗农业 / 学院纸本 / 笺）即时生效并持久化，格线/底纹改动即见样张与自绘滑杆，开关统一为小墨扣，更多菜单为实纸浮层；「我的」把常用功能做成醒目按钮、其余收进「其它」；自动续期策略与真机拒绝边界见 `docs/实现-纸页目录、实纸更多浮层与续期诊断-2026-12-23.md`。更早一轮统一凭据确认更新、按需刷新与账页式标签见 `docs/实现-凭据确认更新、刷新策略与统一标签-2026-12-22.md`。

资产是体积第一大头（`curriculum/packed_meta.json` 记录：大纲 2066 门 4,185,043 B、培养方案 168 份 171,417 B，数据资产 4,356,460 B，加上元数据 1,071 B 共 4,357,531 B），2026-11-21 做过一轮瘦身：大纲「简介」只留中文，培养方案「培养目标/毕业要求」压成一句话并标原 PDF 页码，资产 4.87 → 4.35 MB，APK 省 505 KB（见 `docs/设计-资产瘦身-m38.md`）。m39 给大纲索引补了 `pages` 页码范围（+6,872 B）。m61 曾因新增离线验证码 float32 权重 1,932,380 B、22 张预渲染小组件 PNG 与关联实现，release 由约 8.25 MB 增至 12.64 MB；该版公开发布已撤回。随后未发版的工作树将 22 张霜青图改 WebP（原始合计 156,990 B），并最终按用户要求把 Android 的离线 OCR 模型、识别器和自动换图重试全部移除，改手输验证码；之后纸页目录、预设主题与续期诊断代码小幅增加体积，当前 release 验证包约 8.24 MiB，比 m61 少约 4.01 MB，仅比 m60 多约 0.39 MB。详见 `docs/实现-手动验证码与可选续登-2026-12-22.md` 与 `docs/实现-纸页目录、实纸更多浮层与续期诊断-2026-12-23.md`。图书馆座位远端调度服务的源码、独立保留的 q8 权重、测试与部署脚本位于 `server/seat_scheduler/`；其 Python 依赖、私钥与主密钥只部署在服务器，不进入安装包。远端服务已部署最新版，显式勾选二次授权时才接收统一身份凭据以续登；公开 App 更新口仍为 m60，本轮未发布新版。debug 包没裁剪，体积更大。

## 第三方资源

木鱼图形来自 IvanHanloth/wooden-fish，MIT。食物图标来自 Twemoji，CC-BY 4.0，转成了 VectorDrawable。等宽数字用 IBM Plex Mono（OFL），已随包打进 res/font 三个字重；正文与标题走系统字体，不再打包整套中文字体。

「我的」案头页的题签用 Noto Serif SC Bold 的固定字形子集（OFL，许可全文随包放在 `assets/licenses/NotoSerifSC-OFL.txt`），其余正文与标题走系统字体。

项目本身以 MIT 许可发布，见仓库根目录的 `LICENSE`。
