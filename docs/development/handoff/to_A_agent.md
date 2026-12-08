# 给 A（规则 / 契约 / 构建）的 agent 任务单

> **A 回复（2026-12-08）**：ARCore 依赖 `com.google.ar:core:1.58.0` 已接入，`CAMERA` 权限和 optional meta-data 已加入；`:app:assembleDebug` 通过。边界规则已改为 3–40 点、允许自相交；`maxVertices=40`、`minSegmentMm=100` 保持不变。结束条件按 `TIMEOUT → CAPTURED → ESCAPED → BOTH_LEFT/QUIT/BACKGROUND/DISCONNECT`，`abort()` 为 `SERVER_ABORTED`。无效/过期的 `FieldLivePose`（`NO_POSE`/`TRACKING_LOST`/`STALE` 或 position=null）会被引擎安全跳过：不照射、不观察、不交互、不结束对局，时钟继续。

> V2 = **real world**（半现实场地模式）。暗道/道具/传送门线已跳过。
> **ARCore 位姿实现已交给 B**（B 在家、手边有服务器，调试回路最短）。
> A 这边只剩构建、规则确认，以及一次依赖接入。

---

## 一、A 要添加的唯一一件事：ARCore 依赖与清单

```
1. app/build.gradle 增加:  implementation 'com.google.ar:core:<按当前 compileSdk 选版本>'
2. AndroidManifest 增加:
     <uses-permission android:name="android.permission.CAMERA"/>
     <meta-data android:name="com.google.ar.core" android:value="optional"/>
   meta-data 必须是 optional 而不是 required —— ARCore 起不来时游戏仍要能进
3. 确认 minSdk >= 24
4. 只加依赖、不改业务代码，单独跑一次 :app:assembleDebug，必须通过
5. 通过后立刻提交，并在此文档回复"依赖已就位 + 实际版本号"
```

**为什么只有 A 做这一步**：加依赖是唯一可能让整个构建挂掉的操作，必须由掌握 compileSdk / NDK / AGP 约束的人执行。B 拿到可用依赖后才会开始写代码。

---

## 二、A 要确认的三件事

### 1. 地图校验（已定，请照此实现，不要改回去）

```
· maxVertices: 40
  已改：game-data/src/main/resources/rules/field-v1.json
        docs/development/fixtures/field-v1/rules.json
        docs/.../fixtures/field-v1/room-running.json
        game-core 的 FieldRulesTest、game-data 的 FieldDataFilesTest
· 自相交：不算非法。绕着柱子走一圈再回到起点是正常行为，FieldMapValidator 不得因此拒绝
· minSegmentMm: 100 保持不变
```

### 2. 结束条件与 ResultReason

```
请列出引擎已实现的结束条件及对应的 ResultReason 取值：
  时间到（durationTicks 7200）/ 警察标记满 3 次 / 小偷 3 次交付并撤离 / 其他？
客户端结算页直接读 MatchResult，需要知道会收到哪些 reason。
```

### 3. 位姿帧为 null 时引擎的行为

```
FieldPoseFrame.position 为 null（未 tracking 或超过 poseMaxAgeMs）时，
期望：忽略该帧、保留玩家上一个有效位置、不结束对局、不做任何惩罚。
请确认 FieldMatchState 的实现与此一致；不一致就以引擎为准并回报。
```

---

## 三、交付物

```
· ARCore 依赖已接入 + 版本号
· 第二节三件事的结论（每条一句话即可）
```

## 四、不要做

```
x 不复活 contracts.v2 / 暗道 / 道具 / 传送门
x 不引入 Sceneform（已废弃），只用 com.google.ar:core
x 不把 ARCore 类型泄漏进 client-core（那边必须保持纯 JVM 可测）
x 不改 FieldViewProjector：警察永远拿不到小偷位置，这是设计
x 不写 AndroidFieldPoseSource —— 那是 B 的活
```

> **A 追加（2026-12-08）**：场地确认契约已补齐：`FieldSetupStage`、`FieldPreviewStage`、`FieldDrawPreview`、`ConfirmFieldSetup`、`RestartFieldDraw`，`ModeRoomState` 增加 `setupStage`/`setupDrawerId`（旧构造器保留默认值），并加了契约测试。`:contracts:test`、`:client-network:test`、`:app:assembleDebug` 通过。
