# 青途 EnRoute · 不规则曲线图标设计调研（只读）

> 日期：2026-12-26　范围：只读调研，不改 App 源码 / 资源 / 版本号，不构建、不装机、不提交。
> 主题：用户要求重新设计 App 图标——**要有不规则曲线，而不是横平竖直的简单叠加，要有创意**；同时研究「有保护的设计方案」。
> 说明：本文把「有保护」按两种读法都覆盖了：① 已被商标 / 外观设计 / 著作权保护、值得拆解的成熟品牌标记；② 自己设计时如何让图形更容易获得保护、降低撞标风险。本文是设计与检索调研，不构成法律意见。

---

## 0. 先给结论（TL;DR）

1. **问题不在「缺曲线」，而在造型语法仍是「几何拼装」。** 当前终稿 R2 是「圆 + 阶梯缺口 + 同心轨道 + 小行星」的严格几何组合（见 `docs/design/在轨运行图标终稿精修与命名-2026-12-24.html`、`docs/design/青途图标-色彩与透明对比变体-2026-12-25.html`）。要满足新要求，需要换一套生成逻辑：**一条有粗细呼吸、有张力、不可用圆规直尺复现的有机曲线**，而不是给现有几何加装饰弧线。
2. **业界成熟做法分三条路线**：
   - **一笔连续线 / 手写笔触**：Airbnb Bélo（一笔回环，同时读作 A、心、定位针、人）、Nike Swoosh、手写字母标。核心是「少锚点 + 强轮廓 + 可凭记忆画出」。
   - **有机形 + 负空间**：用图底关系（figure-ground）让正形与留白各读出一层意思，如 FedEx 箭头、Toblerone 熊、各种「叶脉 / 道路」双关。
   - **自然纹样抽象**：年轮、等高线、田垄、河湾、叶脉、藤蔓——把农业 / 地理意象压成 1–3 条粗曲线。
3. **教程共识（可执行）**：先 10–20 张拇指草图 → 选 1–3 个方向 → 矢量时锚点放在曲线极值点、手柄尽量水平/垂直、删掉多余节点 → 做光学修正（不是死守网格）→ **16px / 24px / 48px 与真实桌面并排测试** → 2–3 色以内。
4. **一个重要边界**：Material 官方对 **UI 系统图标（24dp 功能图标）** 明确说「不要用 loose organic shapes」，要保持几何一致；但 **App 启动图标是品牌资产**，允许更强的表现力（Apple 2025 新图标规范反而强调「更圆润的角、更粗的线、少尖角」）。所以：**有机曲线只用于启动图标 / 品牌符号，不要扩散成 App 内系统图标风格。**
5. **保护性设计的要点**：图形商标看「显著性 + 近似性」。越通用（一片叶子、一条路、一个齿轮）越难注册、越容易撞形；**「合理的抽象化 + 多层可读性（一个形读出 2–3 个意思）+ 独特比例」** 更容易形成固有显著性。建议「文字商标与图形商标分开申请、组合使用」，申请前做图形近似检索（维也纳分类第 26 类抽象几何、27/28 文字类）。
6. **给本 App 的 6 个原创方向**（详见第 5 节）：**禾脉、年轮·新途、曲流、纸卷、一笔青、芽点**。综合品牌契合、有机程度、小尺寸可读、原创保护空间，推荐顺序：**禾脉 ≈ 年轮·新途 > 曲流 > 纸卷 > 一笔青 > 芽点**。先做 2–3 个方向的视觉草图与 24px 测试，再定稿。

---

## 1. 现状基线（为什么现有图标不满足新要求）

| 项 | 现状 | 依据 |
|---|---|---|
| 应用名 | 青途（`app_name`），英文 EnRoute | `app/src/main/res/values/strings.xml` |
| 当前图标语言 | R2「斜轴爬升」：内圈带阶梯切口的实心圆 + 外圈同心细轨道 + 右上一颗小行星；全部收进半径 168px 安全圆 | `docs/design/在轨运行图标终稿精修与命名-2026-12-24.html` |
| 色彩 | 墨紫 `#1D1830` + 暖纸白 `#F5F2EB`；另有 13 个色彩 / 透明变体（V01–V13） | `docs/design/青途图标-色彩与透明对比变体-2026-12-25.html` |
| 图标资源 | `mipmap-anydpi-v26/ic_launcher_v01…v13.xml` + `ic_launcher_round_v01…v13.xml`，Manifest 默认 `ic_launcher_v01` | `app/src/main/AndroidManifest.xml` |
| 历史提案 | 已有斜切圆、双环交点、极简六案、星空猫猫、字母 E、在轨运行等大量方案 | `docs/design/图标深化-斜切圆与双环交点-2026-12-24.html` 等 |

**判断（推断）**：历史方案几乎都建立在「正圆 / 圆弧 / 直线 / 直角阶梯」上，是「圆规 + 直尺」的美学。用户这次要的不是再换一个圆或再切一刀，而是**引入手、生长、流动的曲线**：曲率连续变化、粗细不均、非对称、无法用几何图元直接拼出来。

---

## 2. 教程与设计方法：一手 / 高质量来源

### 2.1 流程：先草图，后矢量

- 99designs 的 logo 流程：明确品牌 → 调研 / 情绪板 → **草图 10–20 个** → 选 3 个左右 → 矢量 → 多尺寸 / 多背景测试。来源：[99designs · The logo design process](https://en.99designs.fr/blog/tips/logo-design-process-how-professionals-do-it/)、[How to sketch a logo](https://99designs.nl/blog/tips/logo-sketching/)。
- 99designs 的 Illustrator 教程明确：**锚点越少越干净、越易缩放**（「50 个锚点能做的事，15 个就能做」），并要测试 16px 的 favicon 尺寸。来源：[How to create a logo in Illustrator](https://99designs.com.au/blog/design-tutorials/create-a-logo-in-illustrator/)。
- Linearity 的教程同样强调：先用纸笔画草图、实验形状与负空间，再进软件。来源：[How to make a logo design step by step](https://www.linearity.io/blog/how-to-make-a-logo/)。

**对本 App 的含义**：不要在 Compose / SVG 里直接「调参数找形」；先出 20 张低成本拇指草图（可手绘拍照，也可单页 HTML 草图板），只保留 2–3 条最有生命力的曲线。

### 2.2 贝塞尔：让曲线「顺」的具体手法

- 优设《钢笔工具进阶技巧》：节点放在曲线的**最外凸 / 最内凹极值点**；手柄尽量水平或垂直（曲线横走用手平手柄、竖走用垂直手柄）；节点密度要控制，不是越多越顺。来源：[钢笔工具进阶技巧](https://www.uisdc.com/photoshop-pen-tool)。
- 优设《贝塞尔曲线的秘密》：先规划节点位置，再调手柄；减少节点会让曲线更流畅；不是所有曲线都有水平/垂直切线，不要死板追求。来源：[干货！设计师必须掌握的贝塞尔曲线的秘密](https://www.uisdc.com/?p=90408)。
- 连续曲率：普通圆角矩形是直线 + 四分之一圆，只有 G1 相切连续，曲率会突跳；超椭圆 / 回旋曲线可做到 G2 曲率连续。优设《小米 Logo 与连续曲率》给了 G0–G4 的通俗解释与手工近似技巧（手柄平行、长度相近、删多余点、圆角后不要拉伸）。来源：[小米 200 万的 Logo 是如何绘制的](https://www.uisdc.com/xiaomi-logo-design)。
- 更严谨的曲线数学（squircle、clothoid、超椭圆）：[Linebender Wiki · Squircles](https://linebender.org/wiki/curves/squircle/)；中文整理见 [Squircle 超椭圆是什么](https://warpnav.com/squircle-superellipse-explained)。iOS 图标圆角约 22.37%、平滑度约 60% 是连续曲率近似的常见参数。

**对本 App 的含义**：有机 ≠ 随意抖动。真正耐看的「不规则曲线」是**大形自由、局部极其克制**：主曲线 2–4 段三次贝塞尔即可，每段曲率变化有「紧—松—紧」的呼吸；末端可保留一个有意为之的锐收笔（sharp terminal），不要全圆头。

### 2.3 可变宽度笔触：有机感的第一来源

- Adobe 官方：宽度工具（Shift+W）可在路径不同点改变粗细，做出锥形、书法感、自然笔触；宽度点可沿路径移动、可存成 profile。来源：[Create variable-width strokes · Adobe](https://helpx.adobe.com/illustrator/desktop/paint-and-fill/apply-and-edit-strokes/create-variable-width-strokes.html)。

**对本 App 的含义**：等宽描边看起来像「图标」；**从粗到细的呼吸**才像「生长出来的东西」。禾叶、笔触、纸带、河湾都天然带粗细变化。Compose 侧对应的是把描边转成填充轮廓（或 SVG 直接给填充路径），而不是 `strokeWidth` 一条到底。

### 2.4 图底关系与格式塔：让一个形读出多层意思

- Smashing Magazine 的格式塔系列：闭合（closure）、图底（figure-ground）、连续（continuity）等，是标志「少即是多」的心理学基础。来源：[Design Principles: Visual Perception And The Principles Of Gestalt](https://www.smashingmagazine.com/2014/03/design-principles-visual-perception-and-the-principles-of-gestalt/)、[Space And The Figure-Ground Relationship](https://www.smashingmagazine.com/2014/05/design-principles-space-figure-ground-relationship/)。
- 优设《设计师必看的图标设计指南》：图标绘制两大方法——布尔运算与贝塞尔；负空间 / 正负形与隐喻能让图标更耐看。来源：[两万字超强干货！设计师必看的图标设计指南](https://www.uisdc.com/icon-design-guidelines)。

**对本 App 的含义**：一个形最好能读出 **2–3 层**：例如「禾叶 = 路 = 字母 q」；「年轮 = 学期周期 = 出路」。这既提升创意，也提升商标的固有显著性（见第 6 节）。

### 2.5 小尺寸与配色：先看 24px，再看 512px

- 第三方对 18,491 个 App Store / Google Play 图标的统计（2026-10 核对）：**43.1% 只用 2 色、31.6% 用 3 色**；扁平占 67.2%；建议在 16 / 29 / 40 / 60 pt 下检查，并放到真实主屏、灰度模式看。来源：[How to make an app icon · Applore](https://applore.app/blog/how-to-make-an-app-icon)。
- Apple HIG 对界面图标的要求是「可识别且高度精简」，并提醒非对称图标要做视觉居中而非几何居中。来源：[Apple HIG · 图标（中文）](https://developer.apple.com/cn/design/human-interface-guidelines/icons)。
- Apple WWDC25「了解焕然一新的 App 图标」：新网格留白更多、圆角更圆；**避免尖锐边缘和细线，用更圆润的角与更粗的线**，缩小后才保留细节。来源：[WWDC25 Session 220（中文）](https://developer-rno.apple.com/cn/videos/play/wwdc2025/220)。

**对本 App 的含义**：有机曲线如果细而碎，在 24px 会糊成一团。每个方向必须能用**一句话描述成一个粗形**；细节（叶脉、年轮纹理、纸卷折线）只能做「第二眼」的加分项，且必须在 24px 下可删。

### 2.6 趋势：从「极简几何」回摆到「有机、手作、自然」

- LogoLounge 2025 趋势（第 23 年，30,000+ 标志）：**Roundies（圆柔收笔）、Coves（凹弧线）、Crossovers（曲转线 / 缎带）、Bramble（蔓果自然纹样）、Sprinklers（水形）、Hoopty（环宇）** 等，都在描述「自由曲线 + 受控张力」。来源：[LogoLounge 2025 趋势报告（中文编译）](https://www.digitaling.com/articles/1368709.html)。
- 2026 趋势访谈：**有机自然风标记**（更柔和的轮廓、温和曲线）与「非固定身份 / 响应式标志」被列为方向；同时提醒要避免「一片通用的叶子」。来源：[这些标志设计趋势将定义 2026 年](https://blog.bigbigwork.com/archives/202601051)（二手编译，趋势判断仅供参考）。

**对本 App 的含义**：方向是对的，但「通用叶子 / 通用 S 曲线」会撞进新的同质化。必须从**沈农 / 青途自己的故事**里长出曲线，而不是套一个自然风模板。

---

## 3. 成熟案例拆解（都是已受保护的品牌标记）

> 目的：拆「结构方法」，不是抄形。所有品牌名与图形均为其权利人商标。

| 案例 | 曲线结构 | 为什么成立 | 对本 App 的启示 / 风险 |
|---|---|---|---|
| **Airbnb Bélo（2014，DesignStudio）** | 一条连续回环，同时读作字母 A、心形、定位针、举臂的人 | 官方说目标是「a marque anyone could draw」；一条线、无渐变、无细节；可在极小尺寸与任意材质上复现 | 多义 + 可凭记忆画出。风险：回环类标记极多，Airbnb 自己也曾与 Automation Anywhere 的相似标志发生争议；必须做近似检索 |
| **Nike Swoosh（1971）** | 一条由粗到细、先扬后收的钩形曲线 | 一个动作（速度）压成一条曲线，没有第二个零件 | 单曲线也能有极强识别；但 Swoosh 已被反复模仿，钩形要避开 |
| **Mailchimp Freddie（2018 简化）** | 单色吉祥物 + 单一品牌黄 | 一个灵活的角色承担情感，图形系统保持克制 | 吉祥物不适合「在途」这种工具型 App，但「一个固定形 + 一个灵活变量」可借鉴 |
| **Mastercard 双圆（2016 起）** | 两个交叠圆，后期去字标 | 先用调研证明 80%+ 无字识别，再删名字 | 极简几何的识别需要长期投放；个人项目不适合走「极简到没有特征」 |
| **Twitter 小鸟（2012）** | 多个重叠圆构成，要求 16px 可辨 | 圆形网格让曲线像「数字原生」而非手绘 | 说明小尺寸约束会反过来决定大形；也说明圆网格不等于「横平竖直」 |
| **日本家纹** | 圆内单一剪影、强黑白、粗线 | 远看是符号，近看有讲究；单色印刷友好 | 可借鉴「圆内一个有机形」的徽章感；但家纹的对称性太强，与「不规则」相反 |

**来源**：Airbnb Bélo 发布报道 [designboom](https://www.designboom.com/?p=200943/)；Airbnb 官方商标使用规范（Bélo 为其注册商标 / 商业外观）[Airbnb 商标使用准则](https://www.airbnb.com.hk/help/article/3233/)；Airbnb 官方时间线（2014 年 7 月推出 Bélo）[Airbnb Founders](https://www.airbnb.co.in/about/founders)；Mastercard 去字标与调研数据见 [Pentagram 项目页](https://www.pentagram.com/work/mastercard)（本文未逐页抓取，作为线索）；Twitter 小鸟圆网格与 16px 约束见 [优设图标设计指南](https://www.uisdc.com/icon-design-guidelines) 与 [Logo 网格系统编译](https://www.shinerayad.com/news_info.asp?id=5224)（二手）。

**关于「有保护」的一个事实**：Airbnb 官方明确把 **Bélo 标志**列为商标，并在美国及全球注册了商标与商业外观（trade dress）。这说明：一个「简单到能画出来」的有机符号，只要具备显著性和独特比例，完全可以成为强保护资产；反过来，越像通用叶子 / 通用道路，越难保护。

---

## 4. 有机曲线手法库（设计工具箱）

| 手法 | 怎么做 | 气质 | 适合承载的意义 | 小尺寸风险 |
|---|---|---|---|---|
| **一笔连续线（one-line）** | 单条路径不抬笔，回环 / 交叉 / 留开口 | 手写、亲密、有人味 | 起点到终点、回环、字母 | 低（只要线够粗） |
| **可变宽度笔触** | 起笔重、行笔提、收笔尖；或反向「细—粗—细」 | 书法、生长、呼吸 | 禾叶、笔、纸带、河 | 中（过细处会断） |
| **叶形 / 叶脉** | 一片叶的轮廓 + 一条中脉；或只有半片叶的弧 | 自然、青、农业 | 青、禾、生长、校园 | 低—中（容易通用） |
| **年轮 / 生长环** | 2–4 圈非同心、不等距的闭合 / 开口环 | 时间、积累、周期 | 学期、课表节律、成长 | 中（环多会糊） |
| **等高线 / 田垄** | 2–3 条平行的不规则曲线，间距渐变 | 土地、地形、秩序中的自由 | 农业、校园地理、路径 | 中（需粗） |
| **曲流 / 河湾** | 一条 S 形或 Ω 形宽带，近宽远窄 | 流动、旅途、方向 | 途、远方、行程 | 低（一个粗形） |
| **纸带 / 翻页卷曲** | 一条带子自身翻折，用负空间分正反面 | 纸墨、书卷、编辑感 | 资讯、书页、笔记 | 高（折线细） |
| **芽点 / 种子 + 弧** | 一个实心圆点 + 一条从点长出的弧 | 起点、希望、极简 | 出发、目的地、生长 | 极低（但易太简单） |
| **手写字母（q / e / 途）** | 只取字母的一段骨架，用笔触重写 | 签名感、品牌直给 | 青（q）、EnRoute（e） | 中（字母标拥挤） |

---

## 5. 给青途的 6 个原创方向（只做方案调研，未落任何资源）

> 共同前提：全部收进 Android 自适应图标安全区（108dp 画布，中央 66×66dp 为安全区，约相当于 512 画布内半径 168px）；主色只 2 色；每个方向都先用 24px 剪影检验。
> 下面描述的是「生成规则」，不是终稿；具体比例、角度、笔宽需草图阶段迭代。

### 方向 A ·「禾脉」——一片禾叶，叶脉是一条路（最推荐）

- **曲线来源**：禾本科植物的叶片。从右下（根）向左上再向右上甩出一条不对称弧线；**根部最宽、向叶尖渐细**；叶尖回卷成一个小开口环。
- **第二层意思**：叶脉是一条从根走到尖端的路；回卷的小环 + 一粒芽点，远看是手写小写 **q**（青）的碗与尾，也像 EnRoute 的 **e**。
- **构图**：一条主叶弧 + 一个小环 + 一粒圆点，共 3 个形；无任何直线、无直角。
- **配色**：墨紫底 `#1D1830` + 暖纸白 `#F5F2EB`（沿用 R2 的高对比，15.33:1）；或暖纸底 + 松针青（对应 V09「松针·纸」的青色方向）。
- **小尺寸**：24px 只保留「主叶弧 + 点」；环在 48px 以上才出现。16px 仍应看到一条上扬的粗弧。
- **创意点**：把「农业」从常见的麦穗 / 叶子剪影，推进到**叶脉即道路**；「青」是叶，「途」是脉。
- **风险 / 保护**：单叶通用度高；必须靠「回卷环 + 芽点 + 独特粗细比」形成组合显著性。检索时重点看叶子 / 羽毛 / 火焰类曲线标。

### 方向 B ·「年轮·新途」——树轮裂开一道出口

- **曲线来源**：树木年轮。2–3 圈**非同心、不等距**的有机环，线宽有轻微呼吸；最外圈不闭合，而是「松脱」成一条向东北方向渐细的出路，末端一粒点。
- **第二层意思**：年轮 = 时间 / 学期 / 一周又一周的课表；开口 = 从循环里走出去的「途」；整体也像一个带尾的 **Q**。
- **构图**：两个粗环 + 一条尾巴 + 一点；环与环之间留白不等宽，禁止用正圆工具。
- **配色**：暖纸底 + 墨紫（日间）；墨紫底 + 暖白（夜间 / 默认）。也可试松青单色。
- **小尺寸**：24px 保留「外环缺口 + 尾巴 + 点」；内环 48px 以上再出现。16px 可能只剩一个带尾的圆环——需测。
- **创意点**：把「在途」讲成「从周期里长出来」，比轨道 / 行星更有人味，也更贴课表 App 的时间属性。
- **风险 / 保护**：年轮概念被不少环保 / 教育品牌用过；但「开口年轮 + 出路 + 点」的组合较少见。需检索同心环、螺旋、靶心类图形。

### 方向 C ·「曲流」——一条河湾就是一条路

- **曲线来源**：河流曲流 / 田垄。宽带从左下宽口进入，S 形拐两次弯，向右上渐细收束；两条岸线不等距，让弯道一侧更「胖」。
- **第二层意思**：河湾 = 途；绿色 = 青；也像一条从校园走向远方的路。可在弯心留一个极小岛点（种子）。
- **构图**：一条粗带（填充轮廓，不是等宽描边）+ 一个点；如要字母感，可让第一个弯闭合成环读作 Q。
- **配色**：松青 `#1F4D3F`（或现有青色 token）on 暖纸；或暖纸白 on 墨紫。
- **小尺寸**：很好——一个粗 S 形在 16px 也能读出方向；难点是避免像「普通 S / 无限符号 / 道路标」。
- **创意点**：把「途」直接做成地形，而不是画一条公路；农业院校的「田」与「路」合一。
- **风险 / 保护**：S 曲线是最常见的通用形之一；必须靠「不等宽河湾 + 弯心岛点 + 特定比例」形成独特轮廓，单靠 S 很难保护。

### 方向 D ·「纸卷」——一页纸卷成一条路

- **曲线来源**：纸张翻卷。一条纸带从左下起，先卷出一个有厚度的回环（用负空间分出正反面），再舒展成向右上渐细的路。
- **第二层意思**：纸墨 / 阅读 / 资讯；卷起的部分像书页，展开的部分像途。
- **构图**：一条带子 + 一道负空间折线；不要加文字。
- **配色**：暖纸底 + 墨紫线 / 面；折线用底色镂空。可加一点松青作落点。
- **小尺寸**：风险最高——卷曲处需要至少 24px 才看得出「翻卷」；16px 容易变成一团。若选此方向，需准备「小尺寸简化版」。
- **创意点**：最贴「纸墨编辑风」的品牌气质，也最有手作感。
- **风险 / 保护**：丝带 / 卷纸类标志很多（如各类「折纸鸟」「丝带结」）；需要独特卷法。执行难度高。

### 方向 E ·「一笔青」——手写小写 q，尾就是路

- **曲线来源**：软笔 / 钢笔的连笔。一笔写成一个略开口的碗（不是正圆），再拖出一条长长的下伸尾，尾巴向右上弯起、渐细，末端一点。
- **第二层意思**：q = 青（Qīng）；尾 = 途；一笔 = 从起点到终点。
- **构图**：一条连续路径，粗细由 3–5 个宽度点控制；碗的开口刻意不对称。
- **配色**：墨紫 on 暖纸，或暖白 on 墨紫；松青可作强调。
- **小尺寸**：粗笔触版本 24px 可读；要避免像 9 / 6 / 逗号。
- **创意点**：最直接回应「要有创意的不规则曲线」——整枚图标没有一条直线；也最有「人写的」温度，与 AI 同质化形成反差。
- **风险 / 保护**：字母标是红海（Pinterest、Vimeo、Behance 等）；必须让 q 的碗形 + 尾巴比例足够独特。建议与「青途」文字标组合使用，图形单独申请时先做检索。

### 方向 F ·「芽点」——一粒种子，长出一条弧（极简备选）

- **曲线来源**：一条从实心圆点长出的锥形弧，先向上再向右卷成半个环；只有 2 个零件。
- **第二层意思**：种子 / 起点；弧 = 途；半环 = 目的地。
- **配色**：单色即可（墨紫 on 暖纸 / 纸白 on 墨紫 / 松青 on 纸）。
- **小尺寸**：最稳，16px 也能读；适合做 monochrome 主题图标。
- **创意点**：把「起点—路径—终点」压到不能再少。
- **风险 / 保护**：太简单，固有显著性弱，容易与「6」「e」「逗号」混淆；更适合作为主标的**简化版 / 单色版**，而非唯一主标。

### 方向对比

| 方向 | 不规则曲线强度 | 品牌双关 | 24px 可读 | 原创 / 保护空间 | 推荐度 |
|---|---|---|---|---|---|
| A 禾脉 | ★★★★★ | 禾 / 叶脉 / 路 / q | ★★★★ | ★★★★ | **首推** |
| B 年轮·新途 | ★★★★★ | 时间 / 学期 / 出路 / Q | ★★★★ | ★★★★ | **首推** |
| C 曲流 | ★★★★ | 河湾 / 田垄 / 途 | ★★★★★ | ★★★ | 备选 |
| D 纸卷 | ★★★★★ | 纸墨 / 书页 / 路 | ★★ | ★★★ | 有风险 |
| E 一笔青 | ★★★★★ | q / 青 / 途 / 手写 | ★★★★ | ★★★ | 备选 |
| F 芽点 | ★★★ | 种子 / 起点 / 终点 | ★★★★★ | ★★ | 只作简化版 |

### 不建议的方向（避免再走回老路）

- 再画一个正圆 + 阶梯 / 缺口 / 轨道 / 行星（已有 R2 与 v01–v13）。
- 直接画麦穗、校徽、书本、齿轮、定位针的写实剪影——通用、难注册、和校园工具同类化。
- 在几何图标上「贴」一条装饰弧线——曲线必须是**承重结构**，不是装饰。

---

## 6. 「有保护的设计方案」：怎么让新图标更站得住

> 以下为中国法语境下的通用设计 / 检索建议，不构成法律意见；具体注册请咨询代理机构。个人 / 学生项目的实际优先级通常是：**先保证不撞标，再考虑注册**。

### 6.1 显著性是第一关

- 《商标法》（2026 修订）第 17 条：申请注册的商标应当有显著特征、便于识别；仅有本商品通用名称、图形、型号，或仅直接表示质量、原料、功能、用途等特点的，不得注册。第 20 条：不得与他人在同一种或类似商品上已注册 / 在先申请的商标相同或近似。来源：[中华人民共和国商标法（2026 年修订）· CNIPA](https://www.cnipa.gov.cn/art/2026/6/26/art_95_206942.html)；2019 修正版第 8/9/11 条同理：[CNIPA](https://www.cnipa.gov.cn/art/2019/7/31/art_1391_91779.html)。
- 实务解读：图形商标的显著性要求「足以区分来源」，不能是行业通用图案或过于简单常见的几何；**「合理的抽象化 / 创意的具象表达」**——极致简化、几何重构、负空间双关、风格化——更容易被认定有固有显著性。来源：[图形商标注册通过率低？掌握这 3 个设计技巧](https://www.biaozhuang.com/news/1627.html)（行业服务商文章，二手）。

**落到设计上**：

1. **不要只画一片叶子 / 一条路**；要让形同时是「禾叶 + 路 + q」，并给出独特比例（粗细比、回环半径、开口角度）。
2. **不要直接用校徽、校名、校门**；既不独特，也可能涉及学校标识使用问题。
3. **固定一个「品牌色 + 形」的组合**，但别把显著性全押在颜色上——颜色本身较难保护，形才是根本。

### 6.2 近似检索：动笔前 / 定稿前各做一次

- 官方检索入口：中国商标网（CNIPA）商标查询；国际可用 [WIPO Global Brand Database](https://branddb.wipo.int/)；欧盟 [EUIPO eSearch](https://euipo.europa.eu/eSearch/)；美国 [USPTO TESS](https://tmsearch.uspto.gov/)。
- 图形检索依赖 **维也纳分类（Vienna Classification）**：图形要素分 29 个大项、144 个小项、1887 个类项；具象事物在第 1–25 大项，抽象几何在第 26 项，文字在第 27/28 项。来源：[图形商标的查询及展望](https://mp.weixin.qq.com/s?__biz=Mzg2MTE4NjU5Mw==&mid=2247483762&idx=5&sn=218f90c25e16c34e066785f4abb7991e)（从业者文章，二手）；官方分类见 [WIPO Vienna Classification](https://www.wipo.int/classifications/vienna/en/)。
- **检索关键词方向**：叶子 / 叶脉 / 羽毛 / 火焰（第 5 类植物？以分类表为准）、环 / 螺旋 / 年轮 / 同心圆（第 26 类抽象几何）、字母 q / e、道路 / 河流 / 波浪、芽 / 种子。中文、英文、图形编码三路都查；重点看第 9 类（软件 / App）、第 41/42 类（教育 / 软件服务）等实际使用类别。
- **注意**：图形近似判断是「整体观察、综合判断」，不是逐像素比对；但高度相似的轮廓 + 相同颜色 + 同类服务，风险明显升高。

### 6.3 申请策略：文字与图形分开，组合使用

- 行业建议：不要只申请「文字 + 图形」组合商标——组合中任何一部分与在先权利冲突，整个会被驳回；更稳的是 **纯文字商标 + 纯图形商标分别申请**，使用时再自由组合。来源：[图形商标注册通过率低？](https://www.biaozhuang.com/news/1627.html)（二手建议，但符合审查逻辑）。
- 对本 App：若未来注册，至少考虑「青途」文字标 + 新图形标分开；图形要能脱离文字独立识别（这是好图标的基本要求）。

### 6.4 著作权 / 时间戳：先证明「是我画的」

- 图标作为美术作品可受著作权保护；GUI 本身在满足独创性时也可能构成作品（北京知识产权法院案例）。来源：[图形用户界面（GUI）外观设计专利的侵权判定](https://bjzcfy.bjcourt.gov.cn/article/detail/2022/11/id/7040208.shtml)。
- 实操：保留**草图、修改版本、设计说明、日期**；可做著作权登记或可信时间戳存证（商业服务，例如 [联合信任时间戳平台](https://www.ipr.tsa.cn/) 的介绍页 [m.tsa.cn](https://m.tsa.cn/baike/12804.html)；该页面为服务商宣传，证据效力以法院认定为准）。学校 / 个人项目至少保留 Git 历史与带日期的草图文件。

### 6.5 外观设计专利：对「单独图标」保护有限

- CNIPA 明确：GUI 自 2014-05-01 起纳入外观设计保护；**图标是界面的构成要素，外观设计保护的是「产品 + 界面」整体**；如果只想保护某个单独图标的具体图案，实际保护力度有限，**单独图标更适合走商标权**。来源：[申请图形用户界面外观设计专利保护应注意的问题 · CNIPA](https://www.cnipa.gov.cn/art/2014/7/21/art_2651_167284.html)；[GUI 5 问 5 答 · CNIPA](https://www.cnipa.gov.cn/art/2016/11/17/art_2649_166750.html)。
- 2025-12 的《涉及图形用户界面的产品外观设计专利申请指引》允许局部外观设计，但仍要求「以产品为载体、与人机交互有关、形成相对独立的区域」；**纯图案、没有产品载体的图标不属于保护客体**。来源：[CNIPA 申请指引（PDF）](https://www.cnipa.gov.cn/module/download/downfile.jsp?classid=0&showname=%E6%B6%89%E5%8F%8A%E5%9B%BE%E5%BD%A2%E7%94%A8%E6%88%B7%E7%95%8C%E9%9D%A2%E7%9A%84%E4%BA%A7%E5%93%81%E5%A4%96%E8%A7%82%E8%AE%BE%E8%AE%A1%E4%B8%93%E5%88%A9%E7%94%B3%E8%AF%B7%E6%8C%87%E5%BC%95.pdf&filename=6a3bec9b369e411ba9975455319e91c4.pdf)。
- 域外：欧盟注册式外观设计（RCD）自申请日起 5 年，可每 5 年续展，最长 25 年。来源：[EUIPO · Terms of Protection of Registered Community Designs](https://guidelines.euipo.europa.eu/1935303/1950295/trade-mark-guidelines/3-terms-of-protection-of-registered-community-designs)。个人项目一般不必走到这一步。

### 6.6 「防御性」设计清单

- [ ] 主形有 2–3 层可读意义，且**去掉文字仍能认出**。
- [ ] 轮廓可用「一句话 + 三个比例」复述（如「叶根最宽 : 叶尖最细 = 5:1，回环半径 = 叶长 1/4」）。
- [ ] 与现有大牌并排不混淆：Airbnb Bélo、Nike Swoosh、Linear（圆 + 斜切）、Mastercard、Twitter 鸟、各校徽。
- [ ] 不是通用叶 / 通用 S / 通用圆环；有独特开口、缺口、比例或落点。
- [ ] 文字标与图形标分开检索、分开申请；保留草图与时间戳。
- [ ] 不在图标里放校名、校徽、真实校门照片。

---

## 7. Android 技术约束（下一阶段设计时必须满足）

来源：[Android Developers · 自适应图标（中文）](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive)。

| 项 | 要求 |
|---|---|
| 图层尺寸 | 前景、背景、monochrome 图层均为 **108×108 dp** |
| 安全区 | 中央 **66×66 dp** 不会被任何 OEM 遮罩裁掉；**Logo 至少 48×48 dp、不超过 66×66 dp** |
| 外圈 18dp | 四周各 18dp 留给遮罩、视差 / 脉冲效果，不要把关键细节放这里 |
| 图层 | 彩色版需要前景 + 背景两层；主题图标需要单色 **monochrome** 层（Android 13+，API 33） |
| 形状 | 不要自己做圆角 / 圆形遮罩；图层不得自带遮罩或投影 |
| 现有工程 | 图标走 `mipmap-anydpi-v26/ic_launcher_vNN.xml`（`<adaptive-icon>` 的 foreground/background/monochrome）+ `drawable-nodpi/*_exact.webp`；新增图标应沿用同一套资源与命名约定 |
| 渲染链路 | 按 `AGENTS.md`：品牌 Logo / 含负空间镂空的复杂徽标一律用 `tools/release/render_svg_icons.py` 从终稿 SVG 渲染成无损 WebP，**禁止手译 SVG 圆弧或拼 `evenOdd`**；页面文件（`ui/**` 排除 `ui/kit/`）禁止手写 `PathMeasure` / `arcTo` |

**设计检查清单（定稿前）**

- [ ] 512×512 母版、108dp 图层版、48/96/192px 位图版、monochrome 单色版
- [ ] 在圆形、圆角方形、方形（部分厂商）遮罩下都不被裁切
- [ ] 24px / 48px / 192px 三档可读；16px 可辨轮廓
- [ ] 浅色纸底 / 深色墨底 / 纯黑 / 纯白 / 灰度 五种承载
- [ ] 与系统 App 并排放在真实桌面；在 TYH601M 上看一次
- [ ] 与「青途」字标并排时，图形不抢字、字不压图
- [ ] 色值：墨紫 `#1D1830`、暖纸白 `#F5F2EB` 为基准；如用松青，需给出 token 名与对比度（正文 / 图形 ≥ 4.5:1，描边 ≥ 3.0:1）

---

## 8. 建议的下一步（仍不改代码，先等主人拍板）

1. **选方向**：从 A 禾脉 / B 年轮·新途 / C 曲流 / E 一笔青 中选 2–3 个（我建议 A + B 先做）。
2. **草图板**：在 `docs/design/` 出一页自包含 HTML（或 SVG 草图），每个方向给：512 主形、24/48/192px 缩小版、圆形 / 圆角方形遮罩、浅底 / 深底、灰度；用 Playwright 截图自查（按 AGENTS.md：浏览器自动化第一优先级永远是 Playwright）。
3. **记忆测试**：给 5 个人看 5 秒后凭记忆画；能画出「那条弧 + 点」才算成立。
4. **近似检索**：用 CNIPA / WIPO / EUIPO 查「叶子 / 年轮 / 螺旋 / q / 道路」等维也纳分类，确认不撞在先图形。
5. **定稿后再动工程**：SVG 终稿 → `render_svg_icons.py` 出 WebP → 新增 `mipmap-anydpi-v26` 自适应图标与 monochrome → 更新 `AndroidManifest.xml` 的 `android:icon` / `android:roundIcon` → 真机验收。**本轮不升版本、不提交、不推送、不发版。**

---

## 9. 一手来源索引

### 官方 / 规范
- Android 自适应图标（108dp / 66dp 安全区 / monochrome）：https://developer.android.com/develop/ui/compose/system/icon_design_adaptive
- Material 3 · Designing icons（系统图标不要 loose organic shapes；24dp / 20dp live area）：https://m3.material.io/styles/icons/designing-icons
- Apple HIG · 图标（中文）：https://developer.apple.com/cn/design/human-interface-guidelines/icons
- Apple HIG · App icons：https://developer.apple.com/design/human-interface-guidelines/app-icons
- Apple WWDC25 Session 220（新 App 图标网格、圆润角、粗线）：https://developer.apple.com/videos/play/wwdc2025/220/
- 商标法（2026 修订）：https://www.cnipa.gov.cn/art/2026/6/26/art_95_206942.html
- CNIPA · GUI 5 问 5 答：https://www.cnipa.gov.cn/art/2016/11/17/art_2649_166750.html
- CNIPA · 申请 GUI 外观设计专利应注意的问题：https://www.cnipa.gov.cn/art/2014/7/21/art_2651_167284.html
- CNIPA · 2025-12 GUI 外观设计申请指引（PDF）：见第 6.5 节链接
- 北京知识产权法院 · GUI 侵权判定与著作权：https://bjzcfy.bjcourt.gov.cn/article/detail/2022/11/id/7040208.shtml
- WIPO Vienna Classification：https://www.wipo.int/classifications/vienna/en/
- EUIPO · RCD 保护期：https://guidelines.euipo.europa.eu/1935303/1950295/trade-mark-guidelines/3-terms-of-protection-of-registered-community-designs

### 品牌 / 案例
- designboom · Airbnb Bélo 发布与 DesignStudio 引述：https://www.designboom.com/?p=200943/
- Airbnb 官方商标使用准则（Bélo 为商标）：https://www.airbnb.com.hk/help/article/3233/
- Airbnb 官方时间线（2014-07 Bélo）：https://www.airbnb.co.in/about/founders
- Pentagram · Mastercard：https://www.pentagram.com/work/mastercard

### 教程 / 方法
- 99designs · Logo design process：https://en.99designs.fr/blog/tips/logo-design-process-how-professionals-do-it/
- 99designs · Logo sketching：https://99designs.nl/blog/tips/logo-sketching/
- 99designs · Illustrator logo tutorial：https://99designs.com.au/blog/design-tutorials/create-a-logo-in-illustrator/
- Linearity · How to make a logo：https://www.linearity.io/blog/how-to-make-a-logo/
- 优设 · 钢笔工具进阶技巧：https://www.uisdc.com/photoshop-pen-tool
- 优设 · 贝塞尔曲线的秘密：https://www.uisdc.com/?p=90408
- 优设 · 小米 Logo 与连续曲率：https://www.uisdc.com/xiaomi-logo-design
- 优设 · 图标设计指南：https://www.uisdc.com/icon-design-guidelines
- Adobe · 可变宽度笔触：https://helpx.adobe.com/illustrator/desktop/paint-and-fill/apply-and-edit-strokes/create-variable-width-strokes.html
- Smashing Magazine · 格式塔：https://www.smashingmagazine.com/2014/03/design-principles-visual-perception-and-the-principles-of-gestalt/
- Smashing Magazine · 图底关系：https://www.smashingmagazine.com/2014/05/design-principles-space-figure-ground-relationship/
- Linebender Wiki · Squircles：https://linebender.org/wiki/curves/squircle/

### 趋势 / 二手统计（仅作参考）
- LogoLounge 2025 趋势（中文编译）：https://www.digitaling.com/articles/1368709.html
- 2026 标志趋势访谈（中文编译）：https://blog.bigbigwork.com/archives/202601051
- Applore · 18,491 个 App 图标统计：https://applore.app/blog/how-to-make-an-app-icon
- 图形商标注册技巧（服务商文章）：https://www.biaozhuang.com/news/1627.html
- 图形商标查询与维也纳分类（从业者文章）：https://mp.weixin.qq.com/s?__biz=Mzg2MTE4NjU5Mw==&mid=2247483762&idx=5&sn=218f90c25e16c34e066785f4abb7991e

---

*本文只做调研。未改动任何 App 源码、图标资源、版本号或既有文档；未运行构建、未启动浏览器、未装机。*
