# Light Chase

Java + libGDX 的 Android 双人非对称追捕游戏。两台手机可以通过移动网络或 Wi-Fi 连接云端 Java 服务器，也可以连接局域网内的开发服务器。

## V3 云端版

两台手机安装 [Light Chase Cloud 调试版 APK](apk/Light-Chase-V3-Cloud.apk?raw=true)，打开后保留默认的 `MODE CLOUD` 和 `V3 FIELD`。房主点击 `CREATE`，另一人点击 `JOIN`，输入四位房间码。两人选好不同角色后，客人点击 `READY`，房主点击 `START` 进入绘图。

云端版可与旧版并排安装。旧版 APK 仅支持明文 WebSocket，连接云端请使用上面的安装包。构建、部署与双人测试步骤见[云端联机说明](deploy/cloud/README.md)。

## 玩法与文档

- **V1 经典玩法**。警察手电跟随移动方向。玩法见[V1 需求](docs/requirements/V1.0_基础联机版需求.md)。
- **FIELD 实地追光**。米制场地、双端确认、定位与联机消息见[实地追光开发交接](docs/development/field-chase/README.md)。
- **构建与运行**。环境、离线与双端联机步骤统一维护在[启动说明](docs/delivery/01_启动说明.md)。

## 局域网调试（Windows PowerShell）

在 JDK 21 和 Android SDK 配置完成后，从仓库根目录构建并运行：

```powershell
.\gradlew.bat checkJvm :app:assembleDebug
.\gradlew.bat :server:run
```

用同一提交生成的 APK 打开应用，将 `SERVER HOST` 改为电脑的局域网 IP（Android 模拟器使用 `10.0.2.2`），将 `PORT` 改为 `8080`。确认页面显示 `MODE LAN`。两端选择相同的玩法并加入同一房间。断网演示可在连接页选择 `OFFLINE`。Android 和服务端都使用协议 v5。经典模式的消息与权限见[接口契约](docs/development/02_接口契约.md)。

## 仓库资料

| 目录 | 内容 |
|---|---|
| [需求](docs/requirements/README.md) | 本轮玩法和 v1 基础规则 |
| [开发](docs/development/README.md) | 当前 A/B/C 分工、实现、接口和联调 |
| [验证](docs/verification/) | 带日期的构建、测试与设备证据 |
| [课程材料](docs/outline/) | 课程提案、演示和调研记录 |

开源依赖与许可见[第三方声明](THIRD_PARTY_NOTICES.md)及[复用登记表](docs/development/07_开源复用登记表.md)。课程早期提案和原型报告用于追溯，开发以[当前文档入口](docs/README.md)为准。
