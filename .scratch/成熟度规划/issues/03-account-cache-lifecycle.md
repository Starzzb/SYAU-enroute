# 03: 账号与本地数据生命周期

**Type:** task
**Blocked by:** None
**Status:** ready-for-human

## 要做什么

- 明确 URP 登录状态机与验活/续期/失败/重登行为。
- 定义退出登录、清教务缓存、清资讯缓存、清附件缓存、清全部数据的作用范围与确认。
- 换账号隔离/删除原账号派生数据，禁止串号。
- 建立 `items.json`、`BodyPayload`、Prefs、地图数据的版本迁移矩阵与失败回滚。
- 检查 Auto Backup / device transfer 的凭据与用户数据排除项。

## 验收标准

- [ ] 模拟过期、断网、续期成功/失败，缓存保留策略符合定义
- [ ] 账号 A 退出后账号 B 登录看不到 A 的数据
- [ ] 迁移失败可恢复；删除后磁盘与状态均无目标数据

## Comments

2026-12-15 · 完成待验：

- 新增 `AccountFingerprint`（账号 SHA-256 前 16 hex，不可逆，不存明文学号）+ Prefs `acct_fp` + 单测 4 条。
- `login()` 成功：检测换账号（指纹不同）→ 清课表文件、历年课表、已排提醒；同一账号重登保留旧课表直到新抓成功。
- `clearTimetable()`：改为整份教务缓存作废（含身份/学分/成绩统计）+ 清历年课表 + 清账号指纹 + 清界面身份/成绩。
- Auto Backup / 设备迁移规则：`res/xml/backup_rules.xml` + `data_extraction_rules.xml`，`AndroidManifest` 已引用；排除会话/凭据 prefs、资讯/教师/日志/遥测/更新包/教务缓存，只迁移课表/自定义课程/历年课表/地图标注。
- `DataWiper.wipeAll` 显式调用 `FeedImages.clear` / `FeedFiles.clear`（回归审查补）。
- 模拟验收：JVM 单测覆盖指纹；换号清理与备份规则需真机/系统备份复验（ready-for-human）。
