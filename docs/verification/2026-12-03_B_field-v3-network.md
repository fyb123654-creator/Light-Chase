# B 部分 v3（双模式与实地追光）网络与服务端验证记录

日期：2026-12-03；阶段：S0（公共契约）与 S1（B0–B3 独立网络与服务端实现）；状态：已完成并通过独立单元测试、端到端网络集成测试及全量 `checkJvm` 验证。

## 1. 范围与协作边界

本轮依据 [01_共享数据与Java接口](../development/field-chase/01_共享数据与Java接口.md)、[02_B_房间网络与协议](../development/field-chase/02_B_房间网络与协议.md) 与 [05_联调与验收](../development/field-chase/05_联调与验收.md) 完成 B 侧 S0 及 S1 交付：
- **S0（`contracts.field`）**：落地 `ModeProtocol`（`VERSION = 3`）、双模式与实地追光全部枚举、不可变 record DTO、`FieldMapException` 及 B↔A / C↔B 接口。
- **B0（`client-network`）**：新增 `ModeWireCodec` 与 `FieldMapCanonicalizer`，使用严格 JSON framing 与独立 schema/校验逻辑双向编解码 v3 消息；完成全部 `/field-v1/` 样例正反测试及规范哈希校验。
- **B1 / B2（`server`）**：
  - 新增 `FieldPoseTracker` 与 `FieldMatchRuntime`：按服务端单调时间与 500 ms 阈值独立判定位置与警察朝向过期，30 Hz 固定步累加器，250 ms 小偷按住租约超时注入 `intentSeq = 0` 合成释放，FIFO 意图与去重 `dropId`，补步隔离，以及 15 Hz / 关键状态变化快照包装。
  - 在 `LobbyServer` 内提取实例级 `dualMode` 协议分派与模式运行时分派（旧构造默认 v1 保持不变）：支持 `SET_MODE`（仅房主、`LOBBY`）、`SUBMIT_FIELD_MAP`（原子校验编译、规范化 SHA-256 哈希、递增 `fieldRevision`）、`FIELD_POSE` 校验与 `fieldReady` 实时刷新、`SET_READY` 起点圈/朝向门禁、倒计时失效/出圈立即撤回 `LOBBY`、`CLASSIC`/`FIELD` 分派及房主/返厅清图规则。
- **客户端网关与启动入口**：
  - 新增 `ModeWebSocketClientGateway`（及 `ModeRoomStateTracker`、`FieldSnapshotValidator`）实现 `contracts.field.ModeGateway`。
  - 新增 `ModeServerMain` 与 Gradle 任务 `:server:runModeServer`（默认端口 8080，支持传参端口或 `PORT` 环境变量；待 A 侧交付 `FieldDataFiles` / `DefaultFieldGeometryService` / `DefaultFieldMatchEngineFactory` 后即可直接启动联调）。

**严格保持未修改范围：**
- 未改动 A 的 `game-core`、`game-data`（测试中通过 `FakeFieldGeometryService` 与桩 `FieldMatchEngine` 独立验证）；
- 未改动 C 的 `app`、`client-core`；
- 完整保留 v1（`LobbyServer` 默认构造、`WebSocketClientGateway`、`:server:run`）与 R3 v2（`V2LobbyServer`、`V2WebSocketClientGateway`、`:server:runV2Server`）。

---

## 2. 新增与修改文件

### 2.1 `contracts`（S0 公共契约，44 个源文件）
位于 `contracts/src/main/java/com/lightchase/contracts/field/`：
- 协议与枚举：`ModeProtocol`、`GameMode`、`PoseStatus`、`AimStatus`、`FieldBlock`
- 几何与地图 DTO：`PointMm`、`PointM`、`DoorGap`、`Wall`、`RoleStart`、`MaterialSite`、`ExitSite`、`FieldMapDraft`、`OpaqueBand`、`FieldGeometry`、`FieldMap`、`FieldRules`
- 房间与视图 DTO：`FieldReady`、`ModeRoomPlayer`、`ModeRoomState`、`FieldSelf`、`PoliceBlip`、`FieldBeam`、`MaterialOrigin`、`FieldGround`、`FieldTarget`、`FieldInteraction`、`FieldThief`、`FieldPlayerView`、`FieldSnapshot`
- 位姿、意图与步 DTO：`FieldPoseBody`、`FieldIntentBody`、`FieldLivePose`、`FieldIntent`、`FieldStepInput`、`FieldStepResult`
- 异常与接口：`FieldMapException`、`FieldGeometryService`、`FieldMatchEngineFactory`、`FieldMatchEngine`、`FieldPoseFrame`、`FieldIntentFrame`、`ModeGateway`、`ModeGatewayListener`

### 2.2 `client-network`
| 文件 | 说明 |
|---|---|
| `client-network/src/main/java/com/lightchase/network/FieldMapCanonicalizer.java` | 规范化 `FieldMapDraft` 并计算 SHA-256 指纹 |
| `client-network/src/main/java/com/lightchase/network/ModeWireCodec.java` | Protocol v3 双向严格 JSON 编解码与角色视图防泄露校验 |
| `client-network/src/main/java/com/lightchase/network/ModeRoomStateTracker.java` | 双模式 `ROOM_STATE` 修订、hash、房主与阶段校验 |
| `client-network/src/main/java/com/lightchase/network/FieldSnapshotValidator.java` | `FIELD_SNAPSHOT` 匹配房态及角色隔离语义校验 |
| `client-network/src/main/java/com/lightchase/network/ModeWebSocketClientGateway.java` | 实现 `ModeGateway` 的 v3 双模式客户端网关 |
| `client-network/src/test/java/com/lightchase/network/ModeWireCodecTest.java` | B0 样例编解码、规范哈希及反例隔离测试（4 项） |
| `client-network/src/test/java/com/lightchase/network/ModeWebSocketClientGatewayTest.java` | 网关边界、地址/未连保护及快照防泄露测试（2 项） |

### 2.3 `server` 与构建配置
| 文件 | 说明 |
|---|---|
| `server/src/main/java/com/lightchase/server/FieldPoseTracker.java` | 连接级 `poseSeq` 水位、位姿/朝向独立过期及起点圈门禁 |
| `server/src/main/java/com/lightchase/server/FieldMatchRuntime.java` | 30 Hz 实地步进运行时、租约超时合成释放、FIFO 意图与补步隔离 |
| `server/src/main/java/com/lightchase/server/LobbyServer.java` | 增加 `dualMode(...)` v3 双模式协议与房间状态机支持，保持既有 v1 构造不变 |
| `server/src/main/java/com/lightchase/server/ModeServerMain.java` | v3 双模式服务入口（启动时反射加载 A 侧实地规则与引擎实现） |
| `server/build.gradle` | 新增 `:server:runModeServer` 任务与共享测试样例资源目录 |
| `server/src/test/java/com/lightchase/server/FieldTestFixtures.java` | 测试样例加载与假几何服务 |
| `server/src/test/java/com/lightchase/server/ModeRoomServerTest.java` | B1 房间权属、换图、版本、起点就绪与倒计时撤回测试（2 项） |
| `server/src/test/java/com/lightchase/server/FieldMatchRuntimeTest.java` | B2 角色约束、独立过期、租约释放、补步与早期超时测试（2 项） |
| `server/src/test/java/com/lightchase/server/ModeNetworkIntegrationTest.java` | B3 双 `ModeWebSocketClientGateway` 真 socket 经典回归 + 实地全生命周期集成测试（1 项） |

---

## 3. 验收与验证证据

- **共享样例校验**：
  `node docs/development/fixtures/field-v1/verify-fixtures.cjs` → `PASS: field fixtures, canonical hash, geometry vectors and role views`
- **B0–B3 定向测试**：
  - `ModeWireCodecTest`：4 项通过（验证 `map-draft.json` 规范 SHA-256 `390d54b45cd2e7de0c081494210b8b90a6649a26d90d0919a734edb28fdf5f1b`，以及所有正反样例）
  - `ModeWebSocketClientGatewayTest`：2 项通过
  - `ModeRoomServerTest`：2 项通过
  - `FieldMatchRuntimeTest`：2 项通过
  - `ModeNetworkIntegrationTest`：1 项通过（真 socket 覆盖 `CLASSIC` 回归 + `FIELD` 换模式、推图、准备、30Hz `tick=0` 快照、交互、7200 tick 超时结算与返厅清图）
- **全量 JVM 回归**：
  `./gradlew checkJvm --rerun-tasks --console=plain`（`BUILD SUCCESSFUL`，25 个任务全绿，合计 **646 项测试全部通过，0 跳过 / 0 失败 / 0 错误**）：
  - `:contracts:test`：8 项通过
  - `:game-data:test`：44 项通过
  - `:game-core:test`：192 项通过
  - `:client-network:test`：158 项通过（含新增 B 侧 v3 测试 6 项）
  - `:server:test`：152 项通过（含新增 B 侧 v3 测试 5 项）
  - `:client-core:test`：92 项通过
