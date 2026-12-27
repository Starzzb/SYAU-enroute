# 叶饰·鸟形 桌面图标（V14–V17）实现记录

> 日期：2026-12-26　状态：**已落 App 资源，编译通过，未提交 / 未推送 / 未发版 / 未装机**。

## 1. 形状定稿

四片叶读成一只**向左上飞的小鸟**：左边第一片叶是头，上面点一只眼睛；三片叶是向右上舒展的翅与尾。

- 倾角：**6°**（整体朝左上倾）。10° 眼余量只剩 0.6px，12° 眼睛越界，故取 6°。
- 眼心：**(131, 247)**，眼径 **10**，眼余量 **4.8px**（眼睛完全落在头叶内）。
- 眼睛是**真镂空**（evenOdd 孔路径），不是叠色；单色层 / 主题图标下同样可见。
- 最大半径 **166.0px**（Android 自适应图标安全半径 168）。
- 曲线全部三次贝塞尔 `C`，无 `A` 正圆弧、无矩形、无等宽描边；叶片与根座的负空间（弧脊、缺口）均为真镂空。

形状探索过程：`bird_variant.py`（7 候选）→ `bird_refine.py`（8 候选，含眼余量自检）→ `bird_final.py`（定稿）。
候选板：[bird/candidates.png](candidates.png)、[bird/refine.png](refine.png)。

## 2. 四套配色

| 代号 | 名称 | 底 | 三片叶 | 带眼头叶 | 叶/底 | 根/底 |
|---|---|---|---|---|---|---|
| **V14** | 苍绿月白 | `#223E36` | `#D6ECF0` | `#D6ECF0` | 9.45 | — |
| **V15** | 暖纸竹青 | `#F5F2EB` | `#789262` | `#789262` | 3.09 | — |
| **V16** | 暖纸墨紫·陶土红首 | `#F5F2EB` | `#1D1830` | `#B4553C` | 15.33 | 4.36 |
| **V17** | 松针暖纸·陶土红首 | `#1F4A3D` | `#F5F2EB` | `#E0937A` | 8.92 | 4.10 |

配色依据与 10 案全景见 [colors/README.md](../colors/README.md)。V15 叶/底 3.09:1 刚压 WCAG 1.4.11 的 3:1 线，浅壁纸上偏淡，已在此注明。

## 3. 落地清单

| 文件 | 动作 |
|---|---|
| `app/src/main/res/drawable-nodpi/ic_v14…v17_{fg,mono,preview}.webp` | 新增 12 个（fg/mono 512×512、preview 160×160，无损 WebP） |
| `app/src/main/res/mipmap-anydpi-v26/ic_launcher[_round]_v14…v17.xml` | 新增 8 个自适应图标（含 `monochrome` 层，旧 v01–v13 无此层） |
| `app/src/main/res/values/launcher_icons.xml` | 新增 `ic_bg_v14…v17` 四个底色 |
| `app/src/main/AndroidManifest.xml` | 新增 `Icon14…Icon17` 四个 `activity-alias`（`enabled="false"`） |
| `app/src/main/java/…/ui/settings/LauncherIcon.kt` | `LauncherIcons.ALL` 追加 V14–V17 四项 |
| `docs/prototype/index.html` | 新增 `QT_BIRD_PATHS` + `qingtuBirdSvg()` |
| `docs/prototype/proto.js` | 新增 `BIRD_ICONS` 四项并接入设置页图标网格；`VER_LABEL` 同步到 `0.26.0+m63 · 710` |
| `tools/release/render_svg_icons.py` | 新增 `--bird` 渲染入口（源 SVG → 无损 WebP，Inkscape 直出） |

## 4. 验证

- **preflight 6/6 通过**（含 `R.drawable` / `R.mipmap` 引用核对、versionCode 公式 710）。
- **`compile-check.bat`：BUILD SUCCESSFUL in 1m 35s + EXIT=0**（只编 Kotlin，未打包）。
- **`render_svg_icons.py --bird --verify`：12 个 WebP 差异像素数全为 0**（可由源 SVG 精确复现）。
- 未跑全量单测、未装机、未发版。

## 5. 复现

```
python docs/design/icon-v2/bird_final.py                 # 生成四套终稿 SVG + manifest.json
python tools/release/render_svg_icons.py --bird --apply  # 渲染进 drawable-nodpi
python tools/release/render_svg_icons.py --bird --verify # 只读核验像素一致
```

## 6. 待办

- 真机 TYH601M 验收（设置 → 外观 → 桌面图标切换四枚，看圆角 / 圆形遮罩与 24px 实际观感）。
- 商标近似检索（多片尖叶 + 鸟形易撞飞鸟 / 羽毛 / 火焰 / 竹叶类标志）。
- 上述均未做，等主人决定。
