# 01: 产品阶段与数据目录基线

**Type:** research
**Blocked by:** None
**Status:** ready-for-human

## 要做什么

- 确认项目阶段（P0 个人自用 / P1 受控试用 / P2 正式分发）与分发边界。
- 盘点数据类别：公开资讯、本人教务数据、本地自定义数据、地图标注、日志、遥测。
- 每类记录：产生位置、存储位置、是否离开设备、保留期、删除方式、故障降级。
- 盘点数据源：用途、请求形态、登录需求、证据日期、授权状态、维护优先级。
- 对齐 README 的版本 / 测试数 / 目录 / 资产 / 包体与实际状态。

## 验收标准

- [ ] `docs/产品阶段与支持边界.md` 完成
- [ ] `docs/数据目录与生命周期.md` 完成
- [ ] `docs/数据源运行台账.md` 完成
- [ ] README 基线核对记录完成，差异列出并修正

## Comments

2026-12-15 · 完成待验：

- 新增 `docs/产品阶段与支持边界.md`（P1 受控试用、准入门槛、支持边界、故障预期）。
- 新增 `docs/数据目录与生命周期.md`（本地存储、离设备数据、删除矩阵、备份迁移）。
- 新增 `docs/数据源运行台账.md`（21 个资讯源 + 非资讯数据源）。
- README 规模对齐：56,647 行 / 181 个 .kt；914 用例 / 84 测试类（1 跳过）。
- 发现并修正：`cxcy`（校内竞赛）漏标 `campusOnly`，校外会误报失败。
- 遗留：`FeedRepository.clearAll()` 不清 `feed/img`、`feed/files`，待票 03 统一。

### 回归审查（2026-12-15 续）

- `FeedRepository.clearAll()` 实际只清 `items.json` + `bodies/`（`FeedStore.clear()`）；`FeedViewModel.clearAll()` 当前无 UI 调用点。**结论**：无需改，但 `DataWiper.wipeAll` 补了显式 `FeedImages.clear` / `FeedFiles.clear`（⑤ 整删 `feed/` 已覆盖，显式写一遍防以后改成只删 bodies 时漏掉）。
- `cxcy`（校内竞赛）漏标 `campusOnly` 已修，校外不再误报失败。
- README 版本行仍 `0.20.0+m58 / 660`：与 `app/build.gradle.kts` 一致（本轮不发版，不改版本号），测试数/代码行数已对齐。
