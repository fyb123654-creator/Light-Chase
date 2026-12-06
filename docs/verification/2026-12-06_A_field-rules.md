# A 部分实地追光（场地几何与权威规则）验证记录

日期：2026-12-06；阶段：S1（A1–A5 独立实现）；状态：已完成并通过独立单元测试、共享样例校验与 v3 双模式服务启动验证；S2 真实 JVM 联调、S3 双模拟器与 S4 真机验收尚未开始。

## 1. 范围与协作边界

本轮依据 [01_共享数据与Java接口](../development/field-chase/01_共享数据与Java接口.md)、[03_A_几何与对局规则](../development/field-chase/03_A_几何与对局规则.md) 与 [05_联调与验收](../development/field-chase/05_联调与验收.md) 完成 A 侧 S1 交付：

- **A1 几何**：`DefaultFieldGeometryService` 校验房主提交的米制地图，并把扣除门洞的墙编译成 `OpaqueBand`；`classify`、`isInStartZone` 供 B 的位姿跟踪与准备门禁使用。
- **A2/A3 规则引擎**：`DefaultFieldMatchEngineFactory` / `FieldMatchState` 实现 30 Hz 固定步、位姿替换、警察光束读条与三段保护、小偷观察图标、任务交互状态机、退出/超时/双赢路径与角色权限视图。
- **A4 数据**：`game-data/src/main/resources/rules/field-v1.json` 与 `FieldDataFiles.bundledRules()` 严格加载（未知/缺失字段、类型、非有限值、非整数、越界配置均拒绝）。
- **A5 测试**：几何金样例与拒绝矩阵、规则值、整局两条胜负路径、B 的 `ModeWireCodec` 线缆兼容测试。

**严格保持未修改范围：**
- 未改动 `contracts`（S0 的 44 个类型）、`server`、`client-network`、`client-core`、`app`；
- 未改动 `game-core` 既有 v1/v2 引擎与测试的语义，只新增 `com.lightchase.game.field` 子包；
- 未把任何假几何/假引擎放进正式代码，A 的两个实现只通过 B 的反射入口使用。

## 2. 新增与修改文件

### 2.1 `game-core` 生产代码（`com.lightchase.game.field`）

| 文件 | 说明 |
|---|---|
| `DefaultFieldGeometryService.java` | 公开入口，实现 `FieldGeometryService`（校验/墙带/`classify`/起点圈） |
| `FieldPlanar.java` | 连续米制几何谓词：点在多边形内（含贴边）、墙带闭矩形、线段遮挡、段在闭合多边形内 |
| `FieldMapValidator.java` | 边界/墙/门洞/起点/物资/出口结构校验，错误带 `FieldMapException.path()` |
| `FieldBandCompiler.java` | 按墙 ID、门洞起点排序编译实墙带，半宽取 `rules.wallThicknessMm()/2000.0` |
| `DefaultFieldMatchEngineFactory.java` | 公开入口，校验 `MatchInit`/位姿并创建引擎 |
| `FieldMatchState.java` | 30 Hz 状态机：位姿、意图边沿、丢弃、光束/保护、交互推进、结算、视图 |
| `FieldInteractionState.java` | 物资生命周期、最近合法目标、按住进度、`requiresRelease`、`blockedReason` |
| `FieldViewProjector.java` | 警察/小偷权限视图，保证线缆字段互斥与 aim 归一化 |

### 2.2 `game-data`

| 文件 | 说明 |
|---|---|
| `src/main/java/com/lightchase/data/FieldDataFiles.java` | `public static FieldRules bundledRules()`，严格解析 + 语义校验 |
| `src/main/resources/rules/field-v1.json` | 与共享样例一致的 24 字段规则 |

### 2.3 测试与构建

| 文件 | 说明 |
|---|---|
| `game-core/src/test/java/com/lightchase/game/field/FieldGeometryTest.java` | 金样例墙带、全部几何向量、约 25 条校验拒绝、斜墙/凹边界/边界墙 |
| `.../FieldRulesTest.java` | 捆绑规则 = 共享样例；面积/跨度上限生效 |
| `.../FieldFullMatchTest.java` | tick=0 视图、标记/保护窗口、观察、取送撤、丢弃、退出、超时、abort、幂等 |
| `.../FieldWireCompatibilityTest.java` | A 的视图与结果经 B 的 `ModeWireCodec` 编解码 |
| `.../FieldTestFixtures.java` | 读取 `/field-v1/*.json`、构造位姿/输入/地图、规则副本 |
| `game-data/src/test/java/com/lightchase/data/FieldDataFilesTest.java` | 缺失/未知/类型/小数/NaN/重复键/越界配置拒绝 |
| `game-core/build.gradle` | 仅测试：Gson 与共享样例资源目录（与 `:server` 同源） |

## 3. 关键实现口径

- **步进顺序**：终态短路 → tick 严格 +1 → 替换双方位姿 → 处理释放/按下边沿 → 先应用合法丢弃 → 光束资格（累计/清零/标记与保护）→ 按最终 held 与中断推进交互 → 固定优先级结算 → 计算图标变化 → 返回 `FieldStepResult`。
- **结果优先级**：`TIMEOUT > CAPTURED > ESCAPED > Departure`；同一步双方离开为 `BOTH_LEFT`（winner=null）；同一玩家重复 Departure 只取先到；`abort()` 复用已结束结果或产生 `SERVER_ABORTED`。
- **保护窗口**：以标记 tick `k` 为起点，`[k,k+invisibleTicks)` 为 INVISIBLE、随后 `immuneTicks` 为 IMMUNE，之后 NORMAL；两段保护均不累计光束，`protectionRemainingTicks` 按区间剩余返回。
- **交互**：位置 VALID、非 INVISIBLE、距离 ≤ `interactionRangeM`、连线不触任何墙带；第一步按下计 1 tick，达标当步结算；释放/离圈/遮挡/失效/被标记/有效丢弃/目标消失都取消未成进度，仍按住时 `requiresRelease=true`。
- **视图**：警察恒有 `beam`、无 `policeBlip`/`thief`；小偷无 `beam`、无 aim、按观察距离给出 `policeBlip`；`self.position` 只在 VALID/OUT_OF_BOUNDS/IN_WALL 有值；`origins`、`groundMaterials`、`deliveredMaterialIds` 按 ID 排序。
- **地图**：按提交原数组顺序校验并给出路径（`boundary[i]`、`walls[i].doors[j]`、`materials[i].pickup` 等）；面积/跨度用整数毫米 long 运算，墙带端点不重新量化；`classify` 先边界后墙带，贴边/门框/角点均算遮挡。
- **规则加载**：`StrictJson` 严格键集与类型，非有限 double、小数整数、重复键、未知字段全部拒绝；校验失败使 v3 服务启动失败而不是回退默认值。

## 4. 验收与证据

- **共享样例校验**：
  `node docs/development/fixtures/field-v1/verify-fixtures.cjs` → `PASS: field fixtures, canonical hash, geometry vectors and role views`
- **A 定向测试**（`.\gradlew.bat :game-core:test --tests "com.lightchase.game.field.*" --console=plain`）→ **43 项全部通过**：
  - `FieldGeometryTest`：20 项（含 `map-draft.json` → `room-running.json` 墙带逐字段相等、全部 geometry-cases 向量、拒绝矩阵）
  - `FieldFullMatchTest`：19 项（三条胜负路径、保护边界、观察、交互/丢弃/退出/超时/abort 幂等、按住中离圈重置）
  - `FieldRulesTest`：3 项
  - `FieldWireCompatibilityTest`：1 项（POLICE/THIEF 视图与 GAME_OVER 经 B 的严格编解码，含 STALE+新鲜朝向）
- **模块回归**：
  - `:game-data:test`：48 项通过（44 项既有 + 4 项规则加载）
  - `:game-core:test`：235 项通过（192 项既有 + 43 项 A 新增）
- **v3 服务启动**（`.\gradlew.bat :server:runModeServer --args="8099"`）实际输出：
  ```text
  Light Chase v3 dual-mode server listening on ws://0.0.0.0:8099/game
  Classic map: test-room; Field Chase rules tickRate=30
  ```
  说明 `ModeServerMain` 已能从 `game-data` 与 `game-core` 反射加载 A 的 `FieldDataFiles`、`DefaultFieldGeometryService`、`DefaultFieldMatchEngineFactory`。
- **全量 JVM**：`.\gradlew.bat checkJvm --console=plain` → `BUILD SUCCESSFUL`，26 个任务全绿，合计 **799 项测试**：
  - `:contracts:test`：8 项
  - `:game-data:test`：48 项（含新增 4 项）
  - `:game-core:test`：235 项（含新增 43 项）
  - `:client-network:test`：158 项
  - `:client-core:test`：198 项
  - `:server:test`：152 项
- **已知测试抖动（与 A 无关）**：`server` 的真实 socket 时序用例（`NaturalMatchNetworkTest`、`V2NetworkIntegrationTest`，偶发 `LobbyCountdownTest`）在连续跑全量时约有一半概率出现 1–2 项超时/时序失败；单独重跑即通过。该抖动在本轮改动前的基线提交 `b07c601` 上首次运行 `:server:test` 时也出现过（当时 152 项中 2 项失败、重跑通过），A 未修改 `server` 任何文件。

## 5. 已知边界与后续

- **S2 真实 JVM 联调（B4）**：B 的 `ModeNetworkIntegrationTest` 仍注入假几何/假引擎；下一步由 B 把依赖替换为 A 的两个实现并跑双 JVM 完整对局。A 侧接口与启动加载已就绪。
- **S3/S4**：双模拟器与双真机验收未开始；ARCore 位姿源、参考图对齐不在本轮范围。
- **同 tick 多结局**：按 03 的口径先推进当步玩法再按固定优先级结算；超时 tick 上同时满足标记/撤离时报告 TIMEOUT，`marks`/`deliveredCount` 保留当步结果。
- **规则加载范围**：`tickRate`/`maxMarks` 只做范围校验，不强制等于首版默认值；默认值由 `rules.json` 与 `FieldRulesTest` 锁定。
- **测试样例来源**：A 的测试直接读取 `docs/development/fixtures/field-v1`，与 B/C 使用同一份样例，不复制第二套定义。
- **未覆盖**：地图跨局保存、房间自动扫描、道具、Android 定位精度均不在 A 的范围；本轮不评估地图平衡。
