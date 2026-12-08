# 给 B（服务器 / 网络 / **ARCore 位姿**）的 agent 任务单

> V2 = **real world**（半现实场地模式）。暗道/道具/传送门线已跳过。
> ARCore 位姿实现整体交给 B：B 手边有服务器，改一行 → 走一步 → 看日志，回路最短。
> A 负责先把依赖与清单接好，B 拿到可用依赖后再动手。

---

## 一、B 要添加的三件事

### 1. 绘制中的实时预览消息

**问题**：协议里只有 `submitMap`（整份地图），画地图的一方走动时另一方什么都看不到。

```java
// 绘制方 -> 服务器 -> 同房间其他玩家
FieldDrawPreview {
    long fieldRevision;     // 用于丢弃换图前的旧预览
    String stage;           // "BOUNDARY" | "WALL"
    List<PointM> trail;     // 已走过的点，米制；客户端自己会简化，服务端不必处理
}
```

**服务端约束**：

```
· 只转发给同房间其他玩家，不进 rule state、不落库
· 客户端约 3~5 次/秒发送；服务端可再限流，超限直接丢弃（不要断开连接）
· 换图（fieldRevision 变化）后，旧 fieldRevision 的预览一律丢弃
· 绘制方离线 / 取消绘制 -> 发一次 trail 为空的消息，客户端会立即清屏
```

客户端已有接收口 `FieldDemoPage.acceptPreview(List<PointM>)`，app 里一行就能接上。

### 2. 绘制阶段的双方确认握手

```java
public enum FieldSetupStage {
    NONE, BOUNDARY_DRAWING, BOUNDARY_REVIEW, BOUNDARY_CONFIRMING,
    WALL_DRAWING, WALL_REVIEW, WALL_CONFIRMING, READY
}

// ModeRoomState 追加（与 RoomPhase 正交，不要塞进 RoomPhase）
FieldSetupStage setupStage;
String setupDrawerId;   // 边界由他画；墙体由另一名玩家画

// 两条消息
ConfirmFieldSetup { String stage; }   // "BOUNDARY" | "WALL"
RestartFieldDraw
```

**服务端约束**：

```
· 进房时随机选一名玩家作为 setupDrawerId
· 阶段只能按顺序推进，非法推进拒绝并回 ControlStatus 失败
· 任一方离线：不得卡在 *_CONFIRMING，回退到对应 *_DRAWING 或 NONE
· 两个确认都收到 -> fieldRevision + 1、setupStage = READY、规范化后广播给所有人
```

客户端已实现的顺序（服务端照此即可）：

```
NONE -> BOUNDARY_DRAWING -(DRAWING_FINISHED)-> BOUNDARY_REVIEW
     -(DRAWER_CONFIRMED)-> BOUNDARY_CONFIRMING -(OTHER_CONFIRMED)-> WALL_DRAWING
     -> WALL_REVIEW -> WALL_CONFIRMING -> READY
```

### 3. ARCore 位姿源（重点）

#### 3.1 方案：起点锚点（不要用打印参考图）

```
· 玩家长按"开始绘制"读条完成时，在相机当前位姿建 Anchor
· 该 Anchor 即地板原点 (0,0)，其朝向即地板 +x 轴
· 之后每帧：位置 = 相机相对 Anchor 的位移，朝向 = 相机前向在水平面的投影
```

理由：演示房间 10~20 m，ARCore 相对位移误差约 1%，远优于此需求；打印图是额外物料风险。

#### 3.2 实现步骤

**① 等 A 的依赖**，确认 `:app:assembleDebug` 能过再动代码。

**② Session 生命周期（官方模板）**

```
onResume:  ArCoreApk.requestInstall -> Session(this) -> configure(Config) -> session.resume()
onPause:   session.pause()
onDestroy: session.close()
Config:    PlaneFindingMode.HORIZONTAL（不需要深度、不需要云锚点）
```

**③ 建锚点**

```java
Pose cameraPose = session.getUpdate().getCamera().getPose();
Anchor anchor = session.createAnchor(cameraPose);
// 原点与朝向都取自锚点本身，所以变换是单位变换
```

**④ 每帧取位置与朝向（最易错，照此写）**

```java
Pose camera = frame.getCamera().getPose();
Pose rel    = anchor.getPose().inverse().compose(camera);   // 锚点坐标系

float x =  rel.tx();          // 米
float y = -rel.tz();          // ARCore +z 朝后，地板 +y 朝前，故取负
// 只取水平位移，忽略 rel.ty()（人的上下起伏）

// 朝向：相机前向 (0,0,-1) 转到锚点系，取水平分量
double headingRad = Math.atan2(-relRz, relRx);
// 最后 wrap 到 [0, 2*PI)
```

**⑤ 交给 C 已写好的纯逻辑层（不要重写这些规则）**

```java
FieldPosePipeline pipeline = new FieldPosePipeline(source);
pipeline.start("anchor");
pipeline.role(Role.POLICE);                                  // 只有警察需要 aim
pipeline.calibrate(FieldPoseTransform.identity(), rules.poseMaxAgeMs());   // 500

FieldPoseFrame frame = pipeline.sample(
        tracking,           // camera.getTrackingState() == TRACKING
        x, y,
        positionAtMs,       // 相机帧时间戳（纳秒/1e6）
        headingRad,
        headingAtMs,
        nowMs);
if (frame != null) modeGateway.submitFieldPose(frame);
```

pipeline 已保证：未 tracking 不发、位置过期报 null（绝不画旧位置）、朝向过期只丢 aim。

#### 3.3 符号现场验证（肉眼比日志快）

```
1. 锚点建好后直走 3 m，红点应朝 +y 方向走 3 m；反了则 y 的负号错了
2. 向右转 90°，光锥应向右转 90°；反了则 heading 的 atan2 参数顺序或符号错了
```

#### 3.4 必须实现降级（演示保底）

```
ARCore 初始化失败 / 无相机权限 / 设备不支持 / 长时间检测不到平面
  -> 自动切 ManualPoseSource：方向键或拖拽，每次 1 m
  -> 页脚显示 "POSE: MANUAL"
  -> 仍走同一套 submitFieldPose，服务器无需区分
```

#### 3.5 请交回 C 的数据（C 继续开发的前提）

```
① 实测精度：直走 5 m / 10 m 各测得多少；原地转 90° 的 heading 变化；绕房一圈回起点的偏差
② 丢失与恢复：遮挡相机时 tracking=false 红点是否消失；恢复后位置跳变多少；走远到多少米开始漂移
③ 采样与时间戳：相机帧时间戳单位与来源；实际发送频率（期望 10~30 Hz）；poseMaxAgeMs=500 是否合适
④ 设备：机型 / Android 版本 / ARCore 版本；不支持 ARCore 的机器走 Manual 是否正常
⑤ 接口：AndroidFieldPoseSource 的构造函数签名；锚点创建由谁调用、调什么方法
```

---

## 二、B 要确认的三件事

### 1. 位姿帧的边界语义

```
· position 为 null（未 tracking 或过期）时 -> 忽略该帧、保留上一有效位置、不惩罚
· poseMaxAgeMs(500) 按 positionSampleAtMs 算，还是按服务端收到时间算？
  期望：按 positionSampleAtMs，否则网络抖动会被当成"人消失"
· 位置有效但 aimRad 为 null（小偷）时，是否照常更新位置？期望：是
```

### 2. 预览与 submitMap 的关系

```
期望：预览是纯旁路，发多少条都不影响 submitMap 的校验与防抖
```

### 3. 一局结束时的消息

```
请确认 FINISHED 时 ModeRoomState 里带什么、结果走哪条消息。
客户端读 MatchResult（与经典模式同一类型）。
```

---

## 三、交付物

```
· 两条协议消息 + 一个集成测试（两个假客户端走完 边界->确认->墙体->确认->READY）
· AndroidFieldPoseSource + ManualPoseSource 降级 + 真机验收记录
· 第二节三个确认 + 3.5 五类数据的回报
```

## 四、不要做

```
x 不复活 contracts.v2 / 暗道 / 道具 / 传送门
x 不引入 Sceneform（已废弃），只用 com.google.ar:core
x 不把 ARCore 类型泄漏进 client-core（那边必须保持纯 JVM 可测）
x 不改 FieldViewProjector：警察永远拿不到小偷位置，这是设计
x 不自己改 app/build.gradle 加依赖 —— 等 A 做完再动手
```
