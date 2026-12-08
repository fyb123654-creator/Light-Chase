# B 侧 Field V3 绘制协作、服务端握手与 ARCore 位姿接入验收记录

## 1. 变更范围与实现清单

1. **合约扩展（`contracts`）**
   - 新增 [FieldSetupStage.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/contracts/src/main/java/com/lightchase/contracts/field/FieldSetupStage.java)：`NONE`、`BOUNDARY_DRAWING`、`BOUNDARY_REVIEW`、`BOUNDARY_CONFIRMING`、`WALL_DRAWING`、`WALL_REVIEW`、`WALL_CONFIRMING`、`READY`。
   - 对齐 A 在 `4c15b73` 新增的 [FieldPreviewStage.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/contracts/src/main/java/com/lightchase/contracts/field/FieldPreviewStage.java)、[FieldDrawPreview.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/contracts/src/main/java/com/lightchase/contracts/field/FieldDrawPreview.java)（`{ long fieldRevision, FieldPreviewStage stage, List<PointM> trail }`，单包最多 40 点）、[ConfirmFieldSetup.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/contracts/src/main/java/com/lightchase/contracts/field/ConfirmFieldSetup.java)、[RestartFieldDraw.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/contracts/src/main/java/com/lightchase/contracts/field/RestartFieldDraw.java)。
   - 更新 [ModeRoomState.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/contracts/src/main/java/com/lightchase/contracts/field/ModeRoomState.java)：新增正交字段 `setupStage` 与 `setupDrawerId`（保留 15 参数兼容构造默认 `NONE, null`）。
   - 使用 [ModeGateway.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/contracts/src/main/java/com/lightchase/contracts/field/ModeGateway.java) 与 [ModeGatewayListener.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/contracts/src/main/java/com/lightchase/contracts/field/ModeGatewayListener.java) 的 `submitFieldDrawPreview`、`confirmFieldSetup(ConfirmFieldSetup)`、`restartFieldDraw()` 与 `onFieldDrawPreview(FieldDrawPreview)`。

2. **网络编解码与网关（`client-network`）**
   - [ModeWireCodec.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/client-network/src/main/java/com/lightchase/network/ModeWireCodec.java)：
     - 支持双向旁路消息 `FIELD_DRAW_PREVIEW`（校验 `fieldRevision >= 0`、`stage in {BOUNDARY, WALL}`、`trail.size() <= 40`、`requestId == null && matchId == null`）。
     - 支持控制消息 `CONFIRM_FIELD_SETUP`（`{"stage":"BOUNDARY"|"WALL"}`）与 `RESTART_FIELD_DRAW`（`{}`）。
     - 约束 `ModeRoomState.setupDrawerId` 可为 `null`，以及 `CLASSIC` 模式下恒为 `setupStage == NONE && setupDrawerId == null`。
   - [ModeWebSocketClientGateway.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/client-network/src/main/java/com/lightchase/network/ModeWebSocketClientGateway.java)：实现三接口与 `FIELD_DRAW_PREVIEW` 接收转发，过旧 `fieldRevision` 或非 `FIELD` 大厅直接丢弃。

3. **服务端权威状态与中继（`server`）**
   - [LobbyServer.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/server/src/main/java/com/lightchase/server/LobbyServer.java)：
     - `FIELD_DRAW_PREVIEW` 仅在 `FIELD + LOBBY` 且 `fieldRevision == room.fieldRevision` 时透传给同房间**其他玩家**（不回发给发送端、不入局内状态）；单端超过 `30 条/秒` 或对端缓冲拥塞时静默丢弃非空预览，**不断连、不返回错误**。
     - 双人进入/切换为 `FIELD` 模式/对局返回大厅重设地图时随机指派 `setupDrawerId` 并进入 `BOUNDARY_DRAWING`。
     - `CONFIRM_FIELD_SETUP` 强制按 `BOUNDARY_DRAWING/REVIEW -(drawer)-> BOUNDARY_CONFIRMING -(other)-> WALL_DRAWING -> WALL_DRAWING/REVIEW -(other)-> WALL_CONFIRMING -(drawer)-> READY` 顺序校验并广播；非法身份或阶段返回 `ERROR(INVALID_STAGE)` -> `ControlStatus.State.FAILED`。进入 `READY` 时 `fieldRevision + 1` 并规范化 `fieldMap`（若存在）。
     - `RESTART_FIELD_DRAW` 回退对应阶段 `*_DRAWING` 并向全员发送空 `trail` 预览。
     - 任一方在 `*_CONFIRMING` 触发 `SUSPECT` 超时退回 `*_DRAWING` 并清空对端预览；任一方离线/离开房间时按情况清零为 `NONE` 并下发空预览，避免卡死。

4. **纯 JVM 位姿数学、手动降级源与客户端接线（`client-core`）**
   - `FieldPoseSource` 改为 `public interface` 并补充 `isManualFallback()`、`nudgeManual(dx, dy)`、`turnManual(deltaRad)`。
   - 新增 [FloorPoseMath.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/client-core/src/main/java/com/lightchase/client/field/FloorPoseMath.java)（无 Android/ARCore 依赖）：`x = relTx`、`y = -relTz`、`headingRad = wrap0To2Pi(atan2(-fwdZ, fwdX))`。
   - 新增 [ManualPoseSource.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/client-core/src/main/java/com/lightchase/client/field/ManualPoseSource.java)：1 m 方向微调与 45° 转向降级源，经 `FieldPoseSampler` 产出标准化 `FieldPoseFrame`。
   - 更新 [FieldDemoPage.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/client-core/src/main/java/com/lightchase/client/FieldDemoPage.java) 与 [LightChaseApp.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/client-core/src/main/java/com/lightchase/client/LightChaseApp.java)：接入 `onFieldDrawPreview`（`PointM -> FieldCoordinates.quantize -> PointMm`）、服务端 `setupStage`/`setupDrawerId` 同步、`CONFIRM_FIELD_SETUP`/`RESTART_FIELD_DRAW` 下发、节流抽样（<= 40 点）预览上报、`FieldPoseSource -> submitFieldPose`，并在 `isManualFallback()` 时于底栏显示 `"POSE: MANUAL"`。

5. **Android ARCore 位姿源（`app`，未改动 `app/build.gradle`）**
   - 新增 [AndroidFieldPoseSource.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/app/src/main/java/com/lightchase/android/AndroidFieldPoseSource.java)：使用 `com.google.ar:core:1.58.0`（`ArCoreApk.requestInstall`、`PlaneFindingMode.HORIZONTAL`、禁用深度/云锚点/光照估计、`requestAlignment()` 创建 `originAnchor`、单调时钟 `System.nanoTime() / 1_000_000L` 与 `frame.getTimestamp() / 1_000_000L`）；在相机未授权、不支持、初始化异常或 10 秒未获跟踪时自动降级至 `ManualPoseSource`。
   - 更新 [AndroidLauncher.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/app/src/main/java/com/lightchase/android/AndroidLauncher.java)：注入 `AndroidFieldPoseSource`，接入 `onResume` / `onPause` / `onDestroy` 与 `CAMERA` 运行时权限申请。

---

## 2. 给 C 的协议确认（三件事）

1. **`FIELD_DRAW_PREVIEW` 格式**：使用 `{"fieldRevision": long, "stage": "BOUNDARY"|"WALL", "trail": [{"x": double, "y": double}, ...]}`（米制 `PointM`，最大 40 点）；`LightChaseApp.modeListener.onFieldDrawPreview` 收到后通过 `FieldCoordinates.quantize` 转为 `List<PointMm>` 喂给 `FieldDemoPage.acceptPreview`。空 `trail` 表示清屏。
2. **`ModeRoomState` 阶段同步与确认消息**：`setupStage`（`FieldSetupStage` 8 值枚举）与 `setupDrawerId`（边界绘制方 `playerId`）挂在 `ModeRoomState` 根层；确认与重绘消息为 `CONFIRM_FIELD_SETUP`（`{"stage":"BOUNDARY"|"WALL"}`）与 `RESTART_FIELD_DRAW`（`{}`）。`BOUNDARY_REVIEW` / `WALL_REVIEW` 为本地审视阶段，点击确认后直接将服务器 `*_DRAWING` 推进到 `*_CONFIRMING`。
3. **ARCore 起点 Anchor 朝向与坐标系约定**：长按 `"START DRAWING"` 完成（或阶段切换进入当前端绘制）调用 `requestAlignment()` 记录起点 `originAnchor`；正前方为 `+y`，右方为 `+x`，水平朝向 `headingRad = atan2(-fwdZ, fwdX)` 归一化到 `[0, 2π)`，对应前 `+y = π/2`、右 `+x = 0`。

---

## 3. 回传给 C 的 5 条信息（对齐文档第 3.5 节）

1. **两消息最终协议名与 payload 结构**：
   - `FIELD_DRAW_PREVIEW`（双向旁路，`requestId=null, matchId=null`）：`{"fieldRevision": long, "stage": "BOUNDARY"|"WALL", "trail": [{"x": double, "y": double}]}`。
   - `CONFIRM_FIELD_SETUP`（控制消息，`requestId!=null`）：`{"stage": "BOUNDARY"|"WALL"}`。
   - `RESTART_FIELD_DRAW`（控制消息，`requestId!=null`）：`{}`。
2. **`FieldSetupStage` 与 `setupDrawerId` 挂载位置**：作为正交字段 `setupStage`、`setupDrawerId` 放在 `ModeRoomState` 根层（与 `players` 列表同级），`CLASSIC` 模式下恒为 `NONE` 和 `null`。
3. **ARCore 实际采用方案与生命周期位置**：采用“起点 Anchor + 水平面识别”方案（`Config.PlaneFindingMode.HORIZONTAL`，禁用 Depth / CloudAnchors），`AndroidFieldPoseSource` 的 `onResume` / `onPause` / `onDestroy` 在 `AndroidLauncher` 生命周期内托管，渲染帧内按需绑定 `GL_TEXTURE_EXTERNAL_OES` 并通过 `FloorPoseMath` 映射。
4. **真机走一圈闭环测试状态**：**当前工作区未连接 Android 真机**，未在实体手机上实地走圈测试 ARCore 漂移与平面跟踪。已通过纯 JVM 单元测试验证 `FloorPoseMath` 四向坐标/角度映射与 `ManualPoseSource` + `FieldPosePipeline` 闭环，以及双客户端 `LobbyServer` 集成测试，并已编出包含 `libarcore_sdk_jni.so` / `libarcore_sdk_c.so` 的 `assembleDebug` APK，待真机实测定位稳定性。
5. **降级策略触发条件与操作提示**：当缺少 `CAMERA` 权限、设备不支持/未安装 ARCore、`Session` 创建/更新抛异常、或开始绘制/匹配后 10 秒内未能取得 `TRACKING` 锚点时，自动切换 `ManualPoseSource`，HUD 底栏显示 `"POSE: MANUAL"`，支持键盘 `WASD`/方向键每次 1 m 步进与 `Q/E` 45° 转向（及 `nudgeManual`/`turnManual` 接口）。

---

## 4. 本次实测执行结果

- `./gradlew checkJvm :app:testDebugUnitTest :app:assembleDebug --rerun-tasks --console=plain`：退出码 `0`（`BUILD SUCCESSFUL`，67 个 Gradle 任务全部执行完成；覆盖 `contracts`、`game-data`、`game-core`、`client-network`、`server`、`client-core` 全部测试与 Android Debug APK 打包）。
- `node docs/development/fixtures/field-v1/verify-fixtures.cjs`：`PASS: field fixtures, canonical hash, geometry vectors and role views`。
- 新增专项测试：
  - [ModeWireCodecTest.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/client-network/src/test/java/com/lightchase/network/ModeWireCodecTest.java)：`validatesFieldDrawPreviewAndSetupControlMessages`
  - [ModeWebSocketClientGatewayTest.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/client-network/src/test/java/com/lightchase/network/ModeWebSocketClientGatewayTest.java)：断线保护涵盖 `confirmFieldSetup`、`restartFieldDraw`、`sendDrawPreview`
  - [ModeRoomServerTest.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/server/src/test/java/com/lightchase/server/ModeRoomServerTest.java)：`relaysPreviewWithRateAndRevisionFilteringAndFallsBackFromConfirmingOnDisconnect`
  - [ModeNetworkIntegrationTest.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/server/src/test/java/com/lightchase/server/ModeNetworkIntegrationTest.java)：`twoClientsCompleteBoundaryAndWallSetupConfirmationsToReady`
  - [FloorPoseMathAndManualSourceTest.java](file:///Users/fyb/Desktop/%E5%A4%A7%E4%B8%89/%E7%A7%BB%E5%8A%A8i%E8%AE%A1%E7%AE%97/project/lightchase%E9%A1%B9%E7%9B%AE/Light-Chase/client-core/src/test/java/com/lightchase/client/field/FloorPoseMathAndManualSourceTest.java)：坐标投影、角度回环、手动 1 m 步进与 `FieldPosePipeline` 集成校验。
