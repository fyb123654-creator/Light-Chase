# 给 A（规则 / 契约 / 构建 + ARCore）的 agent 任务单：V2 real world

> 背景：V2 已确认为 **real world（半现实场地模式）**，暗道/道具/传送门线全面跳过。
> 分工变化：**ARCore 位姿源整体交给 A 实现**（A 有可跑真机），C 提供已完成的纯逻辑层与集成契约。
> 请只做本文列出的内容，`contracts.field` 已有 44 个类型请勿改语义（可加字段，需同步 docs）。

---

## 0. 现状核对（A 侧已有的，不需要重做）

```
game-core/.../field/DefaultFieldGeometryService.java
game-core/.../field/DefaultFieldMatchEngineFactory.java
game-core/.../field/FieldBandCompiler.java
game-core/.../field/FieldInteractionState.java
game-core/.../field/FieldMapValidator.java
game-core/.../field/FieldMatchState.java
game-core/.../field/FieldPlanar.java
game-core/.../field/FieldViewProjector.java
```

这些已覆盖：墙带厚度、地图合法性、30Hz 状态推进、交互读条、按角色裁剪可见信息。
**不需要再动它们**，除非下面第 2 节需要加一处校验。

---

## 1. 【交付给 A】ARCore 位姿源（重点）

### 1.1 目标

手机上走动，把位置与朝向送进 `submitFieldPose(FieldPoseFrame)`，让 real world 真的"用脚画地图"。

### 1.2 方案：起点锚点（**不要用打印参考图**）

```
· 玩家长按"开始绘制"读条完成时，在 ARCore 里对当前相机位姿建一个 Anchor
· 该 Anchor 即地板坐标原点 (0,0)，其朝向即 +x 轴
· 之后每帧：位置 = Camera Pose 相对 Anchor 的位移（米），朝向 = 相机 forward 投影到水平面
· 不需要 LC_FIELD_REF_1 打印图、不需要图像识别、不需要现场标定
```

理由：real world 演示只需要 10~20 米精度，ARCore 相对位移误差约 1%，远好于需求；打印图反而是物料风险。

### 1.3 必须复用的已有逻辑（C 已实现并有测试，**不要重写**）

```
client-core/.../field/FieldPoseTransform      标定变换：origin + yaw
client-core/.../field/FieldPoseSampler        采样 → 协议帧，含三条硬规则
client-core/.../field/FieldPosePipeline       传感器到协议帧的唯一入口
    start(referenceId) / stop() / role(role) / calibrate(transform, maxAgeMs)
    sample(tracking, x, y, posAtMs, headingRad, headingAtMs, nowMs) → FieldPoseFrame?
    latest()
```

`sample` 已经把三件事做对了，A 侧只要照着接：

```
· 未 tracking            → 不发（返回 null）
· 位置超过 maxAgeMs(500) → position 报 null，绝不画旧位置
· 朝向过期              → 位置照发，aim 报 null
· 小偷                   → 自动不发 aim（pipeline 里 role 判断）
```

### 1.4 落在哪个模块

```
新增：app/src/main/java/com/lightchase/android/AndroidFieldPoseSource.java
     （实现 client-core 的 FieldPoseSource 接口；ARCore 类型只出现在这一类里）
依赖：app/build.gradle 加 com.google.ar:core（版本按 compileSdk 选）
      加依赖后先只跑 :app:assembleDebug 验证能编，再写业务代码
清单：AndroidManifest 加 CAMERA 权限 + <meta-data android:name="com.google.ar.core" value="optional"/>
      —— 用 optional 而不是 required，ARCore 起不来时游戏仍要能进（见 1.5）
```

### 1.5 必须实现的降级（演示保底）

```
ARCore 初始化失败 / 权限被拒 / 平板检测不到平面
  → 自动切到 ManualPoseSource（按键或拖拽移动，每步 1 米）
  → 页面页脚显示 "POSE: MANUAL"，让人看得出当前不是真定位
理由：现场光线、机型、权限任一环节失败，游戏必须仍能跑完一整局
```

### 1.6 验收方式（A 在自己的真机上做）

```
· 手机对准地面点一下 → 页脚出现 POSE: AR
· 走 5 米 → 地图上的红点走 5 米（误差 < 10%）
· 转 90° → 光锥转 90°
· 屏幕朝下/遮挡相机 → 红点消失（不许停在原地）
· 走出房间再回来 → 位置仍对得上（Anchor 没漂到无法接受）
```

---

## 2. 【需要 A 确认】地图校验与平滑的责任边界

C 端 `FieldTrailRecorder` 已完成：去重（100 mm）→ Douglas-Peucker（300 mm）→ 三次平滑 → 首尾闭合。

请确认 `FieldMapValidator` 的现状：

```
· 顶点数上限 maxVertices = 24
  走路画出来的边界即便简化后也可能 30+ 个点 —— 是客户端继续简化到 24，
  还是把 maxVertices 提高到 40 并同步 rules/field-v1.json？
· 自相交判定：走路轨迹打结（比如绕过一个柱子再回来）算不算非法？
  如果算，客户端需要额外做"去结"处理，请明确。
· minSegmentMm = 100：简化后相邻点最小间隔是否会被这条规则拒？
```

**A 侧的答复已经下来了（2026-12-08），请照此执行，不要再改回去**：

```
· maxVertices：24 → 40
  已改：game-data/src/main/resources/rules/field-v1.json
        docs/development/fixtures/field-v1/rules.json
        docs/.../fixtures/field-v1/room-running.json
        game-core 的 FieldRulesTest、game-data 的 FieldDataFilesTest 同步改为 40
· 自相交：绕柱子走一圈再回来 **不算非法**，FieldMapValidator 不要因为自相交拒绝
· minSegmentMm = 100 保留不动
· "结束绘制"按钮只在起点附近出现（边界与墙体都是），这一条实现放在 ARCore 那一侧的
  trail 记录里（C 的 FieldTrailRecorder.backAtStart 已经实现判断，直接用）
```

---

## 3. 【需要 A 确认】结算入口

请确认 real world 一局的结束条件在引擎里是哪几条：

```
· 时间到（durationTicks = 7200）
· 警察标记满 3 次（maxMarks）
· 小偷 3 次交付后从出口撤离
· 其他？
```

C 端结算页直接读 `MatchResult`，只要确认这些条件都已实现、且 `ResultReason` 有对应取值即可。

---

## 4. 【交付物】

```
· AndroidFieldPoseSource + ManualPoseSource 降级 + 真机验收记录
· 第 2、3 节的确认答复（改 rules 或改客户端，二选一，写清楚）
· 若改 rules，同步 docs/development/fixtures/field-v1/rules.json 与 docs
```

## 5. 不要做的事

```
✗ 不要复活 contracts.v2 / 暗道 / 道具 / 传送门
✗ 不要引入 Sceneform（已废弃），只用 com.google.ar:core
✗ 不要把 ARCore 类型泄漏进 client-core（保持纯 JVM 可测）
✗ 不要改 FieldViewProjector 的可见性规则（警察永远拿不到小偷位置）
```
