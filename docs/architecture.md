# 星舰架构与开发约定

**适用范围**　Alpha.34 巡航开发版，Minecraft Java 1.21.1、NeoForge 21.1.248、JDK 21。默认版本属性保留 Alpha.26，开发包使用 [独立构建参数](cruise-visuals.md)。历史 Alpha.21 的 G0 试验记录仍可查阅。

## 先确定操作的是哪种实体

[Starship](../src/main/java/dev/starship/Starship.java) 保留两套实体注册。`/starship g1` 在 `starship:test_cabin` 上运行可行走的真实甲板。`SpacePlan` 的 0–3 号用于 G0 试验舱，4 号为冈格尼尔，5 号为白昼号。`/starship spawn` 则使用 `starship:daylight` 和 `starship:gungnir` 的旧版骑乘实体。请保留这些标识，避免旧存档失效。

### G1 功能入口

| 职责 | 代码位置 | 变更时联查 |
| --- | --- | --- |
| 舰型、碰撞和入口 | [CabinPlan](../src/main/java/dev/starship/cabin/CabinPlan.java)、[DockIndex](../src/main/java/dev/starship/cabin/DockIndex.java) | [Flank 资源](gungnir-flank.md)、白昼号舱门、D4 引力井、雨线和同型多舰 |
| 乘员、座位、输入 | [CabinEntity](../src/main/java/dev/starship/cabin/CabinEntity.java)、[CabinInput](../src/main/java/dev/starship/cabin/CabinInput.java) | 会话、驾驶钥匙、座椅命中、按键顺序、电梯偏移及离舰交接 |
| 舱内建造和容器 | [CabinInterior](../src/main/java/dev/starship/cabin/CabinInterior.java)、[CabinGrid](../src/main/java/dev/starship/cabin/CabinGrid.java)、[CabinMenus](../src/main/java/dev/starship/cabin/CabinMenus.java) | 活动房间或休眠快照持有机器状态。保留原生库存、菜单校验、预测撤销和读档升级 |
| 驾驶、巡航、跃迁 | [CabinTravel](../src/main/java/dev/starship/cabin/CabinTravel.java)、[CabinNavigation](../src/main/java/dev/starship/cabin/CabinNavigation.java)、[HighFlight](../src/main/java/dev/starship/cabin/HighFlight.java) | 到站净空、区块票释放、重接与无乘员抵达。高空重接复核菜单，跃迁准备会关菜单 |
| 视角、地表和投影 | [CabinClient](../src/client/java/dev/starship/client/CabinClient.java)、[FlightGround](../src/client/java/dev/starship/client/FlightGround.java)、[CabinRenderer](../src/client/java/dev/starship/client/CabinRenderer.java) | 角色所属舰、镜头插值、天气、阴影通道及换世界清理 |
| 页面和控件 | [BridgeScreen](../src/client/java/dev/starship/client/BridgeScreen.java)、[通用 UI](../src/client/java/dev/starship/client/ui) | 小分辨率、双语、返回焦点、标记点编辑和服务端动作校验 |

**位姿与同步**　`pose()` 给出服务器当前物理位置。高空期间 `navigationPose()` 可沿航迹前进，物理舰体保留在已加载区域，目标整舰检查通过后再迁移。显示使用插值位姿。重接时先同步舰体，再调整乘员和镜头。

**协议与存档**　当前移动空间协议为 22。登舰会话 `session`、转移代次 `epoch`、航段 `leg` 与舱室修订号 `revision` 分别校验。`DRIVE` 使用 `sequence` 携带航段。离舰允许同一有效会话跨航段交界处理。`NavMode` 已使用低 4 位全部 16 个取值，位 4 表示自动驾驶。新增设备需要独立状态，避免改动现有枚举顺序、地址映射或旧存档键。

### 共享约定

一艘舰只有一个刚性位姿。服务端负责运动、登舰、舱内碰撞与装修，客户端负责采集输入、插值和绘制。飞行规则只使用推进参数，乘员人数和装饰数量不改变速度。当前独立实现不依赖 Sable、VS 或机械动力。

## 基础模块、旧舰与共用接入位置

| 要改的功能 | 主要位置 | 改动时一起检查 |
| --- | --- | --- |
| 推进器、制动、转向 | [Flight](../core/src/main/java/dev/starship/core/flight/Flight.java) 与 [FlightLimits](../core/src/main/java/dev/starship/core/design/FlightLimits.java) | 速度上限、失去输入、碰撞拒绝与航向跨界 |
| 巡航速度、航程和到站条件 | [CruiseDrive](../cruise/src/main/java/dev/starship/cruise/CruiseDrive.java)、[Voyage](../cruise/src/main/java/dev/starship/cruise/Voyage.java)、[CruiseController](../src/main/java/dev/starship/navigation/CruiseController.java) | 高度、世界边界、转移前后取消语义、客户端确认 |
| 目标区块与调度额度 | [ChunkArea](../cruise/src/main/java/dev/starship/cruise/ChunkArea.java)、[ArrivalTickets](../src/main/java/dev/starship/platform/ArrivalTickets.java) | 旋转后的舱门与舰体、负坐标、邻舰、票据生命周期 |
| 舰体尺寸、地板、家具、可摆放范围 | [尺寸表](../core/src/main/resources/dev/starship/core/design/daylight.properties)、[DaylightSpec](../core/src/main/java/dev/starship/core/design/DaylightSpec.java) 与 [DeckPlan](../core/src/main/java/dev/starship/core/design/DeckPlan.java) | 模型包围盒、舱门、通道、旧版存档格子 |
| 驾驶权、乘员状态与每刻执行顺序 | [ShipSimulation](../core/src/main/java/dev/starship/core/simulation/ShipSimulation.java) | 满员换位、离舰、重新加载与多舰隔离 |
| 舱内行走和装修 | [Walker](../core/src/main/java/dev/starship/core/interior/Walker.java) 与 [Interior](../core/src/main/java/dev/starship/core/interior/Interior.java) | 乘员占位、跳跃净空、中央过道与编辑冷却 |
| G0 随动、支撑和建造 | [MovingSpace](../moving-space/README.md) 与 [CabinEntity](../src/main/java/dev/starship/cabin/CabinEntity.java) | 在舱与支撑分离、视线、半砖、旧包、转向与断线 |
| G0 机器和转移 | [CabinInterior](../src/main/java/dev/starship/cabin/CabinInterior.java)、[CabinMenus](../src/main/java/dev/starship/cabin/CabinMenus.java) 与 [CabinTravel](../src/main/java/dev/starship/cabin/CabinTravel.java) | 库存唯一性、会话关停、区块释放、名单冻结、只提交一次 |
| G0 容器和掉落物 | [CabinColumn](../src/main/java/dev/starship/cabin/CabinColumn.java)、[LooseCargo](../src/main/java/dev/starship/cabin/LooseCargo.java) | 保留原版物品实体、生成位置和速度，碰撞使用更新后的方块形状，放置预测不能注册真实机器 |
| G0 活动实体 | [DeckResidents](../src/main/java/dev/starship/cabin/DeckResidents.java)、[BodyIndex](../moving-space/src/main/java/dev/starship/space/cabin/BodyIndex.java) | 世界独立保存实体，船记录 UUID 与局部坐标。转向不重排局部索引，离舰或卸载后清理引用 |
| G0 固定坐垫 | [CabinSeat](../src/main/java/dev/starship/cabin/CabinSeat.java)、[CreateSeat](../src/main/java/dev/starship/cabin/create/CreateSeat.java)、[SeatSave](../src/main/java/dev/starship/cabin/create/SeatSave.java) | 实体注册和乘坐前分别验证，座位占用、骑乘高度与下座交给机械动力，存档保留安全站位 |
| 世界、区块、视线和权限 | [ShipSpace](../src/main/java/dev/starship/platform/ShipSpace.java) 与 [ShipAccess](../src/main/java/dev/starship/platform/ShipAccess.java) | 世界边界、未加载区块、命令和发包两条入口 |
| 生成、挂载与实体生命周期 | [Starship](../src/main/java/dev/starship/Starship.java)、[ShipCommands](../src/main/java/dev/starship/command/ShipCommands.java)、[ShipEntity](../src/main/java/dev/starship/ship/ShipEntity.java) | 实机生成、离舰、多人驾驶权、实体重新加载 |
| 网络与同步 | [ShipProtocol](../src/main/java/dev/starship/network/ShipProtocol.java) 与 [ShipTracker](../src/main/java/dev/starship/ship/ShipTracker.java) | 旧协议、带宽、恶意或过期输入、后来加入的观察者 |
| 存档 | [ShipSave](../src/main/java/dev/starship/storage/ShipSave.java) 与 [DecorCodec](../src/main/java/dev/starship/storage/DecorCodec.java) | 旧版样本、未知字段、损坏项和无损回写 |
| 输入、网格、渲染 | [client 源集](../src/client/java/dev/starship/client) | 资源重载、透光部件、舱门、专用服务端类隔离 |

## 依赖方向

下图的箭头表示代码依赖。Alpha.10 将核心、定点远航、移动空间、游戏接入和客户端合为一个模组 JAR。MovingSpace 仍可单独构建与检查。

```mermaid
flowchart TD
    A["Starship 注册入口"] --> B["command · network"]
    A --> C["ship 实体与同步"]
    D["client 输入与渲染"] --> B
    D --> C
    B --> C
    B --> R
    C --> E["platform 世界和权限"]
    C --> F["storage 存档和编码"]
    C --> G["core.simulation 每舰状态"]
    C --> N["navigation 巡航接入"]
    N --> E
    N --> V["cruise 航程和区块范围"]
    E --> V
    V --> K
    G --> H["core.flight 飞行"]
    G --> I["core.interior 舱内"]
    H --> J["core.design 舰型与布局"]
    I --> J
    E --> J
    F --> J
    J --> K["core.geometry 局部坐标"]
    M["moving-space 移动空间"] --> K
    A --> R["cabin · G0 试验舱与 G1 舰体"]
    R --> M
    R --> V
    R --> E
    D --> R
    R --> C
    R --> J
```

- `:core` 是独立 Gradle 子项目。生产代码只依赖 JDK，构建检查编译和运行时依赖。飞行和舱内互不引用，在 `ShipSimulation` 汇合。核心只接受值对象及小范围查询函数，不持有 `Level`、`Player`、注册表、NBT 或渲染对象。
- `:cruise` 是另一个独立子项目，只使用 JDK 和 `:core` 的几何类型。核心不引用巡航。主项目在注册舰型时提供巡航推进参数，省略该参数的舰型保留常规驾驶。架构测试约束这条依赖方向。
- `:moving-space` 使用 `:core` 的 `Point`、`Pose`、`Cell` 和 `Box`。模块计算随动、支撑、走跳、碰撞、相机避让、命中格、输入重放和脚本航线。游戏接入层处理权限、玩家、方块、菜单、世界碰撞与同步。服务端保留原版移动包校验。
- 根项目 `src/main` 负责对接 Minecraft 与 NeoForge。世界查询、输入处理、存档和同步各有入口。命令与网络调用同一个实体接口，业务规则留在核心。
- `src/client` 单独编译，仅在物理客户端注册事件。实体两端共用的位姿插值不引用客户端类。主代码不链接渲染器、按键或专用客户端 API。
- `src/smoke` 只在显式启用 `-Psmoke` 或 `-PserverSmoke` 时进入对应开发实例。JUnit、ArchUnit、测试世界和自动操纵程序不进入发行包。

### 从编译到打包的检查

- [核心几何接口](../core/build.gradle)只导出 `dev.starship.core.geometry` 里的类供 `:cruise` 和 `:moving-space` 编译。这样可以拦截编译时会被内联的跨层常量。[verifyCoreOnly](../gradle/core-only.gradle) 独立核对两个模块的生产编译和运行时类路径，禁止它们互相依赖或引入整个核心、游戏接入层与第三方库。
- [SpaceArchitectureTest](../moving-space/src/test/java/dev/starship/space/SpaceArchitectureTest.java) 核对核心几何接口和移动空间 JAR 的全部类。除自身与 `java.*` 外，只允许引用上述四个几何类型。检查还覆盖错放的类、嵌套 JAR 和一级子包之间的循环依赖。
- [ArchitectureTest](../src/test/java/dev/starship/ArchitectureTest.java) 检查模组 JAR 的依赖方向、包循环和客户端引用。[DistributionTest](../src/test/java/dev/starship/DistributionTest.java) 核对主要类、模型、模组版本和中英文本，拦截误打包的测试类与第三方库。反射和实际加载环境仍需要实机验证。

## G0 试验舱的数据归属

只用一个刚性舰体位姿。脚底位置、碰撞和命中点都用舱内坐标。投影到世界发生在运动完成以后。机器查询相邻方块时使用另一个稳定的整数地址。两种换算各有入口，切勿把机器地址传给玩家传送、地形票据或普通实体生成逻辑。

| 数据 | 写入方和读者 | 约束 |
| --- | --- | --- |
| 乘员、脚底和朝向 | [CabinEntity](../src/main/java/dev/starship/cabin/CabinEntity.java) → [CrewDelta](../src/main/java/dev/starship/cabin/CrewDelta.java) → [CrewView](../src/main/java/dev/starship/cabin/CrewView.java) | 最多 8 人。登舱分配会话，成员变化发全表，其他刻只发变化。客户端输入包含按键、相对视角和序号，最终位置由服务端计算 |
| 操作输入 | [CabinClient](../src/client/java/dev/starship/client/CabinClient.java) 和 [CabinMovement](../src/client/java/dev/starship/client/mixin/CabinMovement.java) | 保留原版按键、冲刺和创造飞行切换。客户端发送操作意图，服务端从玩家当前能力取得飞行权限与速度。站立空间不足时保持潜行，甲板运动只积分一次 |
| 个人走跳 | [Walker](../moving-space/src/main/java/dev/starship/space/cabin/Walker.java) 在两端共用 | 服务器最多缓冲 4 步，每刻执行至多一步。缺包短暂停顿，持续静默时松开方向键，按当前飞行能力悬停或下落。客户端最多重放 32 步。跃迁切换批次，清空先前输入 |
| 材质与攀爬 | [Footing](../moving-space/src/main/java/dev/starship/space/cabin/Footing.java) 和 [CabinFooting](../src/main/java/dev/starship/cabin/CabinFooting.java) | 游戏层只查询当前舰的脚下支撑、脚边方块和玩家属性。运动层计算惯性、速度、跳跃、回弹和攀爬。服务端、客户端与校正时重放的按键走同一条路径 |
| 重登和延迟恢复 | [CrewReturn](../src/main/java/dev/starship/cabin/CrewReturn.java) 与 [CrewProjection](../src/client/java/dev/starship/client/CrewProjection.java) | 只在登录时短暂等待已保存的舱体，主动走远、跨维度、失权或 100 刻超时后释放。客户端停顿后若登舰会话、航程及上次投影仍匹配，继续用船内坐标。玩家传送离舰时恢复原版控制 |
| 队友动作 | [RemoteMotion](../moving-space/src/main/java/dev/starship/space/cabin/RemoteMotion.java) 只处理其他船员 | 从静止起步时预留至多 1 刻。最多保留 6 个已确认的相对姿态，逐刻播放。长时间停顿、会话变化、跃迁或结构阻挡会让镜头改从最新姿态开始。服务端的碰撞与交互仍使用当刻位置 |
| 视角、步态 | [CabinClient](../src/client/java/dev/starship/client/CabinClient.java) 与 [CrewProjection](../src/client/java/dev/starship/client/CrewProjection.java) | 将脚底的前后两点分别用船的前后位姿投影。视角只插值船的转角。步幅、脚步声、落地和身体偏转取自相对位移 |
| 破坏与显示 | [CabinMining](../src/main/java/dev/starship/cabin/CabinMining.java) 和 [PendingBreaks](../moving-space/src/main/java/dev/starship/space/cabin/PendingBreaks.java) | 原版服务端判定破坏。客户端只暂时跳过已挖完的格子，更新表面和选择射线。拒绝按请求号恢复，离舰、换场景或超时也恢复。库存、方块实体与玩家碰撞保留到权威更新 |
| 方块状态、设备与计划刻 | [CabinInterior](../src/main/java/dev/starship/cabin/CabinInterior.java) → [Workshop](../src/main/java/dev/starship/cabin/Workshop.java) → [CabinColumn](../src/main/java/dev/starship/cabin/CabinColumn.java) | 首次登船时按舰号保留地址，首次使用时才打开空舱的列。工作时由真实方块实体管理库存，休眠时由舰体 NBT 保管。玩家和活动实体都离开后，按原有休眠条件快照并注销 |
| 碰撞、选择和显示 | [CabinLayout](../src/main/java/dev/starship/cabin/CabinLayout.java)、[CabinDelta](../src/main/java/dev/starship/cabin/CabinDelta.java) | 碰撞和选取轮廓分别缓存。结构修订号随块种或形状变更。初次追踪、唤醒与休眠传全景，平时按位图读取改动。只用原生更新标签，单格上限 8 KiB、单包合计 512 KiB，超过预算略去该显示标签 |
| 准星和使用顺序 | [CabinPicking](../src/client/java/dev/starship/client/mixin/CabinPicking.java) 与 [CabinUse](../src/client/java/dev/starship/client/mixin/CabinUse.java) | 将方块命中点换算到玩家所在世界，原版与实体比较距离。只有胜出的方块返回舱内地址。原版决定主手、副手和空中使用。客户端放置中的临时写入只在本次调用内可见，最终显示由舱内同步决定 |
| 交互与原生菜单 | [CabinInteraction](../src/main/java/dev/starship/cabin/CabinInteraction.java)、[CabinMenus](../src/main/java/dev/starship/cabin/CabinMenus.java) | 服务端核对会话、航程批次和命中的方块，放置时也核对相邻格。移动中的点击只等待已入队的对应步子，再查持物和射线。原版物品按自身的液体模式选取目标。开箱后保留原生菜单的距离、权限和槽位校验，另查舰船与设备身份，无需持续瞄准 |

### 接入点与生命周期

1. [服务端及通用 Mixin](../src/main/resources/starship.cabin.mixins.json) 处理预留区域的区块查询、方块实体刻、计划刻、声音、开箱人数、漏斗取物和菜单距离。预留区域位于可游玩地形之外。普通世界坐标直接走原有路径。
2. [客户端 Mixin](../src/main/resources/starship.client.mixins.json) 处理镜像区块，以及参与试验舱的本地位置发送和步态。仅同时发现 Create 和 Flywheel 时才加载[附加渲染配置](../src/main/resources/starship.create.mixins.json)。舱内动力方块使用 Create 自带的逐块渲染，地面的实例化路径保持原状。
3. [LegacyRig](../src/main/java/dev/starship/cabin/LegacyRig.java) 只处理 Alpha.8 原有的七格预设。新快照写盘并在后续读取成功后，才清理旧位置。未知方块或无法还原的设备保持原始归档并拒绝启用。测试验收见 [G0.8](g0-8-acceptance.md)。

## 旧版骑乘实体的一次操纵

1. 客户端发送按键位。状态改变立即发送，非零输入每 4 刻续发一次。服务器不接受客户端指定的舰船、速度、方块 ID 或目标格。
2. NeoForge 在主线程处理消息，从发送者实际载具取舰，再检查存活、创造模式、权限和角色。乘客装修时才向服务端查询视线。两次编辑至少间隔 3 刻。
3. 每艘舰在服务端独立推进。按 20 刻每秒计算，最后一次输入过去超过 10 刻后按松键处理。所有乘员以同一个起始航向移动，再计算舰体候选位姿。驾驶员离舰、失权或转入客舱时立即停车。
4. 常规飞行由 `ShipSpace` 检查起止包围盒的并集，为旋转圆弧增加余量。先判断高度、边界和邻近区块是否已加载，再查询地形碰撞。被拒绝时保留原位姿并清空速度。巡航期间停止常规推力，只调用 `tickCabin` 推进舱内移动，舰体由到站流程统一转移。
5. Minecraft 实体保存全局位姿。乘员发生变化时才发布局部坐标，装修成功或加载时才发布整份装修表。客户端从只读快照绘制，不逐刻解析模型，也不通过渲染包围盒决定能否生成。

运行时的乘员编号、按键、编辑冷却、驾驶权、速度和插值目标不进入模组存档。重新加载后从停泊状态开始。原版可能自行恢复骑乘关系，恢复骑乘不授予驾驶权。

### G0 实体边界

[碰撞入口](../src/main/java/dev/starship/cabin/mixin/ResidentMotion.java)只在需要舱内方块形状的计算中变换包围盒和位移。地面导航在船内建立节点，控制器收到的是当前帧的世界坐标。投掷物命中返回世界命中点和原方块地址。实体经过原版实体管理器注册以后，其自身的世界位置始终保持在可玩区域。新增兼容先检查这些公共入口，避免注册各个生物的独立更新逻辑。

Alpha.21 的 G0 协议 15 在已有的 `starship:cargo` 相对位置消息中标记普通活动实体，按舰船、转移代数、实体 ID 和 UUID 关联。客户端下载初始位置，之后只校正相对运动。实体的创建、销毁、装备与生命值等仍由原版同步。存档中的 `Residents` 只保存 UUID 与坐标。旧档没有该字段时按空集合处理。限制见[实体验收](g0-15-4-acceptance.md)。

## 旧版骑乘实体的坐标、存档与协议

**局部坐标**　1 格为 1 米，角度用度。航向 0 时 +Z 指向舰首，+X 指向左舷，+Y 向上。正航向转向世界 −X。玩家位置以脚底为准。装修格 `Cell` 的 X 是中心，Y 和 Z 为下边界，Y 相对第一层地板。坐标变换统一使用 `Pose` 与 `Cell.bounds`。模型烘焙负责 Blender 轴向转换。

**多层甲板**　[冈格尼尔级布局](../Gungnir/layout.py)与建模脚本共同生成[甲板定义](../core/src/main/resources/dev/starship/core/design/gungnir.properties)。四层地板相对 D1 的偏移依次为 0、−7、−12 和 −19 格，早期舰桥装修的坐标保持不变。升降台沿舰体中线贯穿四层，服务端检查脚底范围、按键变化与目标楼层。玩家与家具、舱壁和装修的碰撞都在舰内局部坐标中计算。

**可见性**　游戏加载时读取共用网格。客户端按距离、门窗、房间、视锥与观察方向筛选批次，舷窗只检查视线在舱内实际穿过的舱壁。装修改变时更新邻接关系，镜头移动只需判断可能朝向镜头的面是否都被实心邻块覆盖。检查方法与原始数据见[渲染验证](gungnir-performance.md)。

**整格主舱**　[甲板图](daylight-grid.svg)和 Blender 源模型都从同一份尺寸表读取列数、纵向边界、窗洞与桌位。主舱的 X 边界为 ±3.5，Z 区间为 [−13, 11)，甲板 Y = 0，顶棚 Y = 3。中间一格与舱门前的横向通道保留通行。游戏使用四个长 3 格、宽 1 格、高 2 格的包围盒表示成组的桌椅。净空检查、家具模型和舷窗边角由 Blender 射线检查及 Java 测试共同覆盖。客户端与服务端应使用相同的模型和布局版本。

| 约定 | 当前值 | 修改原则 |
| --- | --- | --- |
| 实体标识 | `starship:daylight`、`starship:gungnir` | 发布后保持稳定，重命名需要迁移 |
| 存档格式 | 整数 `StarshipFormat = 1`，`Decor` 为复合标签 | 每个键为局部 `BlockPos.asLong()` 的十进制字符串，值为完整方块注册名。缺少版本号按旧格式尝试读取 |
| 上行协议 | 版本 `1`，`starship:input` 和 `starship:edit` | 前者一个字节，低七位按前、后、左、右、升、降、制动排列。后者一个布尔值表示放置或移除 |
| 巡航回执 | 新增必需通道 `starship:cruise_ready`，版本 `1` | 仅含 16 字节航次 UUID。服务端按实际骑乘关系和当前航次校验。航点由驾驶指令选择，回执没有定位权限 |
| 实体同步 | 顺序为 `PILOT`、`DECK`、`BLOCKS`、`CRUISE` | 驾驶员运行时 ID、乘员甲板偏移、装修表、临时航程快照。后者在阶段变化和飞行期间每 5 刻更新。两端需要相同版本 |
| 二进制网格 | 白昼号 `DLT1`，冈格尼尔级 `GNR3`，均使用 GZIP 压缩 | `GNR3` 在 `GNR2` 顶点流尾部附带方向遮挡表。读取时验证数量、坐标、标记、纹理范围和尾部，快速预览仍可读 `GNR2` |

**保存失败时保护已有数据**　遇到未知版本、未识别的 `Starship*` 字段、标签类型错误或无效装修项，保留原始的 `Starship*` 与 `Decor` 字段，禁止通过本模组装修或移除该舰。只有版本可读时才显示已验证的格子。保护范围不包括原版命令、其他模组或直接修改存档。新增持久化字段沿用 `Starship` 前缀，格式变化先加旧数据测试，再写迁移。网络版本和存档版本分别维护。

## 扩展时的取舍

- **高速航行**　[巡航模块与验证](high-speed-flight.md)说明已实现的阶段、区块申请、超时、取消、同步和当前限制，并保留 Project MACH 调研记录。
- **推进器升级**　使用对应的 `FlightLimits`，飞行求解无需访问仓库、乘员和装饰。已有测试用另一套推进参数和容量创建了不同规格的舰。
- **新增舰型**　创建独立 `ShipSpec`，注册新的实体 ID 和模型渲染器，扩展生成命令的舰型选择。复核附近舰锚点搜索余量、跟踪距离、转向后的扫掠范围和舱门位置。当前最大舰为[冈格尼尔级](../core/src/main/java/dev/starship/core/design/GungnirSpec.java)，锚点在舰体中段，邻舰搜索外扩 64 格。
- **新增互动设备**　先确定设备状态归属、服务端操作校验、保存格式和同步频率。两艘原型舰的装修只接受惰性方块。[G0 通用移动空间](g0-engine.md) 默认允许注册方块，由 [cabin_excluded](../src/main/resources/data/starship/tags/block/cabin_excluded.json) 隔离已知存在外部副作用的个例。针对新设备，在新测试档核对双端渲染、相邻能力、菜单有效性、库存唯一性、休眠和冷启动。
- **更大舱室**　移动只查询脚下附近的格子，服务端选取装修目标时沿视线逐格检查。每次编辑仍同步整张装修表。扩大范围前分别量取服务器每刻耗时、编辑数据量和客户端绘制耗时，再决定是否引入增量同步。

## 合入前验证

| 变更 | 最小验证 |
| --- | --- |
| 纯规则 | `.\gradlew.bat checkFlight`，运行三个 Java 模块的检查。为新增规则补正常、边界和失败用例 |
| 任何交付版本 | `.\gradlew.bat build`，包括核心测试、主项目测试、依赖与产物检查、实机测试代码编译 |
| 驾驶、舱内、渲染、实体生命周期、网络或存档 | 再执行 `.\gradlew.bat -Psmoke runClient`，查看 `build/smoke/result.txt` 及截图 |
| 联机行为 | 额外用专用服务器与两个客户端验证驾驶权争用、中途加入、断线和重连 |
| 存档升级 | 用旧世界的副本测试升级、保存、退出与重进，核对装修和位置 |

Windows 和 Linux 的 [CI 配置](../.github/workflows/build.yml) 运行无界面的 `build`，不启动游戏、不发布。实机测试在独立目录创建新世界，使用数据包模拟操纵，无法代替多人、真实键鼠、光影和长时间性能测试。
