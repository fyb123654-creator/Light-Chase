# B 部分经典增量网络与契约交接记录

日期：2026-12-08。基线：`f581269`（`main`）。

本记录对应经典单路径增量升级中成员 B（`contracts`、`client-network`、`server`）的 JVM 实现与验证。未修改 A 侧（`game-core`、`game-data`）与 C 侧（`client-core`、`app`）代码；实地追光（`field` / v3 双模式）保持原有功能与测试通过。

## 实现范围

- **共享契约升级**：
  - `Protocol.VERSION` 升至 `2`。
  - 新增 `ActionState`（`PENDING` / `SUCCEEDED` / `FAILED` / `TIMED_OUT` / `CANCELLED`）与 `ActionStatus`。
  - `ClientGateway` 新增 `default void useItem(int slot, String expectedItemId)`；`GatewayListener` 新增 `default void onAction(ActionStatus status)` 与 `default void onEvent(PublicEvent event)`。
  - 移除 `PlayerView`、`ActorPose`、`VisibleOpponent`、`ThiefPrivate`、`InteractionView`、`InteractionTarget` 中新增字段的 `transient` 兼容桥；将已弃用的 `ThiefPrivate.interaction` 设为 `transient`（线上 JSON 严格剔除，Java 侧保留至 C 迁移完成）。
- **线格式校验与样例**：
  - `MessageSchema`、`BodyValidator`、`SnapshotValidator` 支持 `INPUT.aimRad`、`USE_ITEM`、`ACTION_RESULT`、`PUBLIC_EVENT`、`a:<actionId>` 前缀校验及与普通控制请求隔离、`inventory` 双槽可空元素、12 个 `InteractionBlock` 枚举、角色 `aimRad`/`beam` 对称校验、`effects` 同类唯一及 `transits` 上限（<=1）。
  - 更新 `client-network/src/test/resources/protocol/*.json` 为 v2 结构，重写 `DocumentedProtocolTest` 以校验 [fixtures/v2](../development/fixtures/v2/README.md) 全部 15 份线格式样例与 `ClientGateway` 新接口编译。
- **客户端网关（`WebSocketClientGateway`）**：
  - 贯通 `aimRad` 20Hz 发送（同一发送间隔内短暂非空瞄准不因随后 `null` 帧丢失，租约过期置 `null`，小偷强制发送 `null`）。
  - 实现 `useItem(slot, expectedItemId)`：本地前置检查（`RUNNING`、已连接、非 `SUSPECT`、`slot` 0/1、非空 ID <=64）失败走 `onError` 且不分配 `actionId`；合法时按局从 1 递增分配 `actionId`、先回调 `PENDING`、以 `requestId="a:"+actionId` 发送 `USE_ITEM`、不触发 `onControl`、5 秒超时回调 `TIMED_OUT/ACTION_TIMEOUT` 并关闭连接、断开或切局回调 `CANCELLED/CONNECTION_CLOSED`、`ACTION_RESULT` 与对应 `ERROR` 单终态收口。
  - 转发 `PUBLIC_EVENT` 至 `onEvent` 并按 `matchId + eventId` 去重。
- **服务端（`MatchRuntime` / `LobbyServer`）**：
  - `MatchRuntime` 校验 `aimRad` 范围与小偷 `null` 约束、租约过期清零移动与置 `aimRad=null`、允许警察 `interactHeld` 拾道具（仍拒绝 `drop`）、实现 `USE_ITEM` 在途合并/每玩家 128 条有序缓存重放/`ACTION_ID_REUSED`/`STALE_ACTION`、透传完整 20 参 `PlayerView`、以及终局或中止时未消费队列动作以 `MATCH_ENDED` 收口。
  - `LobbyServer` 路由 `USE_ITEM`（走 `fail` 不污染控制缓存 `session.results`，计入 60/s 局内动作限流）、将 `ACTION_RESULT` 可靠单播给提交玩家、将 `PUBLIC_EVENT` 可靠广播给双方。
  - 新增 `GatewayClassicExtensionTest`、`ActionStatusTest`、`ClassicNetworkIntegrationTest`（真实 WebSocket + `WebSocketClientGateway` + `LobbyServer` + `V1EngineFactory` + `DataFiles.bundledExtension()`）。

## 验证命令与结果

在最后一次编辑后执行：

```bash
./gradlew checkJvm :app:assembleDebug :server:installDist --console=plain
```

实际结果：
- `BUILD SUCCESSFUL`
- JVM 全量测试共 **786** 项通过，**0** 失败、**0** 错误、**0** 跳过：
  - `contracts`: 12 项
  - `game-data`: 49 项
  - `game-core`: 188 项
  - `client-core`: 234 项
  - `client-network`: 155 项
  - `server`: 148 项
- `:app:assembleDebug` 与 `:server:installDist` 均构建成功。

## 交接要点

- **对 C 侧接入**：
  - `ClientGateway.useItem`、`GatewayListener.onAction` / `onEvent` 当前带有 `default` 空实现；C 在 `FakeGateway` 与 `LightChaseApp` 覆写实现即可接通。
  - 线上 `SNAPSHOT` JSON 已按 [02 接口契约第 13.4 节](../development/02_接口契约.md) 使用顶层 `PlayerView.interaction`，不再携带 `thief.interaction`；待 C 侧停止读取 `ThiefPrivate.interaction` 且 A 侧移除相关旧测试引用后，可删除该 `@Deprecated transient` 过渡字段。
- **默认服务端入口**：
  - `ServerMain` 当前仍保持加载 `DataFiles.bundled()`（v1 地图），未在 C 完成扩展 HUD 前直接切换为 `DataFiles.bundledExtension()`；B/C 联合联调扩展玩法时切为 `DataFiles.bundledExtension()` 即可使用同一 `LobbyServer`（`Protocol.VERSION = 2`）运行。

## 未做 / 待联调

- 尚未将 `ServerMain` 默认配置切换为 `DataFiles.bundledExtension()`（待 B/C 联合切换阶段）。
- 尚未进行 C 侧真机 / 双模拟器扩展玩法整局验收（`J5` / `J6`，待 C 完成 HUD 与触控接入后联合验证）。
