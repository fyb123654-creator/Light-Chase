# Light Chase V2 FIELD — 下一轮开发交接文档

## 0. 下一轮唯一目标

**让 V2 FIELD（真实场地模式）完整跑通一局。**

从两台客户端进入房间开始，依次完成：

1. 选身份
2. 双方 READY
3. 画边界
4. 双方确认边界
5. 画墙体
6. 双方确认墙体
7. 回到 READY，双方再次 READY
8. 倒计时
9. 正式对局
10. 分出结果

当前只验证到“能连接、能进 READY 大厅、能进入场地绘制页”，**完整对局还没有真正跑完过**。

---

## 1. 仓库与构建

- 仓库：`C:\Users\24938\Desktop\Light-Chase`
- 分支：`main`
- 当前最新提交：`a211691 feat(field): ready before drawing and follow the live pose`
- 远端：`origin/main` 已推送
- Java 17 / Gradle wrapper `gradlew.bat`
- Android `compileSdk 37`、`targetSdk 37`、`minSdk 26`

最新 APK：

```text
C:\Users\24938\Desktop\LightChase-latest.apk
SHA256: 3BB70D522C39A1EC06661EA535765DA3E9DE66B5A5512DD3C00D0F72AED15F0D
```

桌面只保留这一个 APK。

---

## 2. 两种模式不要混

| 模式 | 客户端 GAME | 服务端入口 | 协议 |
|---|---|---|---|
| 经典手机模式 | `V1 CLASSIC` | `com.lightchase.server.ServerMain` | `Protocol.VERSION = 2` |
| 真实场地模式 | `V2 FIELD` | `com.lightchase.server.ModeServerMain` | `ModeProtocol.VERSION = 3` |

**V2 FIELD 连到经典 `ServerMain` 一定 `VERSION_MISMATCH`。**

启动双模式服务端：

```powershell
.\gradlew.bat :server:runModeServer --args="8080"
```

或在 Android Studio 运行：

```text
com.lightchase.server.ModeServerMain
```

看到下面这行才算对：

```text
Light Chase v3 dual-mode server listening on ws://0.0.0.0:8080/game
```

---

## 3. 当前已经修掉的问题

### 3.1 经典模式小偷第一帧闪退

根因：网络 JSON 中 `ThiefPrivate.interaction` 是 transient，客户端却直接解引用。

已改：

- `client-core/.../ActionButton.java`
- `client-core/.../LightChaseApp.java`

改为读取顶层 `PlayerView.interaction`，并补 null 判断。

### 3.2 Android 上 `BAD_MESSAGE`

根因：

- Java record 在 JVM 测试里 `Class.isRecord() == true`
- Android D8 脱糖后变成普通 class，`isRecord() == false`
- 旧代码 fallback 只读 public 字段，record 字段是 private
- `expected = []`，服务器发来的 17 个 `ROOM_STATE` 字段被判定为“多余字段”
- 客户端自己关闭 socket，表现为 `BAD_MESSAGE`

已改：

- `client-network/.../ModeWireCodec.java`
- 改为读取 `getDeclaredFields()`，不再依赖 `isRecord()`

这是 V2 FIELD 之前一直进不去联网大厅的直接原因。

### 3.3 ARCore 一打开就跳应用商店

根因：`AndroidLauncher.onResume()` 无条件初始化 ARCore。

已改：

- `app/.../AndroidFieldPoseSource.java`
- `app/.../AndroidLauncher.java`

现在：

- 启动 App 不初始化 ARCore
- 只有真正开始场地绘制/跟踪时才初始化
- 没有安装 ARCore 时不跳商店，直接 `POSE: MANUAL`
- 有 ARCore 且授予相机权限才走真实位置

### 3.4 SET_MODE 发得太早

根因：连接后 socket 还没 welcomed/joined 就发 `SET_MODE`，造成 `NOT_CONNECTED`。

已改：

- `client-core/.../LightChaseApp.java`

现在收到第一条 `ROOM_STATE`、确认自己是 host 后才发 `SET_MODE FIELD`。

### 3.5 选 V2 FIELD 却进了离线模式

已改：

- 选择 `V2 FIELD` 时自动把 `MODE` 切到 `LAN`
- `connect()` 中只要 `fieldMode == true`，强制走 LAN 网关

### 3.6 V2 FIELD 进房后空白

根因：

- `page()` 在 `LOBBY` 返回经典大厅页
- 经典大厅读取 `room`，field 模式只有 `fieldRoom`
- `room == null`，所以只画出背景和两条线

已改：

- 收到 `ModeRoomState` 时同步构造一份经典 `RoomState`
- `setupStage == NONE / READY` 显示 READY 大厅
- 真正绘制阶段显示 `Page.FIELD`

### 3.7 READY 前直接开始画图

根因：`seedFieldSetupIfReady()` 只要房间里有 2 个成员就进入 `BOUNDARY_DRAWING`。

已改：

- 服务端 `server/.../LobbyServer.java`
- 必须满足：
  - 两名玩家
  - 双方都选择身份
  - 两个身份不同
  - 双方都 READY
- 才进入 `BOUNDARY_DRAWING`

第一轮 READY 只要求选身份，不需要已有地图。  
地图生成后 `clearPreparation()` 会清空 ready，回到大厅；第二轮 READY 才校验真实位置、起点区域、警察朝向。

### 3.8 画图从“点地图”改为“真实位置”

已改：

- `client-core/.../FieldDemoPage.java`

绘制阶段每帧读取：

```java
activePose().latest()
```

- ARCore 可用：用真实位置形成 walking trail
- 小于 100mm 的移动会被丢弃
- 点击地图只保留给：
  - 手动降级模式（模拟器/无 ARCore）
  - 选择、删除墙体
- 地图生成后的大厅阶段也会持续发送 `FIELD_POSE`，供第二轮 READY 校验

---

## 4. 现在的服务端状态机（重要）

### 房间初始

```text
phase = LOBBY
mode = CLASSIC
setupStage = NONE
```

### Host 切 FIELD

```text
mode = FIELD
setupStage = NONE
```

此时不会自动画图，客户端应显示 READY 大厅。

### 双方选身份 + READY

`setReady()` 中：

- 没有 `fieldMap` 时：只检查角色，不检查 pose
- 有 `fieldMap` 时：检查 pose/start zone/aim

第二名玩家 READY 后：

```text
setupStage = BOUNDARY_DRAWING
```

### 画边界

- 服务器选一名 `setupDrawerId`
- drawer 客户端 walking
- `FIELD_DRAW_PREVIEW` 只做展示
- 按 END DRAWING 后进入 `BOUNDARY_CONFIRMING`
- drawer 先确认，peer 再确认
- 然后进入 `WALL_DRAWING`

### 画墙体

- 墙体阶段有 KEEP/DISCARD/DELETE 等操作
- 双方确认后进入 `READY`

### 地图完成后的第二轮 READY

- `fieldMap != null`
- 双方再次 READY
- 服务端 `canStart()` 校验：
  - 两名玩家
  - 角色不同
  - 双方 ready
  - 地图存在
  - 双方 pose valid
  - 在起点区域
  - 警察 aim ready
- 全部满足后 `LOBBY -> COUNTDOWN`
- 倒计时结束进入 RUNNING

---

## 5. 关键文件

### 协议 / 网络

- `contracts/.../field/ModeRoomState.java`
- `contracts/.../field/ModeProtocol.java`
- `client-network/.../ModeWireCodec.java`
- `client-network/.../ModeWebSocketClientGateway.java`

### 服务端

- `server/.../ModeServerMain.java`
- `server/.../LobbyServer.java`
  - `setMode`
  - `setReady`
  - `seedFieldSetupIfReady`
  - `confirmFieldSetup`
  - `submitFieldMap`
  - `startMatch`

### 客户端

- `client-core/.../LightChaseApp.java`
  - `connect()`
  - `page()`
  - `modeListener.onRoom`
  - `submitFieldPoseIfDue`
- `client-core/.../FieldDemoPage.java`
  - `sampleWalkFromPose`
  - `updateNetworkSetup`
  - `runHold`
  - `finishPass`
- `app/.../AndroidFieldPoseSource.java`
- `app/.../AndroidLauncher.java`

### 测试

- `server/src/test/java/com/lightchase/server/ModeRoomServerTest.java`

已按“先角色+READY，再开始画图”的新流程更新，并已单独跑通。

---

## 6. 实机测试步骤

### 网络

电脑连接手机热点时，PC 的局域网 IP 常见为：

```text
10.226.0.42
```

手机和 PC 必须在同一网络。

USB 备用方案：

```powershell
adb reverse tcp:8080 tcp:8080
```

然后客户端 HOST 填 `127.0.0.1`。

### 启动

1. 停掉旧服务端
2. 启动 `ModeServerMain`
3. 两台手机安装最新 APK
4. 打开 App

### 客户端填写

```text
HOST: 10.226.0.42
PORT: 8080
ROOM: DEMO
GAME: V2 FIELD
MODE: 自动变成 LAN
```

### 进入 READY 大厅

两台客户端都应看到：

- POLICE / THIEF 身份卡
- ROOM DEMO
- MAP test-room
- `0 / 2 READY · BOTH MUST READY`

一台选 POLICE，另一台选 THIEF，然后双方 READY。

### 画边界

- 服务器随机选 drawer
- drawer 按真实走动
- 客户端每隔一小段距离记录轨迹
- 回到起点或画够后，按住左下的 `END DRAWING`
- 双方进入 `BOUNDARY_CONFIRMING`
- drawer 先点 CONFIRM，peer 再点 CONFIRM

### 画墙体

- 进入 `WALL_DRAWING`
- 按墙体阶段按钮操作
- 确认后地图生成
- 回到 READY 大厅

### 开始对局

- 双方再次选择/确认角色
- 双方再次 READY
- 服务端校验真实位置、起点、朝向
- 倒计时
- RUNNING

---

## 7. 模拟器测试

当前 AVD：

```text
Pixel_7
Tablet_10
```

启动：

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe" -avd Pixel_7 -port 5554 -no-snapshot -no-audio -no-boot-anim -gpu swiftshader_indirect
& "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe" -avd Tablet_10 -port 5556 -no-snapshot -no-audio -no-boot-anim -gpu swiftshader_indirect
```

模拟器 HOST 填：

```text
10.0.2.2
```

模拟器没有 ARCore，因此显示：

```text
POSE: MANUAL
```

手动降级允许点击地图模拟走动，不能验证真实 ARCore 位置。

---

## 8. 当前已知风险 / 下一轮重点

1. **完整一局还没有真正跑完**
   - 边界确认、墙体确认、第二轮 READY、倒计时、RUNNING、GAME_OVER 都必须逐段验证。
2. **真实 ARCore 位置尚未在实体手机上验证**
   - 需要一台装有 ARCore、授予相机权限的手机；否则一直是 `POSE: MANUAL`。
3. **FieldDemoPage 的 drawer/peer UI 仍需实机确认**
   - drawer 应能走动绘制
   - peer 应只看到预览和等待状态
4. **第二轮 READY 的 pose 链路**
   - 地图生成后客户端在大厅持续发 `FIELD_POSE`
   - 服务端 `setReady` 校验 pose/start zone/aim
   - 这是最可能出问题的一段
5. **服务端 `canStart` 与倒计时**
   - 第二轮 READY 后是否真正进入 COUNTDOWN，需要在两台客户端上确认。
6. **测试覆盖**
   - `ModeRoomServerTest` 已更新并通过
   - 全量 `:server:test` 和客户端测试尚未在最后一次客户端改动后全部重跑
7. **老师仓库**
   - 当前任务只在 `C:\Users\24938\Desktop\Light-Chase`
   - 不要动 `_Group_23_teacher`，除非用户明确要求同步

---

## 9. 调试命令

### 安装 APK

```powershell
adb install -r C:\Users\24938\Desktop\LightChase-latest.apk
```

同版本会提示“已安装相同版本”，选 **重新安装**，不要选“直接打开”。

### 抓客户端异常

```powershell
adb logcat -c
# 复现
adb logcat -d -v brief | Select-String "AndroidRuntime|BAD_MESSAGE|System.err|Exception|lightchase"
```

### 服务端关键日志

```text
[HANDSHAKE]
[ROOM] Player ... joined
[ROOM] Player ... selected role
[ROOM] Player ... set ready
[STATE_TRANSITION] LOBBY -> COUNTDOWN
[STATE_TRANSITION] COUNTDOWN -> RUNNING
```

### 常见错误

| 现象 | 原因 |
|---|---|
| `VERSION_MISMATCH` | V1 连了双模式服，或 V2 连了经典服 |
| `BAD_MESSAGE` | 客户端 wire schema 校验失败；先看 logcat |
| `NOT_CONNECTED` | SET_MODE 发得太早或 socket 已关闭 |
| `ROLE_REQUIRED` | 没选身份就 READY |
| `ROLE_TAKEN` | 两台选了同一身份 |
| `START_NOT_READY` | 第二轮 READY 时 pose/起点/朝向不满足 |
| `POSE: MANUAL` | 没有 ARCore 或相机权限，走手动降级 |
| 空白大厅 / 只有图形 | field room 没镜像到 RoomState，检查 `onRoom` 和 `page()` |

---

## 10. 下一轮建议顺序

1. 启动 `ModeServerMain`
2. 两台客户端 V2 FIELD 进 READY 大厅
3. 分别选 POLICE / THIEF
4. 双方 READY，确认服务端进入 `BOUNDARY_DRAWING`
5. 先只验证边界：
   - drawer 走动
   - END DRAWING
   - 双方 CONFIRM
   - 服务端进入 `WALL_DRAWING`
6. 再验证墙体确认
7. 地图生成后确认回到 READY 大厅
8. 第二轮 READY，确认 COUNTDOWN
9. 倒计时结束确认 RUNNING
10. 完成一局并确认 GAME_OVER

**下一步不要先加新功能，先把这一条链路跑通。**
