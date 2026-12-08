# Light Chase

**经典玩法升级（2026-12-08）**　从团队 `main` 的现有 v1 工程开工。规则、网络和界面沿原入口升级，先接入 `AIM`，再逐段加入道具、卡和传送。组员请读[本轮开发需求与开工说明](docs/requirements/本轮开发需求与开工说明.md)。

**实地追光开发入口**　米制场地与定位玩法的接口和三人任务见[实地追光开发交接](docs/development/field-chase/README.md)。

基础版 2026-10-24 的契约修复与验证记录见[最后修改](最后修改.md)。

Java + libGDX 的 Android 双人非对称追捕游戏。目标是两台客户端通过局域网连接电脑上的 Java 权威服务器，完成一局基础游戏。

组员的第一项交付、接口和验收顺序统一维护在[开发文档总入口](docs/development/README.md)。客户端提交操作意图，服务器裁定位置、交互与胜负，界面消费按角色过滤的 `PlayerView`。

## 快速运行（Windows PowerShell）

将仓库克隆到完整路径不含中文的位置，例如 C:\dev\Light-Chase。安装 JDK 21、Android Studio、Android SDK Platform 37 和 Build Tools 36.0.0；在 Android Studio 打开项目根目录并选择 JDK 21 作为 Gradle JDK。Java 源码编译目标为 17。

只跑 JVM 模块（contracts、game-core、server、client-network、client-core）不需要 Android SDK，`.\gradlew.bat checkJvm` 直接可用。构建 `:app:` 才需要 SDK：Android Studio 会自动写 `local.properties`；用纯命令行时设置环境变量，例如 `$env:ANDROID_HOME="C:\Users\<你>\AppData\Local\Android\Sdk"`。

```powershell
git clone https://github.com/fyb123654-creator/Light-Chase.git C:\dev\Light-Chase
cd C:\dev\Light-Chase
.\gradlew.bat checkJvm :app:assembleDebug :server:installDist
.\gradlew.bat :server:run
```

另开终端测试大厅：

```powershell
.\gradlew.bat :server:probe --args="127.0.0.1 8080"
```

Android Studio 选择 app 运行配置和 API 37 模拟器，点击 Run。或用 SDK 的 adb 安装 app/build/outputs/apk/debug/app-debug.apk。第一次同步需下载依赖，local.properties 由 Android Studio 创建，不提交到 Git。

## 基础工程参考（2026-10-24 记录）

- 七模块工程、Gradle Wrapper、Java 契约、测试地图与规则 JSON。
- 保留旧移动原型；实际JVM服务端已使用V1EngineFactory接入权威固定步与角色视图。
- A2–A5 权威规则引擎：V1EngineFactory 提供固定步移动、超时、退出、手电/遮挡、小偷矩形视野、标记/保护、物资/拾取/交付/丢弃、出口/撤离、结局优先级/幂等和基础 PlayerView；A6 正式图 `maps/v1.json` 已准备，默认仍test-room，B的JVM服务端已接入。
- A6 正式地图：24×18、两个 3×3 岛、334 个可行走格、全连通、所有任务点可达；`DataFiles.bundledFormal()` 显式加载，默认 `bundled()` 未切换，等待 A/B/C 联合提交。
- 真实网络：握手/哈希、两人房间、选角/准备/取消倒计时、固定步/安全视图、健康、结果确认/返回/新局与背压限流；B6双Android出口仍未验收。
- Android 离线演示：地图、角色切换、摇杆、交互/丢弃按钮采样、生命周期清理；无完整玩法判定。
- 自动化测试当前数量与实际命令见 [B部分状态与证据](docs/verification/2026-10-24_B-repair-status.md)；不沿用旧阶段170/283/294/306/311总数作当前结论。A侧与S0设备历史分别见 [A规则记录](docs/verification/2026-10-24_A-rules.md)、[S0历史记录](docs/verification/2026-10-23_S0.md)。

规则引擎已能跑包含两次标记、主动丢弃/重取、三次交付和撤离的整局脚本；正式地图已准备但默认仍是 test-room，已接入JVM服务端，Android真实接入及双机/真机验收仍待完成。测试地图不能当作已完成的正式关卡。

## 仓库结构：代码与资料分开

根目录只放工程本身：Gradle 配置、七个模块，以及会被打进产物的 `THIRD_PARTY_NOTICES.md` 与 `third-party/` 许可证。所有需求、设计与过程资料集中在 [docs/](docs/README.md)：

| 目录 | 内容 |
|---|---|
| [docs/requirements/](docs/requirements/README.md) | 当前范围、V1 玩法需求、跨版本扩展约定、原始需求快照 |
| [docs/development/](docs/development/README.md) | 分工与开发设计、接口契约、联调验收、决策表、任务书、开源方案 |
| [docs/verification/](docs/verification/) | 各阶段构建、测试与设备验证记录 |
| [docs/outline/](docs/outline/) | 课程 Outline 的 PDF、PPT 与中文调研报告 |

教师课件、参考应用二进制等第三方材料不纳入仓库，留在本地课程资料目录。

## 开源使用

已经实际依赖 libGDX、Java-WebSocket、Gson 等，见 [第三方声明](THIRD_PARTY_NOTICES.md) 和 [复用登记表](docs/development/07_开源复用登记表.md)。Fugitive 仍是参考候选，未复制或移植其源码。第三方许可证不等于本项目原创代码的许可证；团队尚未选择原创代码的开源许可。

[docs/outline/](docs/outline/) 中的课程概述 PDF、PPT 与调研报告保留用于追溯，冲突时以当前已确认需求为准。


协作基线更新（2026-10-23，契约 R2）：开始独立开发前必须阅读接口契约第 12 节。GatewayListener 新增 onSession/onControl；A 按单步输入验收表实现规则，B 维护身份/控制请求和消息校验，C 将回调入队并按控制终态恢复按钮。共享变更应先合入共同基线，三人逐个可运行功能集成，不等所有模块写完才合并。这是2026-10-23协作基线历史说明；当前B实现与验收边界以本页链接的B状态为准。
