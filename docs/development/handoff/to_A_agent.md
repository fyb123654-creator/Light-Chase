# 给 A（规则 / 契约 / 构建 + **ARCore 位姿**）的 agent 任务单

> V2 = **real world**（半现实场地模式）。暗道/道具/传送门线已跳过。
> 本文三部分：**A 要确认什么**、**A 要添加什么**、**ARCore 位姿的完整调试流程**（A 负责实现，需交回客户端所需数据）。

---

## 一、需要 A 确认的事

### 1. 地图校验的边界（已定，请照此实现，不要再改回去）

```
· maxVertices: 40（已改 game-data/rules/field-v1.json、docs fixtures、两个测试断言）
· 自相交: 不算非法。走地图时绕过柱子再回到起点是正常行为，FieldMapValidator 不得因此拒绝
· minSegmentMm: 100 保持不变
· 顶点上限之内的多边形，客户端会自行简化到 <40 点后再提交
```

### 2. 一局结束条件

```
请确认引擎里已实现的结束条件与 ResultReason 取值：
  时间到（durationTicks 7200）/ 警察标记满 3 次 / 小偷 3 次交付并撤离 / 其他？
客户端结算页直接读 MatchResult，需要知道有哪些 reason 要显示。
```

### 3. 位姿过期语义

```
FieldPoseFrame.position 为 null（未 tracking / 超过 poseMaxAgeMs）时，
引擎应当忽略该帧并保留玩家上一个有效位置 —— 请确认这与 FieldMatchState 的实现一致。
```

---

## 二、需要 A 添加的事

### 唯一新增：ARCore 位姿源（app 模块，单文件）

```
新增  app/src/main/java/com/lightchase/android/AndroidFieldPoseSource.java
依赖  app/build.gradle:  implementation 'com.google.ar:core:<按 compileSdk 选版本>'
清单  AndroidManifest: <uses-permission android:name="android.permission.CAMERA"/>
      <meta-data android:name="com.google.ar.core" android:value="optional"/>   ← 用 optional
      minSdk 需 >= 24
```

**用 optional 而不是 required**：ARCore 起不来时游戏必须仍能进入（见 3.4 降级）。

---

## 三、ARCore 位姿：完整调试流程

### 3.1 方案：起点锚点（不要用打印参考图）

```
· 玩家长按"开始绘制"读条完成的那一刻，在相机当前位姿建一个 Anchor
· 该 Anchor 就是地板原点 (0,0)，其朝向就是地板 +x 轴
· 之后每帧：位置 = 相机相对 Anchor 的位移，朝向 = 相机前向在水平面的投影
```

理由：演示房间 10~20 米，ARCore 相对位移误差约 1%，远优于需求；打印图是额外物料风险。

### 3.2 逐步实现

**① 依赖与权限先单独验证**

```
1. 只加 build.gradle 依赖 -> 跑 :app:assembleDebug，必须通过才继续
2. 加 manifest 权限与 meta-data -> 再跑一次
3. 失败就立刻撤，不要在坏构建上加业务代码
```

**② Session 生命周期（照 ARCore 官方模板）**

```
onResume:  ArCoreApk.requestInstall -> Session(this) -> configure(Config) -> session.resume()
onPause:   session.pause()
onDestroy: session.close()
配置：Config.PlaneFindingMode.HORIZONTAL（不需要深度、不需要云锚点）
```

**③ 建锚点（开始绘制时）**

```java
Pose cameraPose = session.getUpdate().getCamera().getPose();
Anchor anchor = session.createAnchor(cameraPose);
// 原点与朝向都取自锚点本身，所以变换是单位变换
```

**④ 每帧取位置与朝向（最容易搞错，照下面写）**

```java
Pose camera = frame.getCamera().getPose();
Pose rel    = anchor.getPose().inverse().compose(camera);   // 锚点坐标系

float x =  rel.tx();          // 米
float y = -rel.tz();          // ARCore +z 朝后，地板 +y 朝前，故取负
// 只取水平位移，忽略 rel.ty()（人的上下起伏）

// 朝向：把相机前向 (0,0,-1) 转到锚点系，再取水平分量
double headingRad = Math.atan2(-relRz, relRx);   // relRx/relRz 为旋转后的 x/z
// 最后 wrap 到 [0, 2*PI)
```

**⑤ 交给已有的纯逻辑层（不要重写这三条规则）**

```java
FieldPosePipeline pipeline = new FieldPosePipeline(source);
pipeline.start("anchor");
pipeline.role(Role.POLICE);                 // 只有警察需要 aim
pipeline.calibrate(FieldPoseTransform.identity(), rules.poseMaxAgeMs());  // 500

FieldPoseFrame frame = pipeline.sample(
        tracking,           // camera.getTrackingState() == TRACKING
        x, y,
        positionAtMs,       // 相机帧时间戳（纳秒/1e6）
        headingRad,
        headingAtMs,
        nowMs);
if (frame != null) modeGateway.submitFieldPose(frame);
```

pipeline 已实现：未 tracking 不发、位置过期报 null（绝不画旧位置）、朝向过期只丢 aim。

### 3.3 坐标系符号必须现场验证（最易错，务必做）

```
1. 锚点建好后直走 3 米，红点应朝 +y 方向走 3 米
   反了 -> y 取负号错了
2. 向右转 90°，光锥应向右转 90°
   反了 -> heading 的 atan2 参数顺序或符号错了
```

### 3.4 必须实现的降级（演示保底）

```
ARCore 初始化失败 / 无相机权限 / 设备不支持 / 长时间检测不到平面
  -> 自动切 ManualPoseSource：方向键或拖拽，每次 1 米
  -> 页脚显示 "POSE: MANUAL"
  -> 仍走同一套 submitFieldPose，服务器无需区分
```

### 3.5 需要交回给 C 的数据（C 继续开发的前提）

```
① 实测精度
   · 直走 5 m，地图测得 ____ m（误差应 < 10%）
   · 直走 10 m，测得 ____ m
   · 原地转 90°，heading 变化 ____ 度
   · 绕房间一圈回起点，位置偏差 ____ m

② 追踪丢失与恢复
   · 遮挡相机 -> tracking=false 时红点是否消失（期望消失）
   · 恢复后位置跳变 ____ m
   · 走远到 ____ m 后锚点开始漂移

③ 采样与时间戳
   · 相机帧时间戳单位与来源
   · 实际发送频率（期望 10~30 Hz）
   · poseMaxAgeMs=500 是否合适，若否建议 ____

④ 设备型号与结果
   · 机型 / Android 版本 / ARCore 版本
   · 不支持 ARCore 的机器走 Manual 是否正常

⑤ 最终接口
   · AndroidFieldPoseSource 的构造函数签名（C 在 app 里注入用）
   · 锚点创建由谁调用、调用什么方法
```

### 3.6 验收清单（A 自测）

```
[ ] 加依赖后 :app:assembleDebug 通过
[ ] 手机对准地面 -> 页脚 POSE: AR
[ ] 走 5 m -> 红点走 5 m
[ ] 转 90° -> 光锥转 90°
[ ] 遮挡相机 -> 红点消失（不停在原地）
[ ] 走出房间再回来 -> 位置仍对得上
[ ] 关掉相机权限 -> 自动 POSE: MANUAL，一局能跑完
```

---

## 四、不要做

```
x 不复活 contracts.v2 / 暗道 / 道具 / 传送门
x 不引入 Sceneform（已废弃），只用 com.google.ar:core
x 不把 ARCore 类型泄漏进 client-core（那边必须保持纯 JVM 可测）
x 不改 FieldViewProjector：警察永远拿不到小偷位置
```
