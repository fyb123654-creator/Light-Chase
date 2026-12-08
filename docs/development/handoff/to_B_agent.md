# 给 B（服务器 / 网络）的 agent 任务单：V2 real world 还缺的协议与运行时

> 背景：V2 已确认为 **real world（半现实场地模式）**，暗道/道具线全面跳过。
> A 侧 field 引擎（8 类）与客户端 field 层（18 类）已就绪，**唯一悬空的是下面这几条协议/运行时能力**。
> 请只做这里列出的内容，不要改动 `contracts.field` 已有的 44 个类型语义。

---

## 0. 现状核对（B 侧已有的，不需要重做）

```
server/.../field/FieldMatchRuntime.java      对局运行时
server/.../field/FieldPoseTracker.java       位姿跟踪
server/.../ModeServerMain.java               服务器入口
client-network/.../ModeWebSocketClientGateway.java   模式网关
client-network/.../ModeWireCodec.java                协议编解码
client-network/.../ModeRoomStateTracker.java         房间状态
client-network/.../FieldMapCanonicalizer.java        地图规范化
client-network/.../FieldSnapshotValidator.java       快照校验
```

---

## 1. 【必须】绘制阶段的实时预览（本次演示的核心差距）

**需求**：画地图的一方在走动时，另一方要在手机上**实时看到正在画的线**，但不能操作。

现在 `ModeWireCodec` 只有 `submitMap`（最终整份地图），没有"绘制中"的消息，所以对手端什么都看不到。

**建议加一条消息**（名字随意，但语义要这样）：

```java
// client → server，绘制方每 200~300 ms 发一次（不是每帧，避免刷屏）
FieldDrawPreview {
    long fieldRevision;     // 当前地板版本，用于丢弃旧预览
    DrawStage stage;        // BOUNDARY | WALL
    List<PointM> trail;     // 已经走过的点，米制，最多保留最近 200 个点
    boolean closed;         // 边界是否已闭合（stage==BOUNDARY 时有意义）
}

// server → 其他玩家，同上（不加任何额外信息）
```

**服务端要求**：

```
· 只转发给同房间的其他玩家，不落库、不进入 rule state
· 按 fieldRevision 丢弃旧消息（换图后旧预览不许再显示）
· 绘制方离线/取消 → 发一次 trail 为空的消息，客户端立即清屏
· 限流：单玩家 ≤ 5 条/秒，超出的丢弃（不要断开连接）
```

**客户端（C）会怎么用**：收到就画一条半透明的线，不参与任何判定。

---

## 2. 【必须】绘制阶段的双方确认握手

**需求**：边界与墙体画完后，需要"绘制方确认 → 另一方确认"两段握手，然后才进入下一阶段。

现在 `RoomPhase` 只有 LOBBY / COUNTDOWN / RUNNING / FINISHED，中间没有"正在画地图"这个阶段，所以 C 端无法知道"现在该谁画、能不能确认"。

**建议**：在 `ModeRoomState` 上增加一个绘制阶段字段（**不要**塞进 RoomPhase，二者正交）：

```java
public enum FieldSetupStage {
    NONE,                 // 还没开始
    BOUNDARY_DRAWING,     // 绘制方在走边界
    BOUNDARY_REVIEW,      // 绘制方已闭合，等自己确认
    BOUNDARY_CONFIRMING,  // 绘制方已确认，等另一方确认
    WALL_DRAWING,         // 另一方在画墙
    WALL_REVIEW,          // 墙画完，等确认
    WALL_CONFIRMING,
    READY                 // 一切就绪，可以开局
}

// ModeRoomState 追加两个字段
FieldSetupStage setupStage;
String setupDrawerId;      // 当前是谁在画（随机选中的那一方）
```

**服务端要求**：

```
· 进入房间时随机选一方做 setupDrawerId（边界由他画，墙由另一方画）
· setupStage 只能由约定的消息推进，非法推进一律拒绝并回 ControlStatus 失败
· 任何一方离线 → setupStage 回退到相应的 *_DRAWING 或 NONE，不能卡在 *_CONFIRMING
· 两个确认都收到 → fieldRevision + 1，setupStage = READY，并把规范化的地图广播给所有人
```

**需要的两条消息**：

```
ConfirmFieldSetup { stage: BOUNDARY | WALL }   // 谁确认就算谁的
RestartFieldDraw                                // 绘制方点"重新绘制"时回退到 BOUNDARY_DRAWING
```

---

## 3. 【必须确认】位姿消息的现有能力

A 会把 ARCore 位姿接上并调用 `submitFieldPose(FieldPoseFrame)`。请确认并回复：

```
· FieldPoseFrame 的 position 为 null（未 tracking / 过期）时，服务端如何处理？
  期望：忽略该帧，不清空玩家上一次有效位置，也不惩罚
· poseMaxAgeMs(500) 是按服务端收到时间算，还是按 frame 里的 positionSampleAtMs 算？
  期望：按 positionSampleAtMs，否则网络抖动会被当成"人消失"
· 同一玩家一帧里 position 有效但 aim 为 null（小偷）时，是否照常更新位置？
  期望：是
```

---

## 4. 【交付物】

```
· 上面的协议改动 + 一个集成测试（两个假客户端走完 边界→确认→墙体→确认→READY）
· 一份简短的协议说明（追加到 docs/development/field-chase/02_B_房间网络与协议.md）
· 回复第 3 节三个问题的结论
```

## 5. 不要做的事

```
✗ 不要复活 contracts.v2 / V2WebSocketClientGateway（已废弃）
✗ 不要把暗道、道具、传送门塞进 field 契约
✗ 不要在服务端做地图平滑/简化 —— 那是客户端的活（FieldTrailRecorder 已实现）
✗ 不要改 FieldViewProjector 的可见性规则：警察永远拿不到小偷位置，这是设计
```
