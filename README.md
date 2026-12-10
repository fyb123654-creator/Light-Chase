# Light Chase

Java + libGDX 的 Android 双人非对称追捕游戏。两台客户端在局域网连接电脑上的 Java 权威服务器，完成追捕、取送物资、撤离与结算。

- **V1 经典玩法**。警察手电跟随移动方向。玩法见[V1 需求](docs/requirements/V1.0_基础联机版需求.md)。
- **FIELD 实地追光**。米制场地、双端确认、定位与联机消息见[实地追光开发交接](docs/development/field-chase/README.md)。
- **构建与运行**。环境、离线与双端联机步骤统一维护在[启动说明](docs/delivery/01_启动说明.md)。

## 双模式快速运行（Windows PowerShell）

在 JDK 21 和 Android SDK 配置完成后，从仓库根目录构建并运行：

```powershell
.\gradlew.bat checkJvm :app:assembleDebug
.\gradlew.bat :server:run
```

用同一提交生成的 APK 打开应用，切到 `MODE LAN`。创建房间时选择 CLASSIC 或 FIELD，第二台设备输入同一房间号后会采用房间当前模式。两端连接同一个服务端，选择不同角色。FIELD 先按页面完成场地描绘、确认和起点准备。Android 模拟器连电脑服务端时使用 `10.0.2.2`，真机使用电脑的局域网 IP。不接服务器时可以从连接页选择 `OFFLINE`。Android 和服务端都使用协议 v5。经典模式的消息与权限见[接口契约](docs/development/02_接口契约.md)。

## 仓库资料

| 目录 | 内容 |
|---|---|
| [需求](docs/requirements/README.md) | 本轮玩法和 v1 基础规则 |
| [开发](docs/development/README.md) | 当前 A/B/C 分工、实现、接口和联调 |
| [验证](docs/verification/) | 带日期的构建、测试与设备证据 |
| [课程材料](docs/outline/) | 课程提案、演示和调研记录 |

开源依赖与许可见[第三方声明](THIRD_PARTY_NOTICES.md)及[复用登记表](docs/development/07_开源复用登记表.md)。课程早期提案和原型报告用于追溯，开发以[当前文档入口](docs/README.md)为准。
