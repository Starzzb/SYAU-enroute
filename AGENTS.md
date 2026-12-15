# AGENTS.md

沈阳农业大学「沈农在途」Android App（Kotlin / Jetpack Compose，包名 `cn.dkarbon.enroute`）。

## 先读这些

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

- **需求全改完再编译一次**：中间不编译、不装机、不截图。唯一例外：定位已出现的编译错误。
- 编译 + 单测：`cmd.exe /c build-test.bat`（日志 `build-log.txt` 是 GBK，用
  `docs\_probe\cxcy\convert-log.ps1` 转 UTF-8）。`compile-check.bat` 只编译 Kotlin。
- 成败只看日志末尾：同时有 `BUILD SUCCESSFUL` 与 `EXIT=0` 才算过；**不要**用 `$LASTEXITCODE`。
- Gradle 8.11.1 / JDK 17；**同一时间只允许一个 Gradle 构建**；撞锁先删
  `app/build/intermediates/desugar_graph`，不要 kill 别人的进程。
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

- **看得见的效果先出 HTML 原型**：放 `docs/design/`，单文件自包含、配色取自 token、
  假数据用张三 / 2024000000、Edge 无头截图自查；确认后再写 Compose。
  数据层 / 解析器 / 缓存 / 接口 / 纯文案不用原型。
- **界面提示用设计，不用文字**：可操作性靠形态（折角、露边、渐隐、投影、动效）表达；
  禁「轻点展开」「点击查看」这类说明书文字；按钮动作名不算提示。
- **变更说明写 `docs/` 或 commit message，不写界面**（法律 / 隐私类义务告知除外）。
- 视觉风格（圆角 / 阴影 / 渐变 / 图标库）不再作为硬规则，按具体设计判断。

## 版本与发版

- 版本号**第二位 +0.1**（`0.20.x` → `0.21.0`），`versionCode` 同时 +1（锚点：`400 + (mNN - 32) × 10`）；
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
