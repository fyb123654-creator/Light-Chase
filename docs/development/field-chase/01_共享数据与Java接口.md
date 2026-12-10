# 实地追光共享数据与 Java 接口

本文件是 A/B/C 的公共 Java 契约。线上包络、消息路由和错误见 [02 网络与协议](02_B_房间网络与协议.md)，几何与规则细节见 [03 权威规则](03_A_几何与对局规则.md)。本文类型是待落地的实现目标，不是已有 API。

## 1. 包与单位

- `com.lightchase.contracts.field`：所有下列枚举、不可变 record、接口及 `ModeProtocol.VERSION=3`。公共 DTO 不依赖 Gson、Android、libGDX、线程、I/O。跨模块每类型一个 public 源文件，Java 17；传入列表做防御复制。
- `com.lightchase.contracts`：复用已有 `Role`、`RoomPhase`、`ConnectionOptions`、`SessionInfo`、`ConnectionStatus`、`ControlStatus`、`GatewayError`、`MatchInit`、`MatchResult`、`Departure`、`DepartureReason`、`Protection`、`InteractionType`、`PlayerView`、`InputFrame`。引擎结果仍用已有 `ResultReason`。
- 地图是参照图相对坐标：俯视图 `x` 向右、`y` 向上，以米为单位；固定参考图中心是 `(0,0)`，`+x` 沿参考图正面从左到右，`+y = 世界向上 × +x`，即正面法向的反方向。它不是磁北，也不是多边形包围盒左下角。坐标可为负数。
- 编辑与协议区分坐标和屏幕像素，缩放不改实地距离。角度用弧度，场地 `+x` 为 0，逆时针增加，规范值在 `[0,2π)`；展示可转角度，网络不传度数。
- `T?` 表示必填、值可为 JSON null，Java 用引用类型；列表本身与元素不得为 null。所有 double 有限。线上 long 只允许 0 到 2^53−1；序号从 1 开始，内部尚未消费为 0。名字、枚举和字段区分大小写。

## 2. 几何、任务点与成功提交

下列为完整字段名与顺序；Java record 参数采用同名。整数坐标只用于静态地图源数据，运行时的 `PointM` 可以连续变化。

```text
PointMm        = {xMm:int, yMm:int}
PointM         = {x:double, y:double}
DoorGap        = {id:string, startMm:int, endMm:int}
Wall           = {id:string, a:PointMm, b:PointMm, doors:[DoorGap]}
RoleStart      = {role:Role, point:PointMm}
MaterialSite   = {id:string, pickup:PointMm, delivery:PointMm}
ExitSite       = {id:string, point:PointMm}
FieldMapDraft  = {schemaVersion:int, referenceId:string, boundary:[PointMm],
                  walls:[Wall], starts:[RoleStart], materials:[MaterialSite], exits:[ExitSite]}

OpaqueBand     = {wallId:string, a:PointM, b:PointM, halfWidthM:double}
FieldGeometry  = {wallBands:[OpaqueBand]}
FieldMap       = {map:FieldMapDraft, mapHash:string, geometry:FieldGeometry}
```

- `schemaVersion=1`，`referenceId="LC_FIELD_REF_1"`。首版只配这一种参考图设计；同一场地本局只摆一张印刷件。禁止改变图的位置、朝向或打印比例；换场地时重新编辑，不跨局复用。
- 房主输入米制点位，编辑器只在提交时转换为毫米整数；每轴限制 `[-100000,100000]` mm，服务器验证而非夹紧。角色位姿的量程独立，见 §5。边界顶点按沿外圈的顺序排列，最后一点不重复第一点。房主可以画凹多边形。
- `DoorGap` 只属于一段墙，距离沿该墙的 `a → b` 方向从 `a` 量，扣除门洞后只保留实墙。门洞相互不交叠且不贴同墙段端点；墙端是开放区域时直接把墙画短。门洞不是独立碰撞体，不需要 `open` 字段。
- `starts` 含且仅含 POLICE、THIEF 各一项；`materials` 恰好三项；`exits` 恰好两项。墙、门洞、物资、出口 ID 全图唯一，匹配 `[A-Z][A-Z0-9_]{0,15}`。对局交付目标沿用该物资 ID（例如 `M2` 与其 `delivery`），用 `PICKUP/DELIVER` 区分，不再造交付 ID。
- `FieldMap` 只由服务器生成；客户端不得提交 `mapHash` 或 `geometry`。A 在验证后把原始墙编译成扣除门洞的墙带；B 发布整份 `FieldMap`；C 绘制服务器返回的墙带。服务器引擎使用同一个 `FieldMap.geometry` 实例，避免渲染和裁判各算一套。
- `wallBands` 按原墙 ID 升序、同墙按 `a→b` 方向排序。每项是以线段为中轴的有限平端矩形，半宽是 `0.15 m`；计算使用连续 double，不重新量化派生端点。边界虚线不是自动遮挡体。有墙沿边界时墙带可以有一半在边界外，主地图和小地图都按原墙带画，不扩大有效范围。

## 3. 哈希、地图限制与局内参数

### 3.1 地图指纹

B 为验证通过的 `FieldMapDraft` 生成 SHA-256 的 64 字符小写十六进制。**只哈希地图源数据，不含派生浮点墙带、房间 ID、规则、时间或版本计数。**

1. 按 §2 所列对象字段顺序重建 JSON；嵌套对象同样按定义顺序。米制坐标原始数据都是十进制整数，0 不写负号。输出无 BOM、无空格、无换行的 UTF-8 JSON，不能直接哈希收到的帧文本。
2. `boundary` 保留提交的顺序与起点；每面墙的 `a/b` 保留方向。墙、物资、出口分别按 ID 升序；每面墙的门洞按 `startMm` 升序；起点按 POLICE、THIEF。B 将此规范化结果也用作 `FieldMap.map`。
3. 同一份地图重复提交可以得到同一个 hash，但仍会新建 revision 并清理准备状态；不同起点/绕序的几何等价画法不要求同 hash。
4. A 的几何函数不负责哈希；C 不通过自己计算的 hash 决定服务端是否接收地图。B 可以在网关验证广播中的源图 hash；C 始终按 revision 和 hash 绑定画面。

### 3.2 可共享配置

`FieldRules` 由 A 以单一资源 `game-data/src/main/resources/rules/field-v1.json` 保存，并提供 `com.lightchase.data.FieldDataFiles.bundledRules(): FieldRules` 供 B 启动时读取。统一服务端启动时校验规则资源。客户端使用服务端在 FIELD 房间下发的值。调参修改资源并重启服务端。[样例配置](../fixtures/field-v1/rules.json)

| 字段 | 类型 | 初值 / 约束 |
|---|---|---|
| `tickRate` | int | 30，首版固定 |
| `durationTicks` | int | 7200（240 秒） |
| `countdownMs` | int | 3000 |
| `beamRangeM` | double | 12.0，端点包含 |
| `beamHalfAngleRad` | double | 0.5235987755982988（半角 30°） |
| `beamMarkTicks` | int | 45 |
| `maxMarks` | int | 3，首版固定 |
| `invisibleTicks` / `immuneTicks` | int | 45 / 30，分别是标记后保护的两段 |
| `observationRangeM` | double | 12.0，独立于光束射程 |
| `interactionRangeM` | double | 1.5 |
| `interactionTicks` | int | 30 |
| `spawnRangeM` | double | 1.5；开局以角色自身到起点中心的距离判定 |
| `poseMaxAgeMs` | int | 500，位置与警察朝向分别过期 |
| `intentLeaseMs` | int | 250，按住续租过期等同松手 |
| `wallThicknessMm` | int | 300（总厚） |
| `minAreaM2` / `maxAreaM2` | int | 100 / 1200，包含端值 |
| `maxSpanMm` | int | 50000，任意两边界顶点 |
| `maxVertices` / `maxWalls` / `maxDoors` | int | 40 / 32 / 12；允许 0 墙 |
| `minSegmentMm` / `minDoorWidthMm` | int | 100 / 300，编辑去退化下限，不代表安全通行宽度 |

`FieldRules` 的 record 构造参数按表顺序，组合行左到右展开。静态场地限制、角度和行为初值是实现基线，不是设备精度结论。请求参数不覆盖服务端配置；实地房间的配置不影响经典地图与规则哈希。

## 4. 房间与角色视图

```text
GameMode        = CLASSIC | FIELD
PoseStatus      = NO_POSE | TRACKING_LOST | STALE | OUT_OF_BOUNDS | IN_WALL | VALID
AimStatus       = NOT_APPLICABLE | NOT_READY | VALID
RoomMember  = {playerId:string, role:Role?, ready:boolean,
                   connection:"CONNECTED"|"SUSPECT", returned:boolean, fieldReady:FieldReady?}
FieldReady      = {poseStatus:PoseStatus, inStartZone:boolean, aimReady:boolean}
RoomSnapshot   = {roomId:string, revision:long, phase:RoomPhase, mode:GameMode,
                   hostPlayerId:string, modeRevision:long, fieldRevision:long,
                   classicMapId:string, classicMapHash:string, classicConfigHash:string,
                   fieldMap:FieldMap?, fieldRules:FieldRules?, matchId:string?,
                   countdownRemainingMs:int, players:[RoomMember],
                   setupStage:FieldSetupStage, setupDrawerId:string?}

FieldSelf       = {playerId:string, position:PointM?, poseStatus:PoseStatus,
                   aimRad:double?, aimStatus:AimStatus}
PoliceBlip      = {position:PointM}
FieldBeam       = {progressTicks:int, requiredTicks:int}
MaterialOrigin  = {materialId:string, everPicked:boolean}
FieldGround     = {materialId:string, position:PointM}
FieldTarget     = {type:InteractionType, targetId:string}
FieldInteraction= {candidate:FieldTarget?, active:FieldTarget?, progressTicks:int,
                   requiredTicks:int, requiresRelease:boolean, blockedReason:FieldBlock}
FieldBlock      = NONE | NO_TARGET | RELEASE_REQUIRED | POSE_UNAVAILABLE | INVISIBLE | MATCH_ENDED
FieldThief      = {carriedMaterialId:string?, protection:Protection, protectionRemainingTicks:int,
                   groundMaterials:[FieldGround], deliveredMaterialIds:[string],
                   interaction:FieldInteraction}
FieldPlayerView = {matchId:string, tick:long, fieldRevision:long, mapHash:string, role:Role,
                   remainingTicks:int, marks:int, deliveredCount:int, exitsOpen:boolean,
                   self:FieldSelf, policeBlip:PoliceBlip?, beam:FieldBeam?,
                   origins:[MaterialOrigin], thief:FieldThief?}
FieldSnapshot   = {serverTimeMs:long, ackIntentSeq:long, view:FieldPlayerView}
```

- 房间最多两人，按入房顺序；有房员就必有房主。CLASSIC：`fieldMap/fieldRules/fieldReady` 为 null。FIELD：`fieldRules` 有值，未提交地图时 `fieldMap=null`；玩家无角色或在 RUNNING/FINISHED 时 `fieldReady=null`。有角色的 LOBBY/COUNTDOWN 成员，即使无有效定位，也有 `fieldReady`，用其状态解释为何不能准备。小偷 `aimReady=true`，警察要求新鲜有效朝向。
- `matchId` 只在 RUNNING/FINISHED 非空；`countdownRemainingMs` 只在 COUNTDOWN 非零。快照不是地图更新，不重复带地图；客户端必须先有同房间的锁定配置。
- `self.position` 在 VALID、OUT_OF_BOUNDS、IN_WALL 有值；后两种只作本人提示，不参加玩法。NO_POSE/TRACKING_LOST/STALE 为 null。本人朝向仅警察可有；`aimStatus=VALID` 才有 `aimRad`，位置不合法则禁用光束表现。小偷固定 `aimStatus=NOT_APPLICABLE`。
- **警察视图**：`policeBlip=null`、`thief=null`、`beam` 非空。只得到本人、照射进度和公共数据，任何情况下都不发小偷的位置、保护、携带状态、地上掉落坐标或轨迹。当前读条值为 `0..requiredTicks-1`，满值转成 marks，读条回到 0。
- **小偷视图**：`beam=null`、`thief` 非空，`policeBlip` 仅在双方 VALID 且距离符合时出现，内容只有警察当下位置。无需照射、朝向或遮挡判定。收到 null 立即清图标，不保留“上次看见”。
- `origins` 按物资 ID 排序：只传每个起点是否曾被拾取；警察仍能看静态任务点，不得到掉落后的位置或具体哪件交付。小偷通过自己的 `groundMaterials/deliveredMaterialIds` 还原状态，不因公共起点标记重复绘制。
- `FieldInteraction` 的 `progressTicks` 在无 active 时为 0；达到所需步数当步结算、清空 active。没有任何道具、卡、传送和虚拟速度字段。房间状态不广播任一方实时位置。

## 5. 位姿、交互输入与时效

```text
FieldPoseBody   = {modeRevision:long, fieldRevision:long, poseSeq:long,
                   tracking:boolean, position:PointM?, positionAgeMs:int?,
                   aimRad:double?, aimAgeMs:int?}
FieldIntentBody = {intentSeq:long, interactHeld:boolean, dropId:long?}
FieldLivePose   = {status:PoseStatus, position:PointM?, aimRad:double?}
FieldIntent     = {playerId:string, intentSeq:long, interactHeld:boolean, dropId:Long?}
FieldStepInput  = {tick:long, police:FieldLivePose, thief:FieldLivePose,
                   intents:[FieldIntent], departures:[Departure]}
FieldStepResult = {tick:long, marksChanged:boolean, policeBlipVisibilityChanged:boolean,
                   result:MatchResult?}
```

- 位姿由 C 推送新传感器帧；网关分配 `poseSeq` 按连接严格递增，跨本连接内的 LOBBY/COUNTDOWN/RUNNING 不重置。仅新帧或 LOST 状态变化才产生新 `poseSeq`；不得定时重发同一个点并当成新样本续命。
- `tracking=true` 要有 `position` 和 `positionAgeMs`，每轴在 `[-200,200]` m；`tracking=false` 时四个数据字段全 null。C 超出量程时发跟踪无效，不夹到地图边缘。角度与 `aimAgeMs` 同时有或同时无；小偷不上传朝向。年龄值为 0..5000 ms 的整数；年龄达到租约阈值的样本是业务上过期，不因结构正确而生效。
- C 向本地网关提供同一设备单调时钟的采样时间；网关在发送时换算为 age。B 用 `ageMs + max(0, serverNow - receivedAt)` 判定过期，达到 500 ms 时无效。没有跨设备相减或依赖壁钟，也不声称已测得单程网延。套用模拟时钟的测试须覆盖到达前已过期和到达后租约耗尽。
- B 依地图将位置标为 VALID/OUT_OF_BOUNDS/IN_WALL，区分未采样、LOST、STALE；只在引擎步边界传本步有效状态。A 仍以墙带和边界做玩法几何，不跨步沿用已失效位姿，不外推。
- `intentSeq` 按局重置。网关使用 `dropPressed` 的上升沿分配本局递增的 `dropId`，一脉冲一帧，不用定时重发；重复 `dropId` 只移除该脉冲，不能丢掉合法释放。A 接收同一步的全部边沿，B 不能只传最后一条。
- `FieldIntent.intentSeq=0` 只用于 B 的租约到期合成释放：`interactHeld=false,dropId=null`。网络不得用 0；合成释放不推进 ACK。警察不发送实地交互流，只有小偷上报按住和丢弃；警察的 `ackIntentSeq` 恒为 0。

## 6. B ↔ A Java 桥接

```java
public interface FieldGeometryService {
    FieldGeometry validateAndCompile(FieldMapDraft map, FieldRules rules)
            throws FieldMapException;
    PoseStatus classify(FieldMap map, PointM position);
    boolean isInStartZone(FieldMap map, FieldRules rules, Role role, PointM position);
}

public interface FieldMatchEngineFactory {
    FieldMatchEngine create(FieldMap map, FieldRules rules, long fieldRevision,
                            MatchInit init, FieldLivePose police, FieldLivePose thief);
}

public interface FieldMatchEngine {
    FieldStepResult step(FieldStepInput input);
    FieldPlayerView viewFor(String playerId);
    MatchResult abort();
}
```

`FieldMapException extends IllegalArgumentException` 提供 `String path()`，例如 `walls[0].doors[1]`，校验按原始请求数组索引定位；B 对外映射为 `INVALID_FIELD_MAP`。A 在 `com.lightchase.game.field` 实现 `DefaultFieldGeometryService`、`DefaultFieldMatchEngineFactory`。空位姿由 B 明确传 NO_POSE，不传 null。开局注入倒计时最后一次仍有效的实际位置，不把玩家传送到起点中心。从 tick=0 可取视图；每次 step 恰推进一 tick，结束后返回相同 result/tick、变化标记为 false，不再变更状态。变化标记比较相邻两拍的 marks 和小偷警察图标是否存在（不比较图标坐标）。B 在出站 `FieldSnapshot` 包装时间与已消费的 intentSeq；A 不知网络序号、房间阶段和墙钟。

## 7. C ↔ B Java 网关

```java
public interface GameGateway {
    void connect(ConnectionOptions options, GameGatewayListener listener);
    void setMode(GameMode mode);
    void submitMap(long baseFieldRevision, FieldMapDraft draft);
    void submitFieldDrawPreview(FieldDrawPreview preview);
    void confirmFieldSetup(ConfirmFieldSetup confirmation);
    void restartFieldDraw();
    void selectRole(Role role);
    void setReady(boolean ready);
    void submitFieldPose(FieldPoseFrame frame);
    void submitFieldIntent(FieldIntentFrame frame);
    void submitInput(InputFrame frame);
    void returnToLobby();
    void leaveRoom();
    void background();
    void close();
}

public interface GameGatewayListener {
    void onSession(SessionInfo session);
    void onControl(ControlStatus status);
    void onConnection(ConnectionStatus status);
    void onRoom(RoomSnapshot room);
    void onClassicView(PlayerView view);
    void onFieldView(FieldSnapshot snapshot);
    void onFieldDrawPreview(FieldDrawPreview preview);
    void onResult(MatchResult result);
    void onError(GatewayError error);
}
```

```text
FieldPoseFrame    = {tracking:boolean, position:PointM?, positionSampleAtMs:Long?,
                     aimRad:Double?, aimSampleAtMs:Long?}
FieldIntentFrame  = {interactHeld:boolean, dropPressed:boolean}
```

- `com.lightchase.network.WebSocketClientGateway` 实现统一网关。Android 位姿采样时间和网关租约共用 `System.nanoTime()/1_000_000` 单调时钟。网关根据房间状态填入协议序号和对局 ID。
- 所有网关动作非阻塞；控制先 PENDING 后终态，业务状态仍以 `onRoom` 为准。身份先于首次房间回调；清会话用 `onSession(null)`。回调不能假定在渲染线程，C 排队且按连接代次过滤。
- C 只在 FIELD 且有场地时在同一房间上下文发送位姿；在编辑阶段可在本地用定位辅助摆点，但不需要网络播点。MATCH 页面只走当前模式对应输入；经典和实地视图不互转。
- C 的发布与 B 的发送队列之间允许保留最新位置，但不能丢掉跟踪失效状态变更、按下/释放和丢弃边沿。有界队列及节奏见 02。

## 8. S0 交接清单

B 先发布公共 DTO/接口与严格解析所需的测试壳；A 审阅几何/时间/步语义；C 审阅字段可用性和单位；各方从同一提交编译。配置 fixture、地图 fixture、同房间快照 fixture、错误样例不可各自复制出另一套含义。所有接口未定义的“自动平衡”“道具”和“恢复历史场地”都不应自行补实现。
