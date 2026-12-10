# main × v3 架构迁移交接

## 集成进展

- Phase 3B 已统一为协议 v5。两种模式通过 `WireCodec` 处理同一包络，房间广播使用 `RoomSnapshot`，经典输入和 FIELD 位姿继续按当前房间模式分发。首次创建房间时可以指定模式，加入已有房间时由服务器返回当前模式。
- Phase 4 的 Android 联机路径共用 `WebSocketClientGateway` 和一套连接、房间与结算状态。场地绘制、双端确认和 Android ARCore 位姿源继续使用现有实现。
- Phase 5 的生产服务端只从 `:server:run` 启动。旧 FIELD 引擎及旧经典房间投影仅用于测试对照。FIELD 保留专用位姿和意图租约调度，与 CLASSIC 一起进入共享规则核心。

### 2026-12-10 验收

- `checkJvm`、`:app:assembleDebug`、`:app:lintDebug` 和 FIELD JSON 样例校验均通过。JVM 联机回归覆盖 CLASSIC 抓捕、撤离、5400 tick 超时和重赛，以及 FIELD 场地流程和对局结算。
- 双 Android 模拟器完成 CLASSIC 抓捕、结算和双方返回大厅。FIELD 使用手动位姿回退，完成矩形边界与一面墙的绘制、同伴预览与逐阶段确认、地图发布、二次准备、三次标记结算及双方返回大厅。两人再次准备后进入新的边界绘制流程。
- FIELD 复测修复了边界描点混入初始定位、墙体收笔误要求闭合、确认阶段丢失预览和 FIELD 页面无法退出的情况。
- ARCore 真机定位、实地步行描绘和双真机联机仍待设备验收。

以下保留 `e2a271a` 阶段交接记录。当前协议与操作见 [v5 房间与网络协议](../field-chase/02_B_房间网络与协议.md) 和 [联调与验收](../field-chase/05_联调与验收.md)。

- 交接日期：2026-12-09
- 当前分支：`integration/v3-architecture`
- 当前提交：`e2a271a`
- 基线：`origin/main` `63972ee`
- 工作树：`C:\Users\24938\Desktop\Light-Chase\.worktrees\integration-v3`

这份文档面向**零记忆接手**：先读第 0、1、2 节，再按第 7 节开始。不要从 v3 或 main 直接 merge。

---

## 0. 一句话结论

main 的 **UI、场地绘制、确认流程、ARCore 都保留**；v3 的**共享规则核心、FIELD 位姿驱动、单 server 入口**已经逐步移植进来。

现在还剩三块：

1. **Phase 3B：统一协议版本和传输层**
2. **Phase 4：统一客户端入口/网关，保留 main UI**
3. **Phase 5：清理旧双引擎/双入口并做完整验收**

---

## 1. 最终目标

同一个游戏、两个模式：

- `CLASSIC`：经典手机模式
- `FIELD`：现实世界模式

要求：

- 一个 App
- 一个大厅/房间生命周期
- 一个服务端入口
- 一套共享的保护、结局、物资、交互规则
- CLASSIC 和 FIELD 都能完成一局
- main 现有 UI、场地绘制、确认、ARCore 不能丢

已确认的 FIELD 手感：

- FIELD 一局 **7200 ticks / 4 分钟**
- FIELD 观察范围是**圆形**
- FIELD 光束被墙/失效位姿/无瞄准打断时，进度**直接清零**
- CLASSIC 的 5400 ticks 和光束逐 tick 衰减**保持不变**

---

## 2. 分支地图（不要搞混）

| 分支/位置 | 内容 | 用途 |
|---|---|---|
| `origin/main` @ `63972ee` | 完整 main：经典 + FIELD UI/绘制/ARCore，旧双引擎/双入口 | 最终要改造成 unified 的基线 |
| `integration/v3-architecture` @ `e2a271a` | 当前集成分支；Phase 1/2A/2B/3A 已提交 | **从这里继续干** |
| `v3` @ `1396f8b` | 从经典 v1 重新长出的 V3 架构分支，UI 很少 | 只作参考，不要直接 merge |
| `v1-base` @ `7b4803c` | 纯经典 v1 | 历史基线 |
| `v2-classic` @ `3521bbd` | 经典 v2 快照 | 历史参考 |
| `archive/pre-v1-reset-253558d` | 旧 main 备份 | 归档 |

### 为什么不能直接 merge

`v3` 是基于较旧 v1 客户端做的。`git diff main..v3` 会显示它删掉大量 main 的 UI/field 文件。直接 merge 会：

- 覆盖 main 的新 UI；
- 丢场地绘制/确认/ARCore；
- 把旧 `ModeServerMain`/旧 `FieldMatchState` 带回来；
- 制造大量冲突。

只允许**选择性移植**。

---

## 3. 已完成阶段

### Phase 1：共享经典规则核心

提交：`9c196ce`

新增：

- `game-core/.../game/core/ProtectionTracker`
- `MatchOutcomeResolver`
- `MatchWorld`
- `ClassicMatchWorld`

修改：

- `game/MatchState`
- `game/ViewProjector`

行为：

- 经典保护窗口、结局优先级、几何访问都走共享类；
- main 原有的 interaction block/status、mark 衰减、结果时机和 view 输出保留；
- 仍有一个 `protection` 兼容镜像字段供 `V1MatchEngine` 的 visibility 广播使用。

### Phase 2A：FIELD 数据桥接

提交：`60e7014`

新增：

- `game/field/FieldMatchWorld`
- `FieldLayout`
- `FieldMatchBridge`
- `game/FieldMatchDriver`

作用：

```text
main FieldMap/FieldRules
  -> FieldMatchBridge
  -> MapDefinition / RuleConfig / FieldMatchWorld
  -> shared MatchState / FieldMatchDriver
```

### Phase 2B1：确认的 FIELD 行为

提交：`145cf76`

- `MatchState` 的安全时长上限放宽到 **21600 ticks**，经典数据仍 5400，FIELD 7200 不截断
- `FieldMatchWorld.inViewRect` 改为圆形观察
- `FieldMatchDriver` 的无效/被挡/无瞄准 beam 进度改为 **0**
- 新增大量 FIELD/legacy parity 测试

### Phase 2B2：FIELD 视图适配并切换工厂

提交：`525c100`

新增：

- `game/FieldMatchEngineAdapter`

修改：

- `DefaultFieldMatchEngineFactory` 返回 adapter

结果：

- main 的 FIELD 规则实际跑在共享 `MatchState` 上；
- 仍输出 main 的 `FieldPlayerView` / `FieldSnapshot`；
- 旧 `FieldMatchState`/`FieldInteractionState`/`FieldViewProjector` 暂时保留，作为 parity 参考；
- 逐拍 parity 测试覆盖 capture、保护窗、墙体、stale pose、取货/交付/逃脱、drop、超时、departure、abort。

剩余差异只有共享核心的**1e-6 m 边界容差**，现有 fixture 触不到。

### Phase 3A：单 server、单端口兼容两套协议

提交：`e2a271a`

- `ServerMain` 现在是唯一生产入口
- 一个 `LobbyServer`、一个端口
- 同一端口接受：
  - 经典 `Protocol.VERSION=4`
  - FIELD/双模式 `ModeProtocol.VERSION=3`
- `Session` 首帧协商协议族，之后固定
- 经典回 `RoomState`，FIELD 回 `ModeRoomState`
- 房间带协议族，跨族 JOIN 返回 `INCOMPATIBLE_PROTOCOL`
- `ModeServerMain` 改为弃用别名
- `runModeServer` 保留为兼容任务，但底层已是同一个 server
- 新增 `SinglePortDualProtocolTest`

---

## 4. 当前架构（重要）

### 服务端

```text
ServerMain
  -> LobbyServer (dual-mode / one port)
       -> Session.family = CLASSIC(4) | MODE(3)
       -> classic: WireCodec + RoomState + MatchRuntime/V1Engine
       -> field:  ModeWireCodec + ModeRoomState + FieldMatchRuntime
                       -> DefaultFieldMatchEngineFactory
                            -> FieldMatchEngineAdapter
                                 -> FieldMatchDriver
                                      -> shared MatchState
```

注意：**server 入口统一了，但内部仍是两套 codec/状态投影**，这是 Phase 3B 要收敛的。

### FIELD 规则

```text
FieldMap/FieldRules
  -> FieldMatchBridge
  -> shared MatchState + FieldMatchWorld
  -> FieldMatchDriver
  -> FieldMatchEngineAdapter (legacy FieldPlayerView)
```

### CLASSIC 规则

```text
V1MatchEngine
  -> MatchState
  -> ClassicMatchWorld
  -> ProtectionTracker / MatchOutcomeResolver
```

---

## 5. 当前没做的部分

### Phase 3B：统一协议和传输层

目标：

- 不再维护 `Protocol=4` + `ModeProtocol=3` 两套客户端协议
- 统一为一个协议版本（建议 **5**）
- 一个 envelope / 一个 codec 主线
- 保留模式专属消息体，但不再按协议族分两套 session/codec
- 服务端 `LobbyServer` 里的 `ProtocolFamily` 兼容分支最终删除

建议做法：

1. 新建统一协议版本常量（如 `Protocol.VERSION=5`），保留 `gameMode` 字段。
2. 以 `ModeWireCodec` 为基础合并 `WireCodec` 的经典 schema。
3. 把经典 `RoomState` 和 field `ModeRoomState` 收敛为一个 `RoomSnapshot`，或让统一 envelope 按 mode 承载不同 body。
4. 更新服务端 `LobbyServer`：一个 codec、一个协议版本、一个房间状态；不再按 session family 分叉。
5. 更新 `client-network` 的两个 gateway，最终保留一个。
6. 保留经典和 FIELD 的现有消息语义。

风险最高；必须一边改一边跑经典和 FIELD 测试。

### Phase 4：客户端统一

当前：

- 经典：`ClientGateway` + `WebSocketClientGateway` + 经典 listener
- FIELD：`ModeGateway` + `ModeWebSocketClientGateway` + mode listener
- `LightChaseApp` 内有两套 listener 分支

目标：

- 一个连接生命周期
- 一个 gateway/session
- 一个大厅 → 房间 → 对局 → 结算流程
- 保留 main 的：
  - `ConnectView`
  - `PageChrome`
  - `UiHitTest`
  - `FieldDemoPage`
  - 场地绘制/确认/预览
  - ARCore/Android 位姿源
- 不要移植 v3 的最小 `FieldMatchView`

### Phase 5：清理与验收

删除：

- `ModeServerMain`
- `FieldMatchRuntime`（如果已并入统一 runtime）
- 旧 `FieldMatchState` / `FieldInteractionState` / `FieldViewProjector`
- 独立 `ModeGateway` / 兼容协议族分支
- `runModeServer` 兼容任务（最后再删）

保留：

- `contracts.field` 中真正 field 专属的几何/地图/位姿/绘制 DTO
- 场地编辑
- ARCore
- field 渲染

做完：

- 全量 `checkJvm`
- `:app:assembleDebug`
- 两台模拟器：经典完整一局 + FIELD 完整一局
- 场地绘制/确认/ARCore 真机验收
- 更新文档

---

## 6. 已确认、不能改的行为

| 行为 | 结论 |
|---|---|
| FIELD 时长 | 7200 ticks，不截断 |
| 经典时长 | 5400 ticks，不变 |
| FIELD 观察范围 | 圆形 |
| CLASSIC 视野 | 矩形 |
| FIELD beam 中断 | 直接清零 |
| CLASSIC beam 中断 | 逐 tick 衰减 |
| main UI/field 绘制/ARCore | 保留，不能换回 v3 最小 UI |
| 房间模式 | 由房间决定，不混 CLASSIC/FIELD |
| 协议族 | 目前隔离；Phase 3B 才能合 |

---

## 7. 零记忆上手顺序

### 第一步：确认环境

```powershell
cd C:\Users\24938\Desktop\Light-Chase\.worktrees\integration-v3
git status
git log --oneline -8
.\gradlew.bat checkJvm --console=plain
```

当前应为干净工作树、`e2a271a`，`checkJvm` 通过。

### 第二步：读代码

按顺序：

1. `game-core/.../game/core/ProtectionTracker.java`
2. `MatchOutcomeResolver.java`
3. `MatchWorld.java`
4. `ClassicMatchWorld.java`
5. `game/FieldMatchDriver.java`
6. `game/field/FieldMatchBridge.java`
7. `game/FieldMatchEngineAdapter.java`
8. `game/field/DefaultFieldMatchEngineFactory.java`
9. `server/ServerMain.java`
10. `server/LobbyServer.java` 的 ProtocolFamily / receive / transmit / sendRoom
11. `client-network/.../WebSocketClientGateway.java`
12. `client-network/.../ModeWebSocketClientGateway.java`
13. `client-core/.../LightChaseApp.java` 的两套 listener

### 第三步：先做 Phase 3B

不要先动 UI。先统一协议，再改客户端入口。

推荐拆成两个提交：

- **3B-1**：统一协议常量/envelope/codec，服务端能同时/统一处理旧经典消息与新消息
- **3B-2**：服务端删除 per-session 协议族分叉，房间状态统一

### 第四步：再做 Phase 4

- 新建统一 gateway/session
- 经典和 FIELD 页面都从同一个 session 获取状态
- 保留 main 的 UI 组件，不改页面视觉

### 第五步：最后清理

等两模式都跑通再删旧类，避免中途失去回退参考。

---

## 8. 测试与验收

当前基线：

```powershell
.\gradlew.bat checkJvm --console=plain
```

历史结果：

- `game-core`：211 tests
- `server`：154 tests
- 全量 `checkJvm`：通过
- Phase 2 的 field parity 测试全部通过
- Phase 3A 的 `SinglePortDualProtocolTest` 通过

最终验收还必须包含：

- `:app:assembleDebug`
- 两台模拟器（经典 + FIELD）
- 场地绘制/确认
- ARCore 真机
- 结果页/返回大厅/重赛

---

## 9. 重要文件索引

### 共享核心

- `game-core/src/main/java/com/lightchase/game/core/ProtectionTracker.java`
- `.../MatchOutcomeResolver.java`
- `.../MatchWorld.java`
- `.../ClassicMatchWorld.java`

### FIELD 桥接/适配

- `game-core/src/main/java/com/lightchase/game/field/FieldMatchBridge.java`
- `.../FieldLayout.java`
- `.../FieldMatchWorld.java`
- `game-core/src/main/java/com/lightchase/game/FieldMatchDriver.java`
- `game-core/src/main/java/com/lightchase/game/FieldMatchEngineAdapter.java`
- `game-core/src/main/java/com/lightchase/game/field/DefaultFieldMatchEngineFactory.java`

### 服务端

- `server/src/main/java/com/lightchase/server/ServerMain.java`
- `.../LobbyServer.java`
- `.../ModeServerMain.java`（弃用别名）
- `.../FieldMatchRuntime.java`（旧 field 生命周期，Phase 5 清理）
- `server/src/test/java/com/lightchase/server/SinglePortDualProtocolTest.java`

### 客户端（下一阶段重点）

- `client-network/.../WebSocketClientGateway.java`
- `client-network/.../ModeWebSocketClientGateway.java`
- `client-core/.../LightChaseApp.java`
- `client-core/.../ConnectView.java`
- `client-core/.../FieldDemoPage.java`
- `app/.../AndroidFieldPoseSource.java`

---

## 10. 坑和注意事项

1. **不要直接 merge v3**。只做选择性移植。
2. **不要用旧的 `FieldMatchState` 替换 adapter**；factory 已经指向共享 adapter。
3. **经典行为不能被 FIELD 行为污染**：
   - 时长 5400 不变；
   - 矩形视野；
   - beam 逐 tick 衰减。
4. **FIELD 行为也不能回退**：
   - 7200；
   - 圆形观察；
   - beam 清零。
5. `MatchState` 有 `protection` 兼容镜像字段，`V1MatchEngine` 还在读。清理时要一起改。
6. 旧 `FieldMatchState` 仍在 test parity 中使用，Phase 5 才能删。
7. `ModeServerMain` 目前仍是弃用别名，`runModeServer` 仍存在；Phase 5 再删。
8. 当前桌面主工作区 `C:\Users\24938\Desktop\Light-Chase` 有未提交的旧 WIP，**不要覆盖**；所有工作都在 `.worktrees\integration-v3`。
9. `v3` 分支是架构参考，不是可直接发布的 UI。
10. 协议族当前隔离，经典和 FIELD 客户端不能同房；Phase 3B/4 解决。

---

## 11. 当前交接结论

可以直接从以下状态继续：

```text
分支：integration/v3-architecture
提交：e2a271a
工作树：.worktrees/integration-v3
下一步：Phase 3B（统一协议）
```

不要重新开始，不要 reset main，不要 merge v3。
