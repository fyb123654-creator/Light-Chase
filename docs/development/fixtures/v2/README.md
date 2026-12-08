# R3 / v2 共享期望样例

日期：2026-11-16。字段以 [02 接口契约第 13 节](../../02_接口契约.md)为准。所有消息 JSON 均为完整包络；`scenario-expectations.json` 是 review 用例清单，不是线上消息。

这里的 v2 指经典协议版本。将这些样例用于原 `WireCodec` 升版后的字段校验，并从原经典入口完成联调。15 份消息曾通过原型 `V2WireCodecTest` 的解码与往返检查。示意坐标和时长仅用于解释协议，实际地图、规则与握手哈希由团队共同配置提供。

- `input-police.json`：向右移动、向左照射。
- `use-shield.json`、`action-*.json`：使用槽0护盾与成功回执，及旧实例失败回执。
- `snapshot-*-locked.json`：两角色初始视图、公开地面道具/卡与锁定通道。
- `snapshot-thief-two-shields.json`、`snapshot-thief-shield-refreshed.json`：独立两槽与 max 刷新，不缩短、不增加 marks。
- `snapshot-thief-unlocking.json`、`snapshot-thief-unlocked-release.json`：期望卡实例锁定，解锁与进入分开。
- `event-portal-started.json`、`snapshot-*-transit.json`、`snapshot-police-landed-hidden.json`：事件去重、双方中途恢复光球和落地权限。
- `snapshot-thief-new-match.json`：新局清理与恢复卡/门。

各文件的包络 seq 是独立结构样例，不表示按目录顺序发送。串联演示须由替身重新分配单调 seq，按 scenario-expectations 的场景选择；不得串联互不相关初始状态。没有为假网关另造业务规则。
