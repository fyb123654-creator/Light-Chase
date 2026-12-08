# 给 B（服务器 / 网络）的 agent 任务单

> V2 = **real world**（半现实场地模式）。暗道/道具/传送门线已全面跳过，请勿复活。
> 本文只讲两件事：**B 需要确认什么**，**B 需要添加什么**。

---

## 一、需要 B 添加的两件事

### 1. 绘制中的实时预览消息

**问题**：现在协议里只有 `submitMap`（整份地图），所以画地图的一方在走动时，另一方什么都看不到。

**要加的消息**（名字随意，语义如下；客户端已有 `acceptPreview(List<PointM>)` 接收口）：

```java
// 绘制方 → 服务器 → 同房间其他玩家
FieldDrawPreview {
    long fieldRevision;     // 用于丢弃换图前的旧预览
    String stage;           // "BOUNDARY" | "WALL"
    List<PointM> trail;     // 已走过的点，米制；客户端自己会简化，服务端不必处理
}
```

**服务端约束（请照做）**：

```
· 只转发给同房间其他玩家，不进 rule state、不落库
· 客户端发送频率约 3~5 次/秒；服务端可再限流，超限直接丢弃（不要断开连接）
· 换图（fieldRevision 变化）后，旧 fieldRevision 的预览一律丢弃
· 绘制方离线 / 取消绘制 → 发一次 trail 为空的消息，客户端会立即清屏
```

### 2. 绘制阶段的双方确认握手

**问题**：`RoomPhase` 只有 LOBBY/COUNTDOWN/RUNNING/FINISHED，没有“正在画地图”这个阶段，客户端无法知道该谁画、能不能确认。

**建议加（与 RoomPhase 正交，不要塞进 RoomPhase）**：

```java
public enum FieldSetupStage {
    NONE, BOUNDARY_DRAWING, BOUNDARY_REVIEW, BOUNDARY_CONFIRMING,
    WALL_DRAWING, WALL_REVIEW, WALL_CONFIRMING, READY
}

// ModeRoomState 追加
FieldSetupStage setupStage;
String setupDrawerId;   // 边界由他画；墙体由另一名玩家画
```

**需要的两条消息**：

```java
ConfirmFieldSetup { String stage; }   // "BOUNDARY" | "WALL"
RestartFieldDraw                      // 绘制方点"重新绘制"
```

**服务端约束**：

```
· 进房时随机选一名玩家作为 setupDrawerId
· 阶段只能按顺序推进，非法推进拒绝并回 ControlStatus 失败
· 任一方离线：不得卡在 *_CONFIRMING，回退到对应的 *_DRAWING 或 NONE
· 两个确认都收到 → fieldRevision + 1、setupStage = READY、规范化后广播给所有人
```

> 客户端已经实现的阶段机是：
> `NONE → BOUNDARY_DRAWING →(DRAWING_FINISHED)→ BOUNDARY_REVIEW →(DRAWER_CONFIRMED)→ BOUNDARY_CONFIRMING →(OTHER_CONFIRMED)→ WALL_DRAWING → … → READY`
> 服务端只要保持同一套顺序即可，客户端会跟着房间走。

---

## 二、需要 B 确认的三件事

### 1. 位姿帧的边界语义

A 会把手机位姿送进 `submitFieldPose(FieldPoseFrame)`。请确认：

```
· position 为 null（未 tracking 或过期）时怎么处理？
  期望：忽略该帧，保留上一次有效位置，不做任何惩罚
· poseMaxAgeMs(500) 按服务端收到时间算，还是按 frame.positionSampleAtMs 算？
  期望：按 positionSampleAtMs，否则网络抖动会被当成"人消失"
· 位置有效但 aimRad 为 null（小偷没有朝向）时，是否照常更新位置？
  期望：是
```

### 2. 预览消息与 `submitMap` 的关系

```
期望：预览是纯旁路，无论预览发了多少条，都不影响 submitMap 的校验与防抖
```

### 3. 一局结束的信号

```
请确认 FINISHED 时 ModeRoomState 里带的是什么（matchId？结果在哪一条消息？）
客户端目前读 MatchResult（与经典模式同一个类型）
```

---

## 三、交付物

```
· 上面的协议改动 + 一个集成测试（两个假客户端走完 边界→确认→墙体→确认→READY）
· 追加到 docs/development/field-chase/02_B_房间网络与协议.md
· 回复第二节三个确认
```

## 四、不要做

```
✗ 不复活 contracts.v2 / V2WebSocketClientGateway
✗ 不加暗道、道具、传送门
✗ 不在服务端做地图平滑/简化（客户端 FieldTrailRecorder 已实现）
✗ 不改 FieldViewProjector：警察永远拿不到小偷位置，这是设计
```
