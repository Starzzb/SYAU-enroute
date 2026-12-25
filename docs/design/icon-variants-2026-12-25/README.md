# 青途 EnRoute · R2 在轨图标色彩与透明变体（2026-12-25）

母题：`docs/design/orbit-final/R2.svg`（斜轴爬升，`viewBox 0 0 512 512`，前景半径 ≤168px）。本目录只换颜色 / 透明度，几何路径与 R2 逐字一致。

展示页：`../青途图标-色彩与透明对比变体-2026-12-25.html`（单文件、内联 SVG/CSS、无 JS、无外链）。

## 文件约定

| 文件 | 含义 |
|---|---|
| `<slug>.svg` / `<slug>.png` | 有底变体：512 圆角方形主稿（rx=112）；透明底变体（V03/V04/V07/V08）：**真透明标**，无背景矩形 / 圆，PNG 含 alpha |
| `<slug>-circle.svg` / `<slug>-circle.png` | 有底变体：512 圆形主稿（r=256，前景仍为 R2 原坐标）；透明底变体不烘焙外轮廓，由宿主容器决定圆角 / 圆形 |
| `<slug>-adaptive-circle.svg` / `.png` | 有底变体：Android 圆形启动器遮罩预览（中央 r=170.67 可见区放大到 512，合成预览；非生产 VectorDrawable） |
| `manifest.json` | 13 个变体的角色、色值、来源、对比度账本（26 组）、PNG 导出核验摘要 |

所有 PNG 均为 512×512 RGBA。由 Playwright（Camoufox/Firefox）分别渲染 #000000 与 #FFFFFF 底，再用 `W-B=(1-alpha)*255` 反解 alpha；有底稿圆角外的透明像素属正常形状遮罩。

## 变体索引

| ID | slug | 名称 | 前景 | 底色 | 对比度 | 定位 |
|---|---|---|---|---|---|---|
| V01 | `ink-indigo` | 墨紫原版 | #F5F2EB | #1D1830 | 15.33:1 | 主标基准 / 推荐默认 |
| V02 | `paper-indigo` | 暖纸墨紫 | #1D1830 | #F5F2EB | 15.33:1 | 浅色界面首选 |
| V03 | `transparent-indigo` | 透底墨紫 | #1D1830 | 透明 | 暖纸 15.33 / 夜墨 1.08 | 浅底嵌入 |
| V04 | `transparent-paper` | 透底暖白 | #F5F2EB | 透明 | 夜墨 16.55 / 暖纸 1.00 | 深底嵌入 |
| V05 | `black-white` | 纯黑·白标 | #FFFFFF | #000000 | 21.00:1 | 最高对比对照 |
| V06 | `white-black` | 纯白·黑标 | #000000 | #FFFFFF | 21.00:1 | 浅色最高对照 |
| V07 | `mono-ink` | 单色墨 | #121413 | 透明 | 暖纸 16.55 / 纯白 18.50 | 浅色主题单色层 |
| V08 | `mono-white` | 单色白 | #FFFFFF | 透明 | 夜墨 18.50 / 墨紫底 17.13 | 深色主题单色层 |
| V09 | `pine-paper` | 松针·纸 | #1F4A3D | #F5F2EB | 8.92:1 | 浅色强调备选 |
| V10 | `pine-night-duo` | 松青双色·夜 | 内盘 #8FBFA6 / 轨道 #DDB84D | #151516 | 8.84 / 9.59:1 | 深色强调主推 |
| V11 | `pine-dusk-gradient` | 松青渐变·晨昏 | #8FBFA6→#DDB84D | #151516 | 8.84–9.59:1（5 点取样） | 仅大尺寸装饰 ≥96px |
| V12 | `moss-paper` | 苔青·纸 | #6B7B6E | #F5F2EB | 4.01:1（仅过 3:1） | 低存在感辅助，不作主标 |
| V13 | `ink-outline` | 墨线·描边 | #1D1830 线稿 | #F5F2EB | 色对比 15.33:1，线宽受限 | 仅 ≥96px 线稿 / 装饰 |

## 色值来源

- R2 终稿：`#1D1830` / `#F5F2EB`（`build_orbit_final.py`）。
- `InkTokens Light.ink #121413`、`Light.accent #6B7B6E`：`app/src/main/java/cn/dkarbon/enroute/ui/theme/Theme.kt`。
- `Ledger.Pine #1F4A3D`、`Ledger.PineDark #8FBFA6`、`Ledger.PaperDark #151516`：`EditorialTokens.kt`；`Wheat.n300 #DDB84D`：`HardTokens.kt`；预设名称见 `CustomPalette.kt`。
- 纯黑 `#000000` / 纯白 `#FFFFFF` 仅作用户指定的最高对比对照，非品牌色。

透明底的对比度随承载面改变：详见 `manifest.json` 的 `contrast_ledger` 与展示页对比度账本（共 26 组，17 组 ≥4.5:1，1 组 3–4.5:1，8 组 <3:1 为透明底错配或低端色）。
