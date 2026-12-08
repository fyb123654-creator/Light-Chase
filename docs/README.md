# Light Chase 文档与资料总入口

这个目录收纳**开发过程与需求资料**。代码在 Gradle 模块 `contracts`、`game-core`、`server`、`client-network`、`client-core`、`app`、`game-data` 中。第三方使用声明仍随构建分发。

## 目录结构

| 路径 | 内容 | 维护人 |
|---|---|---|
| [requirements/](requirements/README.md) | 当前范围、V1 玩法需求（F01–F13、A01–A22）、跨版本扩展约定、原始需求快照 | A（用户） |
| [development/](development/README.md) | 当前分工、增量实现设计、统一接口和联调验收 | 全员，B 维护共享文件 |
| [delivery/](delivery/01_启动说明.md) | 当前构建和启动说明，附基础版测试与问题记录 | 各模块负责人 |
| [verification/](verification/) | 按日期归档的构建、测试及设备证据 | 当次验证人 |
| [outline/](outline/) | 课程 Outline 产物：英文 4 页 Summary、14 页 PPT、中文调研报告 | A |

## 阅读顺序

1. 经典玩法看[本轮开发需求与开工说明](requirements/本轮开发需求与开工说明.md)，在原 v1 工程上增加功能。
2. 按[开发文档总目录](development/README.md)查分工、实现落点、接口和验收。
3. 环境和运行方式见[仓库首页](../README.md)与[启动说明](delivery/01_启动说明.md)。

开发实地追光查看[实地追光开发交接](development/field-chase/README.md)。S0–S5、A/B 旧交接、V2/V3 需求草案和独立 v2 原型报告分别记录当时的阶段。当前经典开发按 J0–J6、单一经典入口及 AIM 触控执行。

## 约定

- 这里是唯一维护源。`handoff/` 里的 ZIP、`课业\大三上\mobile_computing\project\docs` 的副本都是快照，不要在快照上继续修改。
- 文档优先级：用户最新明确指令 > 已确认玩法需求 > 已采用决策 > 建议值。
- 接口契约是字段与调用方式的唯一来源；改契约先改文档再改代码，并通知另外两人。
- 课程材料（教师 PDF、参考应用二进制）不放进仓库，见 [outline/](outline/) 的说明。
