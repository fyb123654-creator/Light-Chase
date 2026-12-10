# 实地追光公共样例

此目录是[实地追光开发交接](../../field-chase/README.md)的样例，不是生产地图、现有可运行服务器数据或真实场地。A/B/C 用同一份文件做测试；不要各自重写字段定义。JSON 都是 UTF-8。

| 文件 | 用途 |
|---|---|
| [map-draft.json](map-draft.json) / [rules.json](rules.json) | 场地和规则 **body 片段**。示例 20 × 15 m，x=0 为隔墙，门洞 y 在 6.5–8.5 m，厚 0.30 m |
| [geometry-cases.json](geometry-cases.json) | A 的几何向量。光束向量的双方 pose 新鲜/VALID、小偷无保护；交互探针的 target 是几何点，不要求在地图物资列表 |
| [submit-map.json](submit-map.json) / [room-running.json](room-running.json) | 包络。发布请求与最终锁定房间；中间省略 ACK、选角、就绪、倒计时；不是连续回放 |
| [pose-police.json](pose-police.json) / [pose-lost.json](pose-lost.json) / [intent-held.json](intent-held.json) | 包络，C→B 输入，模拟新鲜定位、跟踪丢失和按住 |
| [snapshot-police-wall.json](snapshot-police-wall.json) / [snapshot-thief-wall.json](snapshot-thief-wall.json) | 包络，B→C。同一时间两条独立连接的角色视图：隔墙读条是 0；小偷仍收到警察图标 |
| [snapshot-thief-no-blip.json](snapshot-thief-no-blip.json) / [game-over-timeout.json](game-over-timeout.json) | 包络，B→C。先清角色图标，再单独测试 7200 tick 的实地超时结算，不是相邻真实帧 |

## 哈希向量

`map-draft.json` 已按 01 的规范字段顺序和数组排序保存。对其解析后压缩得到的规范 JSON（不是文件含缩进的字节），SHA-256 是：

```text
390d54b45cd2e7de0c081494210b8b90a6649a26d90d0919a734edb28fdf5f1b
```

`classicMapHash/classicConfigHash` 是虚拟占位，不能拿去实际握手；实际连接从 `DataFiles.bundled()` 读取。每连接序号独立，两个角色示例里的相同 `seq` 不是重复。默认已省略 HELLO、控制 ACK 和中间快照；解析单帧与完整状态机测试应分开。

## 如何复用

- A 读场地图与规则，然后调用真实几何和 `step`，比较向量与角色视图字段。
- B 读所有包络正例，再生成反例：把 null 字段删掉、把定位数值改字符串、旧 revision、错误 matchId、警察快照注入小偷数据、提交墙或打开门范围错误。把消息语法错与合法消息的业务拒绝分开断言。
- C 的假网关从 ROOM_STATE、两份角色快照和结算样例取 `body`，给正式 listener 入口。不应让 C 在假的网络层外复制一份权限规则。

[联调与验收](../../field-chase/05_联调与验收.md)包含两个能手动复演的回合脚本。`verify-fixtures.cjs` 使用 Node 内置库复查样例结构、地图指纹、墙带和可复现向量；不是 Java 引擎/WebSocket/真机测试。运行：

```powershell
node docs/development/fixtures/field-v1/verify-fixtures.cjs
```
