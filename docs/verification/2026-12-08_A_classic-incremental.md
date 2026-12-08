# A 部分经典增量规则交接记录

日期：2026-12-08。基线：`06d161f`。分支：`codex/a-classic-incremental`。

本记录对应 A7–A12 的 JVM 实现与验证。默认 v1 地图、协议版本、服务端入口和 Android 页面未切换；B/C 仍按各自阶段接入。

## 实现范围

- 独立瞄准：警察 `aimRad` 与移动 `headingRad` 分离，空瞄准保持上次角度。
- 双槽道具：同类可占两槽，满槽保留地面；动作结果按 `actionId` 去重并缓存。
- 加速/光照强化：真实影响有效速度/光照距离，同类效果未到期拒绝且不扣槽。
- 护盾：清照射累计、取消交互、`max` 合并真隐身截止，不延长标记免疫截止。
- 卡与通道：独立卡槽、入口解锁、错卡不消耗、必须释放重按后才进入。
- 单向传送：可携任务物资、过程禁移动/交互/道具、不参与地表照射，落地恢复地表并公开光球事件。
- 投影：同一 `PlayerView` 模型包含库存、效果、顶层交互、公开道具/卡/通道/传送，以及按角色过滤的私有字段。

## 验证命令与结果

```powershell
.\gradlew.bat :contracts:test :game-data:test :game-core:test --console=plain
```

结果：contracts 8 项、game-data 49 项、game-core 188 项，均 0 失败/错误。

```powershell
.\gradlew.bat checkJvm --console=plain
```

结果：全量 769 项通过，0 失败/错误（contracts 8、game-data 49、game-core 188、client-core 234、client-network 146、server 144）。

```powershell
.\gradlew.bat :app:assembleDebug --console=plain
```

结果：`BUILD SUCCESSFUL`，生成 `app/build/outputs/apk/debug/app-debug.apk`。

## V2 原型收敛

本次同时删除了独立 V2 原型：`contracts.v2`、`game-core` 的 V2 引擎/校验/视图、`V2DataFiles`、V2 服务器运行时/入口、V2 网关/Codec 以及对应测试，共 84 个文件。可复用的 `DualStick` 和 `ItemSlots` 已改接基础 `contracts` 后保留；其余 V2 页面/HUD 壳不再位于主线。Git 历史仍可回溯原实现和验证记录。

## 交接要点

- 扩展配置入口：`DataFiles.bundledExtension()`；默认 `DataFiles.bundled()` 不变。
- 地图/规则完整构造器：`MapDefinition` 的 item/card/portal 列表；`RuleConfig` 的 10 个扩展值。
- 测试替身：`TestMaps.extensionMap(...)`、`TestMaps.extensionRules()`。
- 新增 A 测试：`V1AimTest`、`V1ItemTest`、`V1ShieldTest`、`V1PortalTest`、`V1CandidatePriorityTest`、`V1TransitTest`、`V1ExtendedViewTest`、`V1NewMatchTest`；数据侧 `ExtendedDataFilesTest`。
- 兼容桥：新增 A 字段暂标记 `transient`，旧 `BodyValidator` 跳过 transient 字段；B 迁移 wire schema 时一起去掉 transient 和旧 `ThiefPrivate.interaction`。旧构造器保持源码兼容。
- 未改 `Protocol.VERSION`、`ClientGateway`、`WireCodec`、`LobbyServer`、`MatchRuntime`、Android 页面；B/C 接入见[经典对局接入示例](../development/15_经典对局接入示例.md)。

## 未做

- 未做 Android 双端/真机 AIM 验收（C 阶段）。
- 未切换默认地图、协议版本或正式服务端入口（B/C 联合阶段）。
- 未把新增 A 字段接上正式 v2 wire；B/C 迁移时去掉 `transient` 兼容桥并切换协议版本。
