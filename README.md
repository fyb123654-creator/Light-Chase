# Light Chase

Java + libGDX 的 Android 双人非对称追捕游戏。两台客户端在局域网连接电脑上的 Java 权威服务器，完成追捕、取送物资、撤离与结算。

- **开发经典玩法**。从团队 `main` 的现有 v1 实现开始，先接入 `AIM`，再逐段增加道具、卡和传送。分工和接口见[本轮开发需求与开工说明](docs/requirements/本轮开发需求与开工说明.md)。
- **开发实地追光**。米制场地、定位与联机消息见[实地追光开发交接](docs/development/field-chase/README.md)。
- **构建与运行**。环境、离线与双端联机步骤统一维护在[启动说明](docs/delivery/01_启动说明.md)。

## 经典版快速运行（Windows PowerShell）

在 JDK 21 和 Android SDK 配置完成后，从仓库根目录构建并运行：

```powershell
.\gradlew.bat checkJvm :app:assembleDebug
.\gradlew.bat :server:run
```

用同一提交生成的 APK 打开应用，切到 `MODE LAN`，两端连接同一服务端、加入同一房间并选择不同角色。Android 模拟器连电脑服务端时使用 `10.0.2.2`，真机使用电脑的局域网 IP。不接服务器时可以从连接页选择 `OFFLINE`。当前可运行的经典版本与升级目标见[接口契约](docs/development/02_接口契约.md)。

## 仓库资料

| 目录 | 内容 |
|---|---|
| [需求](docs/requirements/README.md) | 本轮玩法和 v1 基础规则 |
| [开发](docs/development/README.md) | 当前 A/B/C 分工、实现、接口和联调 |
| [验证](docs/verification/) | 带日期的构建、测试与设备证据 |
| [课程材料](docs/outline/) | 课程提案、演示和调研记录 |

开源依赖与许可见[第三方声明](THIRD_PARTY_NOTICES.md)及[复用登记表](docs/development/07_开源复用登记表.md)。课程早期提案和原型报告用于追溯，开发以[当前文档入口](docs/README.md)为准。
