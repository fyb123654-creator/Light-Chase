# C 侧交接清单（每轮上下文用尽前更新）

> 给下一次开局的自己：**先读完这份再动手**。压缩摘要会丢细节，这份不会。
> 最后更新：Page.FIELD 接入路由之后。

---

## 零、最新进展（读完这段再往下）

```
连接页已能选游戏：第四块 chip  "GAME  V1 CLASSIC" / "GAME  V2 FIELD"
  connectColumn 从 3 列改成 4 列：(w - 2*MARGIN - 3*GRID_GAP) / 4
  UiHitTest.CONNECT_GAME = 7，命中矩形是第 4 列
  LightChaseApp.fieldMode 由这个 chip 翻转
  ✅ fieldMode 已参与路由：page() 里 fieldMode → Page.FIELD（RUNNING/FINISHED 也留在场地线，
     结算仍走 RESULT）
  ✅ 角色选择与准备：V2 直接复用 V1 的 LOBBY 页（角色卡 + READY + 离开），一个字都没改
     LOBBY→LOBBY  COUNTDOWN/RUNNING→FIELD  FINISHED→RESULT
```

## 一、现在的位置

```
远端 main = 组长重写的"经典增量升级"主线
          V1 完整 + contracts/field(44 类) + client/field(13 类) 都在
          V2 的 6 个页面（组长试手）已被组长删除，由 C 重写

本地 比远端多 2 个提交（未推送）：
  928df49  client: give the field flow a page in the app's own routing
  2b51c3a  field: map a walked pose onto the floor plan

构建状态：:client-core:test 240 项全绿，:app:assembleDebug 通过
```

## 二、这一步已经做完的事

```
Page 枚举新增 FIELD；render() 里：fieldDemo.active() || shownPage == FIELD
  → 场地页接管整帧（它自己开 shapes 和 batch 两遍，不能塞进 drawText 的 batch）
FieldDemoPage 同时承担"地图编辑"和"对局预览"两个视图（F4 生成演示房间、F5 切换）
```

## 二之补：第 ⑦ 步要用的网关 API（已核实，直接照抄）

```
contracts/ClientGateway.java       经典网关接口（app 目前在用）
contracts/field/ModeGateway.java   场地网关接口
client-network/.../ModeWebSocketClientGateway.java  implements ModeGateway, 公开方法：
  connect(ConnectionOptions, ModeGatewayListener)
  setMode(GameMode)
  submitMap(long baseFieldRevision, FieldMapDraft draft)
  selectRole(Role)  setReady(boolean)  returnToLobby()  leaveRoom()  close()
  submitFieldPose(FieldPoseFrame)  submitFieldIntent(FieldIntentFrame)
  submitClassicInput(InputFrame)
```

接线进度：
  ✅ LightChaseApp 已有 4 参构造，第 4 参是 Supplier<contracts.field.ModeGateway>
     字段 modeGatewayFactory 已存（尚未使用，行为未变）
  ✅ AndroidLauncher 已注入 ModeWebSocketClientGateway::new
  ✅ ModeGatewayListener 已实现（只做四件事：onRoom 存 fieldRoom、onFieldView 转给场地页、
     onResult 存 fieldResult、onError 写 errorText；其余空实现）
  ✅ 场地页已有 acceptSnapshot(snapshot) 与 updateRoom(host, submitted)
  ⏭ 剩下两件：
     1) L524-545 连接处按 fieldMode 分岔：modeGateway.connect(options, modeListener) + setMode(FIELD)
     2) render 里每帧 fieldDemo.updateRoom(fieldRoom.hostPlayerId() == 我的id, fieldRoom.map() != null)
  契约细节（踩过）：
     FieldSnapshot 是 record(serverTimeMs, ackIntentSeq, view)，没有 tick()/matchId()
        → 用 serverTimeMs() 判新旧，matchId 在 view().matchId()
     ConnectionStatus 的字段是 state/reason（都是 String），没有 enum、没有 detail


接线草图（下一步照着写）：

```
LightChaseApp 增加：
  private final ModeGateway modeGateway;          // 构造参数，app 模块注入工厂
  private ModeRoomState fieldRoom;                // 只存 FIELD 房间
  private final ModeGatewayListener modeListener = ...;   // onRoom → fieldRoom；onFieldView → 场地页

连接时：
  if (fieldMode) modeGateway.connect(options, modeListener) else gateway.connect(...)
  if (fieldMode) modeGateway.setMode(GameMode.FIELD)

页面需要的两个值（这一步之后才拿得到）：
  host           = fieldRoom.hostPlayerId().equals(myPlayerId)
  floorSubmitted = fieldRoom.map() != null
  → FieldDemoPage 加一个 update(boolean host, boolean submitted) 入口，render 里每帧喂
```

## 二之补 2：第 ⑧ 步（ARCore）已经铺好的纯逻辑

```
FieldPoseTransform   标定：从"房主站在已知点朝已知边"算出 rotation + origin
FieldPoseSampler     一次传感器采样 → 协议帧，含三条硬规则：
                       未 tracking          → 不发
                       位置超过 maxAgeMs    → 报 null 位置（绝不画旧位置）
                       朝向过期            → 位置照发，aim 发 null
FieldPoseFrame       record(tracking, position, positionSampleAtMs, aimRad, aimSampleAtMs)
```

⇒ ⑧ 的 Android 部分只剩"喂数据"：

```
app 模块：加 ARCore 依赖 + CAMERA 权限
AndroidFieldPoseSource implements FieldPoseSource：
  Session.create / SessionResume / 图像识别 LC_FIELD_REF_1 → Anchor
  frame.getCamera().getPose() → sessionX/sessionY（米）
  TYPE_ROTATION_VECTOR → sessionHeadingRad
  送进 FieldPoseSampler.sample(...) → gateway.submitFieldPose(frame)
  maxAge 用 rules.poseMaxAgeMs（field-v1.json 里是 500）
```

## 二之补 3：① 已修（场地会话进状态机）

```
modeListener.onSession  → session = s
page() 开头新增 fieldMode 分支：fieldRoom 决定页面
  fieldRoom == null → CONNECT
  LOBBY → LOBBY（复用大厅）  COUNTDOWN/RUNNING → FIELD  FINISHED → RESULT
（原来 page() 里那段 fieldMode 分支已删，避免重复）
```

剩下三条阻塞，按顺序：

```
② ~~大厅选角色 / READY 走对应传输~~ ✅（selectRole / setReady / returnToLobby 三个分发器）
③ ~~场地页提交地板~~ ✅
   页面：takeSubmitRequest() 交出草稿（页面不懂传输）
   app ：每帧 drain → modeGateway.submitMap(fieldRoom.fieldRevision(), draft)
④ ~~对局页读 snapshot~~ ✅（部分）
   chips：marks / deliveredCount / exitsOpen 来自 view()
   角色：self().position() 与 policeBlip().position() 优先，没有快照才退回本地 pose
   ✅ 地板边界：房间已接受地板时画 fieldMap().map().boundary()，否则画草稿
   ✅ 物资（灰环）/ 投放（红环）/ 撤离（浅红方块）已画，形状区分不靠颜色
   ✅ 光束：aim 取自 view().self().aimRad()，cone 亮度按 view().beam().progressTicks/requiredTicks 加深
   ✅ 可见性按契约分流（docs/01）：
        警察 → 光锥 + 读条 + 静态任务点；永远没有小偷位置（policeBlip/thief 都是 null）
        小偷 → 自己 + 偶尔的 policeBlip + 地上物资；永远没有 beam
   ✅ origins（MaterialOrigin(materialId, everPicked)）→ 取过的点变淡变小
   ✅ 小偷视角 FieldGround(materialId, position) → 地上物资白点
   ✅ CARRIED chip（拿着/空手）+ 页脚 EXITS OPEN/CLOSED 与 PROTECTED ns
   ⏳ 唯一剩下的大项：⑥ ARCore 位姿源（真机）—— 纯逻辑已全部就位，只剩"喂数"：

```
FieldPoseTransform   标定（rotation + origin）
FieldPoseSampler     采样 → 帧（tracking / maxAge / 朝向过期）
FieldPosePipeline    start/stop/role/calibrate/sample/latest —— 传感器到协议帧的唯一入口
                     ⚠ 还没有测试（写入时上下文已尽），下次补 3~4 项

Android 侧只需要：
  ARCore Session + 图像识别 LC_FIELD_REF_1 → Anchor → 取 Camera Pose 的 x/y（米）
  SensorManager TYPE_ROTATION_VECTOR → heading（弧度）
  两者送进 pipeline.sample(...)；能用就 modeGateway.submitFieldPose(frame)
  依赖：app/build.gradle 加 com.google.ar:core，AndroidManifest 加 CAMERA + ARCore meta
  注意：加依赖需要联网下载，离线环境会直接构建失败 —— 加之前先确认能拉到
```
；其余均为精修级细节，用户已同意 Beta 之后调

   已核实的契约形状（照抄，别再猜）：
     FieldPlayerView(matchId, tick, fieldRevision, mapHash, role, remainingTicks,
                     marks, deliveredCount, exitsOpen, self, policeBlip, ...)
     FieldSelf(playerId, position, poseStatus, aimRad, aimStatus)
     PoliceBlip(position)
     FieldThief(carriedMaterialId, protection, protectionRemainingTicks,
                groundMaterials, deliveredMaterialIds, interaction)
     FieldBeam(progressTicks, requiredTicks)
```

## 二之补 4：物资随机生成（已完成）

```
FieldMaterialSpawner.generate(ring, walls, sites, clearanceMm, seed)
  · 点在多边形内（射线法）· 距边界/墙 ≥ clearance · 彼此不重叠
  · 同种子同结果（可复现调查）· 房间放不下就返回空，绝不放边缘
页面：闭合边界（F2）时自动生成 3 组取物/交付点，种子 = 顶点数*1000 + 墙数
测试：8 项（内含空房、太小房间、两种子不同、同种子相同）
```

## 二之补 5：绘制流程（已完成的逻辑与页面接线）

```
✅ FieldTrailRecorder   走动轨迹 → 去重(100mm) → Douglas-Peucker(300mm) → 三次平滑 → 首尾闭合
                        8 项测试；backAtStart(radius) 就是"回到起点才出现结束绘制"的判据
✅ HoldBar              长按读条：松手清零、满则只触发一次、按 dt 累加（帧率无关）
✅ FieldDrawFlow        两趟绘制 + 双向确认：NONE→BOUNDARY_DRAWING→REVIEW→CONFIRMING→
                        WALL_DRAWING→REVIEW→CONFIRMING→READY
                        drawsBoundary/drawsWalls/mayConfirm/isDrawing/status 全部就位
✅ 规则                 maxVertices 24→40；自相交不非法（已写进 to_A_agent.md）
✅ 页面                 FieldDemoPage 已有 drawStage + startBar，长按推进 NONE→BOUNDARY_DRAWING，
                        chips 显示 STAGE/WALLS/RING

⏳ 页面还缺（下一步）：
   1. ✅ 走完生成边界：drawStage 在 BOUNDARY_DRAWING/WALL_DRAWING 时，每次位置都进
         FieldTrailRecorder；F9（将来的长按）在 trail.backAtStart(1200) 时调
         editor.setBoundary(trail.boundary(300, 2))，然后推进 DRAWING_FINISHED
         editor.setBoundary 有 undo、拒绝少于 3 点（3 项测试）
      ✅ 墙体那一趟：走出来的轨迹取首尾 → 短于 minSegmentMm 拒绝 → editor.addWall(a,b)
      ✅ 复核动作：F10 确认（只允许 mayConfirm 的人）、F11 重画（边界会 undo 掉刚写入的那一版）
      ✅ 屏幕上两个长按圆钮（左=动作，右=丢弃/重画），按 stage 自动换标签：
         NONE→START DRAWING / DRAWING→END DRAWING / REVIEW→CONFIRM+DRAW AGAIN /
         WALL_REVIEW→KEEP WALL+CANCEL WALL / CONFIRMING→CONFIRM / READY→无
         命中半径 60，进度用 ACCENT 圆环填充；键盘 F9/F10/F11 仅作调试保留
   2. BOUNDARY_REVIEW 的「确认 / 重画」两个长按按钮
   3. 墙体那一趟：添加新墙壁 / 确认 / 取消 / 结束绘制
   4. ✅ 对手预览的客户端已就绪：acceptPreview(List<PointMm>) 存下，drawPreview 画
         alpha 0.28 / 3 粗的半透明线；null 或空列表立即清除（不留"上次看见"）
      ⏳ 剩：把 B 的协议消息接到 acceptPreview（app 里一行）
```

## 三、下一步（按顺序，别跳）

```
① ~~连接页加 GAME 控件~~  ✅ 已完成（4a656a9）
   待补：chip 切换目前是瞬时的，规范第 6 条要求走 wash —— 给 GAME 传一个 wash 值即可

② ~~page() 路由~~ ✅ 已完成（V2 复用 LOBBY 页做角色与准备）

③ 场地流程分角色
   ✅ 判定逻辑已有：FieldSetupFlow.stage(host, floorSubmitted) → DRAW_FLOOR / WAITING_FOR_HOST / READY
      FieldSetupFlow.canSubmit(stage, firstProblem) 决定提交按钮是否可按
      FieldSetupFlow.status(stage) 给页脚一行字
   ✅ 已接进页面：FieldDemoPage 持有 host / floorSubmitted
      页脚 = FieldSetupFlow.status(stage)（有 physical problem 时问题优先）
      主按钮 enabled = canSubmit(...) 或 stage == READY
      进屋（F5）时把 floorSubmitted 置真，模拟"提交并接受"
   ⚠ host / floorSubmitted 目前是页面的本地布尔，**还没从房间读**

   ★ 核实的硬事实（别猜）：app 现在用的房间是 contracts.RoomState（经典），它**没有**
     hostPlayerId、也没有地图对象，只有 roomId/phase/mapId/mapHash/configHash/matchId/
     countdownRemainingMs/players。所以 host 与"地板已提交"根本拿不到。
     hostPlayerId、fieldRevision、FieldMap 只存在于 contracts.field.ModeRoomState。

   ⇒ 因此第 ⑥ 步（从房间读 host）做不了，必须先做第 ⑦ 步：
     把 ModeWebSocketClientGateway（B 已写）注入 app，让 FIELD 房间走 ModeRoomState，
     再由 LightChaseApp 把 host/submitted 传给场地页。
     顺序：⑦ → ⑥ → ⑧(ARCore)

④ 提交成功 → 场地对局（真实位姿）→ 结束 → 复用 RESULT 页

⑤ AndroidFieldPoseSource（ARCore + 指南针 + 参考图 LC_FIELD_REF_1）
   纯数学部分已就绪：FieldPoseTransform.fromCalibration(...)
```

## 三之补充：第 ① 步的精确落点（已核实）

```
UiHitTest 现有 id
  NONE=-1  CONNECT_GO=0  RETURN_LOBBY=1  CONNECT_SCENARIO=2  CONNECT_MODE=3
  CHIP_HOST=4  CHIP_PORT=5  CHIP_ROOM=6  QUIT=9  ROLE_POLICE=10  ROLE_THIEF=11
  READY=12  LEAVE=13
  → 新增一个 CONNECT_GAME（用 7，空着的位置）

ConnectView.Frame 已有字段（照抄即可，不用新造布局模型）
  margin / chipTop / chipW / chipH / gap / actionTop / ctaW / ctaH
  scenarioW / scenarioX / modeW / modeX / rule2Top / kickerTop / bottomShift
ConnectView.draw 里现成的控件调用
  ctx.widgets.chip(x, f.chipTop, f.chipW, f.chipH, LABEL, value, wash)
  ctx.widgets.framedAction(x, f.actionTop, w, f.ctaH, label, true, wash, fade)
  ctx.widgets.primaryButton(x, f.actionTop, f.ctaW, f.ctaH, "CONNECT", enabled, wash)

LightChaseApp 的 tap 分发
  case UiHitTest.CONNECT_MODE: 在 L835 附近，照着它写 CONNECT_GAME 的分支
  注意：控件变化要走 wash/fade，不许瞬时切换（规范第 6 条）
```

## 四、不要重做的事（踩过的坑）

```
✗ 另起一套页面骨架 —— 用 PageChrome（masthead/双白线/chip/主按钮/次级动作/页脚）
✗ 动 LobbyView 的角色卡 —— 那是组长/用户专门设计的，明确禁止改
✗ 把场地页塞进 drawText —— 它自带 batch 与 shapes 两遍绘制
✗ 自己造房间数据 —— 走 FieldClientState + 网关，不要在页面里写假数据
✗ 在 main 上找回"并行 V2 原型" —— 组长已删，方向是经典增量升级
```

## 五、可用的现成零件（别重复实现）

```
client/field/FieldCoordinates      米 / 毫米 / 屏幕 互转，两轴同比例
client/field/FieldEditorState      边界、矩形、墙、门投影、拖点、删点、撤销、firstProblem
client/field/FieldMapChecks        门宽、面积、墙出界、自相交、点位越界
client/field/FieldClientState      丢旧帧 / 换局清空 / 警察标记消失即清
client/field/FieldSector           光束扇形 + contains（含 0/2π 绕回）
client/field/FieldHold             按住按钮的label / progress / pressable
client/field/FieldHandles          屏幕空间的抓取命中（角点优先于墙端）
client/field/WallSegments          墙带按门洞切开
client/field/FieldPoseTransform    行走坐标标定（rotation + origin）
client/field/FakeModeGateway       脚本房间，revision 校验
client/field/FieldPreviewSession   发布草稿 → 房间 → 快照（假网关跑通整链）
PageChrome                          所有页面共用骨架（一份实现）
```

## 六、验收标准（用户原话）

```
可以选择 V2，在两部手机上跑完整的一整局：
1. 角色选择与准备
2. 地图与墙体绘制（真实位置走动）
3. 跑完一整局
4. 正确的结算界面
```

## 七、环境备忘

```
仓库     D:\1.Studying\AndroidStudio\Light-Chase   （origin = fyb123654-creator/Light-Chase）
正式仓库 Group_23 —— 未经用户手打"允许推上正式仓库"绝对不动
JAVA_HOME C:\Users\jubl2\.jdks\ms-21.0.9
git 需带  -c http.proxy=http://127.0.0.1:7890 -c https.proxy=http://127.0.0.1:7890
命令必须传 workdir（会话默认目录已失效）
截图     docs/ui/shots/*.png ；adb screencap 有 200–300ms 延迟，抓不到 0.2s 级动画
模拟器   Pixel_9 ；截图前要等 15s 以上，否则拍到黑屏
```
