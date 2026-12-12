# Light Chase 场地绘制界面重绘设计规范（Darkroom Drafting Slate · 暗室测绘台）

> 分支：`experiment/redraw-setup-screen`（基于 `origin/main` 最新提交 `b8a6d47`）

---

## 一、美术方向与设计原则

**一句话美术方向**：**「暗室测绘台（Darkroom Drafting Slate）」**——以深炭青石板为全屏画布，辅以程序化微粒纸纹、随动渐隐测绘网格与精准十字准星，用暖琥珀金（边界）、朱砂珊瑚（墙体）与海群青（双人核验）建立互不混淆的三重语义系统，并将所有状态变化约束为受阻尼驱动的连续过渡。

### 三条核心设计原则

1. **克制的三色语义契约（Three-Ink Semantic Discipline）**  
   画布、网格与辅助框架全部退居低饱和冷炭灰；唯有「边界（暖琥珀 `#E5AC38`）」「墙体（朱砂珊瑚 `#E06957`）」「双人核验（海群青 `#59A8EB`）」携带明确色相，且每种语义色绑定专属几何编码（边界带闭合顶点标与微透室内容积填充、墙体带实心圆形节点与外框剪裁虚影、核验带双人刻度灯），色觉差异或户外强光下均可瞬间分辨。
2. **零硬切与阻尼物理手感（Zero Hard-Cuts, Damped Motion）**  
   禁止任何元素的闪现、闪灭、硬切换字、瞬间变色或镜头跳变。卡片与按钮通过 `淡入淡出 + 14px 纵向微移` 进退场；文案替换严格经过「淡出 → 隐身替换 → 淡入」；长按蓄力提供严格裁切至圆角的左向右蓄水填充、完成白洗脉冲与松手回落；删墙与弃笔具备原地消融动画；镜头变焦统一使用 `0.28s smoothstep` 双轴插值；网格在缩放倍率切换时先淡出奇数子网格线，消除跳格闪烁。
3. **画布主导的边缘仪表带（Canvas-First Edge Telemetry）**  
   `1280×720` 全屏即测绘桌面（`ExtendViewport` 横向等比延展）。顶部仅在左上放置「阶段灯塔 + 动态比例尺」，右上放置「双人核验仪（避让顶部 `LEAVE ROOM` 区域）」；双手横屏拇指热区放置「左下测绘坞」与「右下核验/删墙主控板」，中央超过 76% 的区域完整留给走位采样、点触落笔与双指平移缩放。

---

## 二、布局方案（1280×720 基准，ExtendViewport 自适应横屏）

- **全屏画布层**：`0..worldW × 0..720`，四角 `20px` 内缩 `22px` 测绘直角标。
- **左上 Phase Beacon（阶段灯塔）**：`x = 40, top = 28, w = 656, h = 84`（y-up `y = 608..692`），内含 3 步进度胶囊（`01 BOUNDARY` — `02 WALLS` — `03 READY`）、角色标识与实时单行引导文案。
- **左上动态比例尺**：`x = 44, top = 126`，随 `gridStepMm()` 实时绘制长度标尺与 `1M GRID / 2M GRID` 文本。
- **右上 Sync Tally Chip（核验仪）**：`top = 40, w = 232, h = 56`，有房间时右缘锚定 `worldW - 332`（与右侧 `LEAVE ROOM` `worldW - 312..worldW - 72` 保持 `20px` 安全间距）；本地调试时右缘锚定 `worldW - 40`。
- **右上 AR 相机缩略图（`CameraPreview`）**：仅在真机 AR 建图且非手动回退时出现，位于 `LEAVE ROOM` 正下方（`right = worldW - 40, top = 112`, 宽 `min(180, worldW * 0.20)`, 4:3），采用同色系暗色石板衬底与 `HAIRLINE` 描边，且 `isHudHit()` 屏蔽其区域误触落笔。
- **左下 Drafting Dock（测绘坞）**：`bottom = 32, h = 76`：
  - 常态（边界/总览）：`Slot 0` 边界胶囊 `x = 40, w = 268`；`Slot 1` 墙体胶囊 `x = 324, w = 220`。
  - 放墙中（`wallModeT: 0 → 1`）：`Slot 0` 平滑缩窄为回退胶囊 `x = 40, w = 192`；`Slot 3` 中止墙体胶囊淡入 `x = 246, w = 208`；`Slot 1` 平滑右移为保存墙体胶囊 `x = 468, w = 220`。
- **右下 Confirm / Delete Pod（核验/删墙同位主控板）**：`x = worldW - 40 - 264, bottom = 32, w = 264, h = 76`。

```text
+------------------------------------------------------------------------------------------------------+
| ⌜                                                                                                  ⌝ |
|  [ 01 BOUNDARY ]--[ 02 WALLS ]--[ 03 READY ]   [YOU DRAW]       [ SYNC  (o) (o)  1 / 2 ]  [LEAVE]   |
|  | HOLD DRAW BOUNDARY TO BEGIN                          |                                            |
|  |---- 1M GRID ----|                                                                                 |
|                                                                                                      |
|                                                                                                      |
|                                     全屏暗室测绘画布（可单指拖动 / 双指缩放）                            |
|                                  · 暖琥珀闭合边界 + 6.5% 室内容积微透底色                                |
|                                  · 朱砂珊瑚内墙折线 + 实心端点                                          |
|                                  · 起始软闭合靶环（靠近时琥珀渐变为翠绿）                                |
|                                                                                                      |
|                                                                                                      |
|  [  DRAW BOUNDARY  ]  [  ADD WALL  ]                                           [  CONFIRM RING  ]    |
|  (放墙态平滑变形为: [ <- STEP BACK ] [ x CANCEL WALL ] [ SAVE WALL ])             (选中态同位变为 DELETE) |
| ⌞                                                                                                  ⌟ |
+------------------------------------------------------------------------------------------------------+
  40px                                 1280px (ExtendViewport 宽屏自适应)                          40px
```

---

## 三、色板与字体规范

### 色板（0~1 浮点 RGB）

| 语义变量 | 浮点 RGB | Hex | 语义说明 |
|---|---|---|---|
| `SLATE_BG` | `(0.114, 0.125, 0.149)` | `#1D2026` | 全屏测绘石板底色 |
| `SLATE_SURFACE` | `(0.149, 0.165, 0.196)` | `#262A32` | HUD 胶囊与灯塔卡片底板（α=0.94） |
| `SLATE_ELEVATED` | `(0.196, 0.216, 0.255)` | `#323741` | 未激活步骤胶囊、未点亮核验灯槽 |
| `GRID_MINOR` | `(0.165, 0.180, 0.212)` | `#2A2E36` | 1 米次网格线（1px） |
| `GRID_MAJOR` | `(0.235, 0.259, 0.302)` | `#3C424D` | 5 米主网格线（2px）与比例尺刻度 |
| `HAIRLINE` | `(0.290, 0.318, 0.369)` | `#4A515E` | 1.5px 卡片描边、四角测绘标、原点十字 |
| `TEXT_PRIMARY` | `(0.925, 0.941, 0.957)` | `#ECF0F4` | 主按钮文字、高亮引导语、边界/墙体节点外环 |
| `TEXT_MUTED` | `(0.580, 0.620, 0.682)` | `#949EAE` | 次级标签、比例尺文字、未激活步骤名 |
| `BOUNDARY_INK` | `(0.898, 0.675, 0.220)` | `#E5AC38` | 边界主线（7px 圆角连接）、边界按钮边框、闭合角点 |
| `BOUNDARY_FILL` | `(0.898, 0.675, 0.220)` | `#E5AC38` | 已落定房间内部微透填充（α=0.065） |
| `BOUNDARY_CLOSE` | `(0.322, 0.812, 0.569)` | `#52CF91` | 笔接近起点可闭合靶环 & `FINISH RING` 提示色 |
| `WALL_INK` | `(0.878, 0.412, 0.341)` | `#E06957` | 内墙线（6px 圆角连接）、墙体节点、墙体按钮描边 |
| `WALL_SELECTED` | `(0.961, 0.969, 0.980)` | `#F5F7FA` | 整笔选中后墙体核心亮白线（8.2px + 珊瑚光晕） |
| `CONFIRM_BLUE` | `(0.145, 0.345, 0.549)` | `#25588C` | 右下核验主控板底色 |
| `CONFIRM_GLOW` | `(0.349, 0.659, 0.922)` | `#59A8EB` | 核验灯点亮色、核验板边框与进度条 |
| `DELETE_RED` | `(0.690, 0.224, 0.216)` | `#B03937` | 选中墙体时同位删除底色 |
| `DELETE_GLOW` | `(0.941, 0.420, 0.388)` | `#F06B63` | 删除边框、中止墙体边框与消融渐变色 |
| `PREVIEW_GHOST` | `(0.760, 0.810, 0.880)` | `#C2CFDF` | 对端玩家实时绘制轨迹幽灵线（α=0.42） |

### 字体与层级（`NunitoSans-SemiBold.ttf`，SIL OFL 1.1）

| 层级 | `UiFonts` 槽位 | 像素字号 | 字距 Tracking | 用途 |
|---|---|---|---|---|
| 卡片正文 / 按钮标签 | `fonts.mono` | `19px` | `0.4 ~ 1.0px` | 胶囊按钮标签、步骤名、引导语、`SYNC` 计数、比例尺 |
| 次级强调（匹配复用） | `fonts.displaySmall` | `30px` | `0.5px` | 保持资源同源；setup 界面以克制 `19px` + 矢量图标保证高信息密度与零截断 |

---

## 四、可交互组件规格

| 组件 | 形状与尺寸 | 圆角 / 描边 | 静止态 | 交互 / 禁用 / 完成态 |
|---|---|---|---|---|
| **Boundary 胶囊 (`Slot 0`)** | 宽 `268→192px` × 高 `76px` | 圆角 `16px`，描边 `2px` | `SLATE_SURFACE` 底 + `BOUNDARY_INK` 边框 + 多边形矢量图标 | 长按 900ms 左向右严格圆角裁切填充；靠近起点时边框与靶环同步转为 `BOUNDARY_CLOSE`；放墙态缩窄并切换为左向回退图标 `STEP BACK`（按下洗白，松手回退一点） |
| **Cancel Wall 胶囊 (`Slot 3`)** | 宽 `208px` × 高 `76px` | 圆角 `16px`，描边 `2px` | 仅放墙态淡入：`SLATE_SURFACE` + `DELETE_GLOW` 边框 + `×` 图标 | 长按 450ms 左向右填充，触发后当前草稿折线原地淡出并退出放墙态 |
| **Wall 胶囊 (`Slot 1`)** | 宽 `220px` × 高 `76px` | 圆角 `16px`，描边 `2px` | 边界存在后淡入：`SLATE_SURFACE` + `WALL_INK` 边框 + 折线节点图标 | 长按 900ms 进入放墙或保存整笔折线（自动裁剪至边界内）；放墙态横向滑移至 `x=468` |
| **Confirm / Delete 主控板 (`Slot 2`)** | 宽 `264px` × 高 `76px` | 圆角 `16px`，描边 `2px` | 不可用时 `alpha→0` 彻底淡出；可用时 `CONFIRM_BLUE` + `✓` 图标 | 长按 900ms 填充并在完成时触发白蓝脉冲；选中整笔墙体时在**同一坐标**平滑混合为 `DELETE_RED` + 删墙斜杠图标 `DELETE (n)` |
| **Sync Tally Chip** | 宽 `232px` × 高 `56px` | 圆角 `14px`，描边 `1.5px` | `SLATE_SURFACE` 底 + 2 枚 `r=8.5px` 凹槽灯 + `0 / 2` | 每次确认时对应圆灯平滑放大填充 `CONFIRM_GLOW` 并向外扩散一圈光环脉冲，数字经 `TextFade` 交叉淡化 |

---

## 五、动效系统规格表

| 变化类型 | 动画手段 | 时长 / 系数 | 缓动方式 |
|---|---|---|---|
| **元素出现** | `alpha 0→1` + 纵向滑入 `14px`（底部）/`10px`（顶部） | `~0.25s`（`speed=6.5~7.5`） | 指数逼近 `UiAnim.approach` |
| **元素消失** | `alpha 1→0` + 反向位移；删墙进入 `dyingWalls` 线宽收缩淡出；弃笔进入 `fadingWallDraft` 淡出 | `0.22s ~ 0.24s` | 线性衰减 / 指数逼近 |
| **文字替换** | `FieldSlot` / `TextFade`：旧文淡出至 `0` → 隐身替换字符串 → 新文淡入 | 淡出 `0.14~0.15s`，淡入 `0.22~0.30s` | 线性淡出 + `UiAnim.approach` 淡入 |
| **状态迁移** | 放墙态坞栏宽度/X 位移 `wallModeT`；确认/删墙双色切换 `deleteModeT`；灯塔步进高亮 `stepGlow[0..2]`；边界落定周界光晕 `boundarySettleGlow` | `0.22s ~ 0.75s` | `UiAnim.smooth`（Hermite `3t²-2t³`）/ `sin(πt)` 脉冲 |
| **按下反馈** | 900ms/450ms 左向右严格圆角裁切填充 + 底部 `3.5px` 高亮进水线；完成触发白洗脉冲 `actionFlash`；未满松手 `settle` 回退；`STEP BACK` 按下即洗白 | 蓄力 `900/450ms`；回退 `250ms`；脉冲 `0.30~0.34s` | 线性蓄力 + 指数洗白回落 |
| **镜头移动** | `beginFocus` + `tickFocus` 同时插值缩放比与中心点；手势拖动立即让渡控制权 | `0.28s` | `smoothstep`: `t²(3 - 2t)` |
| **数值变化** | `n / 2` 计数通过 `tallyFade` 交叉淡化 + 对应 `pipFill[i]` 缩放填充 + `pipPulse[i]` 外扩光环；比例尺文字通过 `scaleFade` 交叉淡化 | `~0.30s ~ 0.55s` | 指数逼近 + 扩散衰减 |
| **画布缩放网格** | `oddFade = smooth((stepPx - 28) / 26)`：奇数倍网格线在触发步长翻倍前渐隐归零 | 随手势连续变化 | `UiAnim.smooth` |

---

## 六、六大核心状态全图

### 1. 初始态（NONE / BOUNDARY_DRAWING 待开始）
```text
[ 01* BOUNDARY ]--[ 02 WALLS ]--[ 03 READY ]  [LOCAL]          [ SYNC  ( ) ( )  0 / 2 ]
| HOLD DRAW BOUNDARY TO BEGIN                      |
|---- 1M ----|
                     （空白暗室测绘网格 + 原点十字）
[ o DRAW BOUNDARY ]
```
仅展示左上阶段灯塔与左下琥珀边界按钮；墙体与确认按钮均未出现，视线直接落在唯一的起点。

### 2. 画边界中（boundaryWalking = true）
```text
[ 01* BOUNDARY ]--[ 02 WALLS ]--[ 03 READY ]  [YOU DRAW]       [ SYNC  ( ) ( )  0 / 2 ]
| NEAR START BEACON · HOLD FINISH RING TO SETTLE   |
                     (O)========*         （O 为软闭合靶环，靠近时转为翠绿并预览闭合线）
                     |          |
                     *----------*
[ o FINISH RING ]
```
其余按钮平滑淡出让位；起点生成动态脉冲靶环，笔回到 `1.5m` 内靶环转绿并出现闭合预瞄线，按钮同步交叉淡化为 `FINISH RING`。

### 3. 边界完成（已落定 / 待确认）
```text
[ 01· BOUNDARY ]--[ 02* WALLS ]--[ 03 READY ] [YOU DRAW]       [ SYNC  ( ) ( )  0 / 2 ]
| BOUNDARY SETTLED · HOLD CONFIRM RING OR REDRAW   |
                    ◆============◆        （边界释放琥珀-翠绿落定脉冲，内部铺微透暖底色）
                    |  6.5% tint |
                    ◆============◆
[ o REDRAW FLOOR ]                                                 [ ✓ CONFIRM RING ]
```
闭合后镜头 `0.28s smoothstep` 居中聚焦，边界释放一圈落定脉冲光晕与微透地面底色，右下核验板渐显。重画若中止，自动从 `stashedBoundary` 平滑恢复旧边界与旧墙体。

### 4. 放墙中（wallMode = true，多段折线）
```text
[ 01· BOUNDARY ]--[ 02* WALLS ]--[ 03 READY ] [YOU DRAW]       [ SYNC  (o) ( )  1 / 2 ]
| TAP MORE CORNERS, OR HOLD SAVE WALL              |
                    ◆============◆
                    |  ●----●    |        （实线=边界内保留段；微弱虚影=边界外将被裁剪段）
                    ◆============◆
[ <- STEP BACK ] [ x CANCEL WALL ] [ o-o SAVE WALL ]
```
左下坞栏平滑变形为三连按钮：单点回退（洗白反馈）、中止此笔（450ms 淡出废稿）、保存整笔（900ms 自动裁剪并归为同一 `strokeId`）。

### 5. 选中一整笔墙（selectedWallId != null）
```text
[ 01· BOUNDARY ]--[ 02* WALLS ]--[ 03 READY ] [YOU DRAW]       [ SYNC  (o) ( )  1 / 2 ]
| STROKE SELECTED · TAP AGAIN TO DESELECT OR HOLD DELETE |
                    ◆============◆
                    |  ●====●====●        （整笔所有线段同步平滑亮白 + 珊瑚外发光晕）
                    ◆============◆
[ o REDRAW FLOOR ] [ o-o ADD WALL ]                            [ / DELETE (2) ]
```
轻点任意一段墙即选中整笔所有关联线段，镜头平滑框选整笔；再次点击同一笔即平滑取消；右下确认板同位变形为朱红 `DELETE (n)`，长按整笔消融删除。

### 6. 已确认（READY · 2/2）
```text
[ 01· BOUNDARY ]--[ 02· WALLS ]--[ 03* READY ] [YOU DRAW]      [ SYNC  (o) (o)  2 / 2 ]
| FLOOR LOCKED · 2/2 CONFIRMED                     |
                    ◆============◆
                    |  ●----●----●
                    ◆============◆
```
双灯全亮并扩散确认光环，计数稳定为 `2 / 2`，编辑操作按钮全部平稳退场，地图锁定准备发往对局。

---

## 七、实现映射与 LICENSE-MANIFEST 草案

### 代码改造映射
- **新增 `client-core/.../client/FieldSetupTheme.java`**：集中定义暗室测绘台调色板（0..1 RGB）及 `1280×720` 几何坐标计算函数。
- **新增 `client-core/.../client/FieldSetupHud.java`**：
  - 程序化生成 `128×128` 纸纹贴图与 `64×64` 径向光晕贴图（延迟初始化，兼容无 GL 单元测试）；
  - 实现 `drawCanvasAtmosphere`、`drawSurfaces`、`drawText`、分析式圆角裁切填充 `leftToRightRoundedFill` 与 6 枚矢量几何图标。
- **重构 `client-core/.../client/FieldDemoPage.java`**：
  - 改造 `runSlots`（加入 `wallModeT`、`deleteModeT`、`cancelWallVis`、`stepHudTelemetry` 及所有平滑过渡通道）；
  - 改造 `draw` / `drawSetupFloor` / `drawGrid` / `drawFloor` / `drawWalkedTrail` / `drawWallPoints`（增加奇数倍网格随缩放淡出、`EarClippingTriangulator` 凹多边形微透地面填充、圆滑折角 `smoothLine`、`dyingWalls` 删墙消融、`fadingWallDraft` 弃笔淡出、软闭合脉冲靶环）；
  - 新增 `beginBoundaryRedraw` / 增强 `abandonBoundary`（完整快照与中止恢复旧边界+旧墙体）；
  - 新增 `strokeIdsOf` / `deleteSelectedStroke` / `focusOnStroke` / `abortWallPass`（整笔墙体归组、选中、再点取消、同位整笔删除、中止放墙）；
  - 修复 `commitBoundaryNow` 中 `fitCanvas = true` 覆盖 `focusOnRing` 导致镜头跳变的旧缺陷；
  - 替换 `drawSlots`、`drawSlotWords` 并移除旧圆形按钮/旧硬切 `drawReadySlab`。
- **微调 `client-core/.../client/LightChaseApp.java`**：在 `dispose()` 中调用 `fieldDemo.dispose()` 释放程序化纹理。
- **扩展 `client-core/src/test/.../FieldDemoPageSetupTest.java`**：更新测绘坞命中坐标并新增重画中止恢复、墙体中止/整笔选择取消删除、非硬切状态/镜头/数字过渡等测试。

### LICENSE-MANIFEST 草案

| 资源名 | 来源 URL | 作者 | 许可证 | 是否修改 |
|---|---|---|---|---|
| `NunitoSans-SemiBold.ttf` | https://github.com/Fonthausen/NunitoSans | The Nunito Sans Project Authors | SIL Open Font License 1.1 (`app/src/main/assets/fonts/OFL-NunitoSans.txt`) | 否（项目既有字体） |
| 测绘石板微粒纹理 (`128×128`) | 代码程序化生成（`FieldSetupHud.buildGrainTexture`） | 本项目原创 | 项目自有代码（无外部素材） | — |
| 软闭合/笔尖径向光晕贴图 (`64×64`) | 代码程序化生成（`FieldSetupHud.buildRadialGlowTexture`） | 本项目原创 | 项目自有代码（无外部素材） | — |
| 矢量组件与图标（边界/墙体/回退/取消/核验/删除） | 代码程序化绘制（`FieldSetupHud` + `ShapeKit`） | 本项目原创 | 项目自有代码（无外部素材） | — |

---

## 八、视觉落地风险清单与程序化兜底

1. **风险一：`ShapeRenderer` 多段折线与圆角填充在低端机出现锯齿或接缝漏光**  
   - **成因**：`rectLine` 在折角处为平头矩形，尖角处会有 V 形缺口；普通矩形进度条会戳出胶囊圆角。  
   - **程序化兜底**：已通过 `smoothLine()` 在每个端点补画 `thickness * 0.5f` 实心圆帽消除 V 形缺口；通过 `leftToRightRoundedFill()` 对圆角半径区做 28 份解析弦高切片，确保任意进度 `0..1` 绝不溢出胶囊边界。
2. **风险二：任意多边形（如 L 型、U 型房间）内部微透底色填充溢出边界**  
   - **成因**：简单扇形三角剖分在凹角处会跨越外轮廓形成错误三角形。  
   - **程序化兜底**：在 `drawBoundaryInteriorFill()` 中调用 `EarClippingTriangulator` 对闭合轮廓做耳切法三角剖分并按引用缓存结果，确保任何凹多边形均可严丝合缝填充，且每帧零额外内存分配。
3. **风险三：无网络单机预览 vs 联机房间的 `LEAVE ROOM` 重叠与小屏幕宽屏偏移**  
   - **成因**：联机 `Page.FIELD` 时 `LightChaseApp` 会在右上角绘制 `LEAVE ROOM`，容易与核验计数器冲突；20:9 手机 `ExtendViewport` 会使 `worldW > 1280`。  
   - **程序化兜底**：所有右侧控件全部以 `worldW` 相对右缘定位；`Sync Tally Chip` 在联机态通过 `tallyRightTarget(worldW, true)` 自动左移让出 `LEAVE ROOM` 热区，并由 `FieldSetupHud.drawLeaveRoomBacking()` 为 `LEAVE ROOM` 补齐同风格暗色石板底框；同时 `isHudHit()` 拦截所有 HUD 区域点击，杜绝误落笔。
