# FIELD PLAN · 场地绘制

在深蓝测绘图上，用琥珀色方角圈定房间、青色圆点串起墙体、薄荷绿标记双人确认。

1. **先看图，再找工具。** 首次进入用悬浮的轴测房间说明目标。开始后示意图退场，整个视口都能平移、缩放。
2. **形状和颜色一起表达状态。** 轮廓用方钉，墙用圆铆点，选中时整笔加粗变白。只有可提交时才出现带对勾的确认键。
3. **手指有固定落点。** 同一个角负责添加、保存和删除墙。点选时镜头留在原处，方便原位再点一次。上下栏分别讲当前阶段和下一步。

## 布局与操作

按 1280 × 720、左上原点标注。ExtendViewport 等比扩展，工具靠左右边，阶段条居中，底部文字与计数贴下边。图形和输入都用同一套视口坐标。

```text
40                 397              587             777                 1240
| FIELD PLAN         1 Boundary  ---  2 Walls    ---  3 Ready    Leave room |   0–80
| [left tool]                                                [right tool] |  94–184
|                            room / trail                                 |
|               drag to pan           pinch to zoom                       |
|-------------------------------------------------------------------------| 593
| current action                              players  n / 2    [Confirm] |
| next step                                     CONFIRMED                 | 720
```

| 元素 | 几何与状态 |
|---|---|
| 左右工具 | x=40 / 1000，y=94，240×90，圆角 16，无外描边，底影 6。编辑操作长按 900 ms，切换阶段轻触。按下下移 5，底部 206×4 显示进度。不可用时向海蓝混合 58%，离开热区或多指即撤销。 |
| 左键 | Start / Redraw / Finish 用琥珀色。至少四个样本且距起点不超过 1.5 m 才开放 Finish。Walls 空闲时轻触左箭头 Boundary 回退并保留原图，放墙时变为 Discard，选中墙时隐藏。 |
| 右键 | 画边界时为 Cancel。放墙阶段依次提供 Add wall、Save wall，至少两点才能保存。选中整笔后变为珊瑚红 Delete。 |
| 画布 | 边界 6、方钉 14，内部填充 9.5%。墙体 8、选中 11，距线 40 内选最近一段。草稿 4，起点环半径 17，进入闭合范围后 180 ms 内转绿，离开恢复琥珀色。网格以米为基准按二次幂缩放，每五格加重。 |
| 右下阶段键 | x=1002，y=606，238×82，圆角 16，无描边。边界完成后显示青色砖墙图标与 Walls。墙体阶段用绿色 Confirm 确认，等待同伴期间由红色 Cancel 撤回。计数与按钮共同横移 270。 |
| Leave room | 联机时右上 188×64，x=1052，y=10。文字和箭头无底板，轻触离开，沿用全局退场遮罩。 |

## 色板与字阶

RGB 均为 0–1 浮点数。阴影、选中和淡入使用表内色彩混合或改变透明度。

| 名称 | RGB | 语义 |
|---|---|---|
| NIGHT | .044, .079, .132 | 底色、工具文字和节点内孔 |
| SEA | .079, .162, .235 | 上缘渐变、不可用工具 |
| STEEL | .65, .76, .86 | 格线、次要说明、取消 |
| PAPER | .94, .97, 1 | 主文字和高亮 |
| AMBER | 1, .716, .265 | 边界 |
| CYAN | .24, .835, .971 | 墙 |
| GREEN | .42, .94, .659 | 确认与完成 |
| RED | 1, .45, .405 | 删除 |
| UiTheme.BG | .039, .039, .039 | 入场底幕 |

| Nunito Sans SemiBold 600 | 位置 |
|---|---|
| 40 | 空画布引导 |
| 32 | 操作、阶段主句、确认数 |
| 26 | FIELD PLAN |
| 23 | 阶段名、下一步、离开 |
| 19 | 步骤数字、CONFIRMED |

## 动效

| 变化 | 表现 | 时长 | 曲线 |
|---|---|---|---|
| 入场、空图退场 | 暗幕渐隐、模型上下浮动 4 后淡出 | 380 / 320 ms | smoothstep，浮动正弦 |
| 出现、消失、文字及数字替换 | 保留旧内容至透明后再换，途中可反向 | 出 140 / 入 220 ms | smoothstep |
| 阶段迁移、工具禁用 | 圆标交叠换色、降低亮度 | 280 / 180 ms | smoothstep / 线性 |
| 按下、松手 | 下压、提亮、回位，进度回落 | 100 / 190 / 230 ms | 线性 |
| 人数变化 | 人形依次点亮，给确认键让位 | 每人 200 / 位移 270 ms | smoothstep |
| 笔迹、撤销、整笔选中 | 新线淡入、旧线保留后淡出、线宽与颜色同步 | 170 / 240 / 190 ms | smoothstep |
| 镜头移动 | 中心与比例一起插值，拖动中断自动对焦 | 280 ms | smoothstep，跟笔指数趋近 |
| 缩放 | 相邻两级网格按对数尺度交叠 | 跟随手势 | smoothstep |

## 六态与模拟器渲染

下图取自 Android 模拟器 F1 本地编辑器，未连接房间。联机时同一人完成边界和墙体，再由两人确认整张图。编辑阶段的切换不计票。服务端明确给出人数时优先采用该值，否则按阶段换算。

### 初始

```text
[Start]      /room/             0/2
```

长按开始，手动模式点角，定位模式沿墙走。

![初始](shots/field-start.png)

### 画边界中

```text
[Finish]   o---+---+    [Cancel]
```

回到起点附近后起点环转绿、Finish 亮起，取消重画会恢复旧图。

![画边界中](shots/field-trace.png)

### 边界完成

```text
[Redraw]   +-------+    [Walls]
```

Boundary set 表示已落定，轻触右下角的 Walls 继续。

![边界完成](shots/field-boundary.png)

### 放墙中

空闲时轻触左上角 Boundary 可退回边界，只有重画成功后才清空旧墙。

![墙体阶段](shots/field-walls.png)

```text
[Discard]  | o--o  |  [Save wall]
```

逐点扩展折线，丢弃只影响当前这一笔。

![放墙中](shots/field-draft.png)

### 选中墙

```text
           | O==O  |    [Delete]
```

点击空白或再点同一笔取消选择，长按 Delete 删除整笔。

![选中墙](shots/field-selected.png)

### 等待同伴确认

```text
 Ready     +-------+   1/2   [Cancel]
```

绘制者轻触 Cancel 撤回确认，返回 Walls。同伴在 Ready 轻触 Confirm 后两票到齐，由房主发布地图。本地预览只模拟绘制者的 1 票。

![已确认](shots/field-ready.png)

## 实现与风险

- 联机请使用本分支配套服务端。RESTART_FIELD_DRAW 新增可选请求格式，使用 fieldRevision 校验版本，targetStage 取 BOUNDARY 或 WALL。仅绘制者可以切换编辑阶段。原有无参重启与共享地图接口保留。
- ShapeKit.rounded 以矩形与互不重叠的四分之一圆拼合，半透明过渡不会叠出角落的圆形。

- FieldDemoPage.setupInput、refreshSetupControls 和 runSetupAction 接替 runSlots，复用原来的采样、裁剪和服务端阶段。FieldSetupControls 统一热区、单次触发与长按进度。
- FieldBoard.draw、drawWords、key 和 grid 接替 drawSlots、drawSlotWords、drawActionCircle、drawReadySlab 和准备页的 drawGrid。FieldInk.sync、tick、draw 接管准备页 drawFloor。比赛保留原渲染路径。LightChaseApp 分离离开房间和放墙热区，并在确认失败后恢复操作。
- 在仓库根目录运行 `./gradlew checkJvm :app:assembleDebug`。FieldDemoPageSetupTest 覆盖角色、预览、重画恢复、多点触摸、整笔删除、确认和逐帧文字替换。

| 风险 | 处理 |
|---|---|
| 缩放时网格闪动 | 两级透明度互补，线数按屏幕尺寸限制，交点与世界坐标绑定。 |
| 重画或删除时旧线突失 | 用毫米坐标暂存退出中的线段，和新线共用相机。仅在几何改变时重建填充三角形。 |
| 长按结束时文字错位、计数遮挡 | 字号固定，图标和文案共用透明度，计数与确认键的位移相同。 |

联机预览受 FieldDrawPreview 限制，每包是一条最多 40 点的折线。墙体显示当前笔或最近保存的一段连续折线，避免跨笔误连。最终地图保留所有已保存的墙。截图只用于文档，无运行时依赖。

## LICENSE-MANIFEST 草案

| 资源 | 来源 | 作者 | 许可 | 修改 |
|---|---|---|---|---|
| NunitoSans-SemiBold.ttf | [上游](https://github.com/Fonthausen/NunitoSans) · [随包声明](../../app/src/main/assets/fonts/OFL-NunitoSans.txt) | The Nunito Sans Project Authors | SIL OFL 1.1 | 无，复用仓库字体 |
| libGDX 1.14.2 | [上游](https://github.com/libgdx/libgdx/tree/1.14.2) | libGDX contributors | Apache-2.0 | 无，复用已有依赖 |

网格、图标、房间模型和笔迹均为本分支程序绘制。未引入外部图片、贴图或新字体。
