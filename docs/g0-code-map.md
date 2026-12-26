# 星舰代码结构与 G0-A 改动清单

**本地基线**　0.1.0-alpha.7 · Minecraft Java 1.21.1 · NeoForge 21.1.248 · JDK 21

以下是接入前的历史快照，以 Alpha.7 基线 `712419f` 和 G0-0.3 本地提交 `24075af` 为准。Alpha.8 的实现与验证见 [G0 试验舱](g0-acceptance.md) 和 [架构文档](architecture.md)。

## 1　先认清项目边界

[settings.gradle](../settings.gradle) 定义根项目 starship 和三个子项目。[build.gradle](../build.gradle) 将模拟、旧版定点远航、游戏接入和客户端合为同一个模组 JAR。MovingSpace 暂时单独构建。现有工程没有 Sable 依赖。下表按 Java 源文件统计，不含构建目录、模型脚本和资源文件。

| 目录 | 文件数 | 入口与职责 |
| --- | ---: | --- |
| [core/src/main](../core/src/main/java/dev/starship/core) | 14 | [ShipSimulation](../core/src/main/java/dev/starship/core/simulation/ShipSimulation.java) 协调每艘舰的驾驶、乘员和装修。设计、飞行、几何、舱内、按键各有独立包。生产代码只依赖 JDK |
| [cruise/src/main](../cruise/src/main/java/dev/starship/cruise) | 3 | [CruiseDrive](../cruise/src/main/java/dev/starship/cruise/CruiseDrive.java) 管参数，[Voyage](../cruise/src/main/java/dev/starship/cruise/Voyage.java) 管状态转换，[ChunkArea](../cruise/src/main/java/dev/starship/cruise/ChunkArea.java) 计算区块范围。仅使用核心的几何类型 |
| [moving-space/src/main](../moving-space/src/main/java/dev/starship/space) | 1 | [SpaceMotion](../moving-space/src/main/java/dev/starship/space/motion/SpaceMotion.java) 根据已确认的前后位姿计算同一局部点的世界位置。尚未接入游戏 |
| [src/main](../src/main/java/dev/starship) | 14 | [Starship](../src/main/java/dev/starship/Starship.java) 注册两种实体类型。[ShipEntity](../src/main/java/dev/starship/ship/ShipEntity.java) 对接世界、实体生命周期、乘员和模拟。另有命令、网络、平台查询、导航、存储 |
| [src/client](../src/client/java/dev/starship/client) | 13 | [ClientEvents](../src/client/java/dev/starship/client/ClientEvents.java) 采集输入，[ShipRenderer](../src/client/java/dev/starship/client/ShipRenderer.java) 画两类舰体与装修。包括遮挡、放置预览、旧版远航仪表与星流 |
| [src/smoke](../src/smoke/java/dev/starship/smoke) | 3 | [ClientSmoke](../src/smoke/java/dev/starship/smoke/ClientSmoke.java) 自动试飞，[ModelReview](../src/smoke/java/dev/starship/smoke/ModelReview.java) 机位检查，[SchematicSmoke](../src/smoke/java/dev/starship/smoke/SchematicSmoke.java) 方块结构检查。开发环境按需加载 |
| [core 测试](../core/src/test/java/dev/starship/core) / [cruise 测试](../cruise/src/test/java/dev/starship/cruise) / [MovingSpace 测试](../moving-space/src/test/java/dev/starship/space) / [根项目测试](../src/test/java/dev/starship) | 7 + 1 + 2 + 10 | [SpaceArchitectureTest](../moving-space/src/test/java/dev/starship/space/SpaceArchitectureTest.java) 检查独立模块，[ArchitectureTest](../src/test/java/dev/starship/ArchitectureTest.java) 和 [DistributionTest](../src/test/java/dev/starship/DistributionTest.java) 检查模组 JAR |

**资源路径**　[白昼号](../Daylight/build.py) 与 [冈格尼尔级](../Gungnir/build.py) 的建模脚本保留在仓库中。游戏加载[烘焙模型](../src/main/resources/assets/starship/models)，舰内布局取自[两份尺寸定义](../core/src/main/resources/dev/starship/core/design)。实体注册尺寸为 1×1，模型与舰体范围另行计算。仅扩大注册尺寸无法产生可行走的舱室。

## 2　一次操作怎样生效

| 场景 | 当前调用路径 | 关键边界 |
| --- | --- | --- |
| 登舰 | [ShipCommands L72](../src/main/java/dev/starship/command/ShipCommands.java#L72) → [ShipEntity L156](../src/main/java/dev/starship/ship/ShipEntity.java#L156) → [ShipSimulation L83](../core/src/main/java/dev/starship/core/simulation/ShipSimulation.java#L83) | 两种角色都会骑乘。驾驶员定位到驾驶台，乘客定位到入口 |
| 常规飞行 | [ClientEvents L60](../src/client/java/dev/starship/client/ClientEvents.java#L60) → [ShipProtocol L35](../src/main/java/dev/starship/network/ShipProtocol.java#L35) → [ShipEntity L207](../src/main/java/dev/starship/ship/ShipEntity.java#L207) → [ShipEntity L257](../src/main/java/dev/starship/ship/ShipEntity.java#L257) → [ShipSimulation L175](../core/src/main/java/dev/starship/core/simulation/ShipSimulation.java#L175) → [Flight](../core/src/main/java/dev/starship/core/flight/Flight.java) | 服务端计算候选位姿，[ShipSpace L57](../src/main/java/dev/starship/platform/ShipSpace.java#L57) 检查整舰经过的地形。通过才应用，否则停车 |
| 舱内行走 | [ShipSimulation L150](../core/src/main/java/dev/starship/core/simulation/ShipSimulation.java#L150) → [Walker L16](../core/src/main/java/dev/starship/core/interior/Walker.java#L16) → [Interior L55](../core/src/main/java/dev/starship/core/interior/Interior.java#L55) → [ShipTracker L35](../src/main/java/dev/starship/ship/ShipTracker.java#L35) → [ShipEntity L177](../src/main/java/dev/starship/ship/ShipEntity.java#L177) | 按甲板高度求局部脚底坐标，再用 [Pose L11](../core/src/main/java/dev/starship/core/geometry/Pose.java#L11) 转换到世界，由骑乘回调定位玩家 |
| 装修 | [ClientEvents L47](../src/client/java/dev/starship/client/ClientEvents.java#L47) → [ShipProtocol L43](../src/main/java/dev/starship/network/ShipProtocol.java#L43) → [ShipEntity L232](../src/main/java/dev/starship/ship/ShipEntity.java#L232) → [ShipSpace L111](../src/main/java/dev/starship/platform/ShipSpace.java#L111) → [Interior L36](../core/src/main/java/dev/starship/core/interior/Interior.java#L36) | 客户端只提交放置或移除意图，服务端重算射线。成功后同步装修表，[ShipSave](../src/main/java/dev/starship/storage/ShipSave.java) 保存局部格和材料名 |
| 旧版“巡航”（跃迁原型） | [CruiseController L42](../src/main/java/dev/starship/navigation/CruiseController.java#L42) → [Voyage](../cruise/src/main/java/dev/starship/cruise/Voyage.java) 与 [ArrivalTickets](../src/main/java/dev/starship/platform/ArrivalTickets.java) → [CruiseController L104](../src/main/java/dev/starship/navigation/CruiseController.java#L104) | 航程模拟留在起点。转移、回执和通知依赖实际骑乘者 |

当前主代码与客户端共有 10 个文件直接查询或操作骑乘关系。驾驶席仍可保留骑乘。需要拆开的是三项信息，分别为谁在驾驶、谁在舱内、脚下踩着什么。乘员跳起时暂时失去支撑，仍属于同一艘舰。

## 3　G0-A 首批改动与顺序

首包用 7 × 8 × 3 格净空的单层试验舱和脚本航线。保留旧舰与原有存档路径。试验舱独立启用，仅使用脚本飞行。下列新类名仅用于说明职责，可在实现时调整。

| 顺序 | 现有代码与问题 | 拟修改内容 | 最小通过条件 |
| --- | --- | --- | --- |
| 01　在舱身份 | [ShipSimulation L77](../core/src/main/java/dev/starship/core/simulation/ShipSimulation.java#L77) 以 Rider 管理角色。[ShipEntity L141](../src/main/java/dev/starship/ship/ShipEntity.java#L141) 统计骑乘容量，[ShipEntity L263](../src/main/java/dev/starship/ship/ShipEntity.java#L263) 无骑乘者便结束更新。[ShipCommands L87](../src/main/java/dev/starship/command/ShipCommands.java#L87) 同样据此判空 | 在 core.simulation 分开维护成员、操纵资格和接触状态。服务端统一计算占员。驾驶员离座仍制动，试验航线另设驱动。重连、离舱、死亡与卸载时清理临时状态 | 仅剩站立乘员时仍更新舱室、占用名额且不能删舰。跳跃无重复入舱，旧舰驾驶权不变 |
| 02　接入玩家运动 | [ShipEntity L177](../src/main/java/dev/starship/ship/ShipEntity.java#L177) 只通过骑乘回调安置玩家。[ShipEntity L318](../src/main/java/dev/starship/ship/ShipEntity.java#L318) 的镜头随动也只遍历骑乘者 | 复用 [Pose](../core/src/main/java/dev/starship/core/geometry/Pose.java)。调用 [SpaceMotion](../moving-space/src/main/java/dev/starship/space/motion/SpaceMotion.java) 计算支撑位移，补充游戏层玩家移动接入。先在静止甲板验证碰撞和落地，再叠加本刻实际通过碰撞检查的舰体位移。客户端与服务端每刻各计算一次，禁止重复加位移 | 玩家脱离骑乘后仍可稳定站住。碰壁刹停不把人送进墙。两名玩家从舱内外观察时位置一致 |
| 03　可站立表面 | [Walker L16](../core/src/main/java/dev/starship/core/interior/Walker.java#L16) 固定地板。[Interior L55](../core/src/main/java/dev/starship/core/interior/Interior.java#L55) 从甲板起检查整列，[ShipSimulation L133](../core/src/main/java/dev/starship/core/simulation/ShipSimulation.java#L133) 的占位判断也向下延伸 | 旧 Walker 继续服务旧舰。建议在 moving-space 新增 DeckCollision，区分脚下支撑、身体阻挡与头顶净空。试验舱只处理整块及固定下半砖，不向旧装修格式写入新状态 | 走上半砖、跳上整块、拆脚下块、低顶跳跃均得到正确高度。原有中央通道和家具限制有效 |
| 04　点击与选格 | [ShipProtocol L43](../src/main/java/dev/starship/network/ShipProtocol.java#L43) 和 [ShipEntity L232](../src/main/java/dev/starship/ship/ShipEntity.java#L232) 要求有载具，[ShipSpace L136](../src/main/java/dev/starship/platform/ShipSpace.java#L136) 按整格求交。[PlacementGuide L27](https://github.com/november521/Starship/blob/712419fc588234afd0d9c7582e61774aaad44b15/src/client/java/dev/starship/client/PlacementGuide.java#L27) 排除单层舰，[ShipRenderer L88](../src/client/java/dev/starship/client/ShipRenderer.java#L88) 只在大舰分支绘制预览 | [ClientEvents L47](../src/client/java/dev/starship/client/ClientEvents.java#L47) 将掌舵、移动与方块操作分开。服务端按成员身份查舰并验证距离、朝向、遮挡和占位。选取与碰撞使用同一形状。单层试验舱补上预览入口 | 隔墙无效。负坐标和转弯中选格与实际一致。普通物品不被错误拦截，两艘相邻舰不能串操作 |
| 05　同步与保护 | [ShipTracker L35](../src/main/java/dev/starship/ship/ShipTracker.java#L35) 发布局部座位，[ShipTracker L54](../src/main/java/dev/starship/ship/ShipTracker.java#L54) 从材料名恢复默认状态。[ShipEntity L192](../src/main/java/dev/starship/ship/ShipEntity.java#L192) 是旧版远航发起入口 | 试验状态与旧座位快照分开，按需同步接触对象与方块形状。自由乘员的位置避免同时受骑乘定位和玩家移动控制。G0-A 期间服务端禁止试验舱发起整舰转移 | 单人、双人及中途加入均能看见同一落点。旧舰可照常驾驶和远航，试验舱不能误启动转移 |
### 最先验证的技术风险

现有 [ShipSpace](../src/main/java/dev/starship/platform/ShipSpace.java) 可以判断整艘船会不会撞山。自由玩家的脚能否被移动甲板托住，需要接入玩家自身的移动和碰撞处理。第一步先证明未骑乘玩家能由静止甲板托住、跳起并正常落地。再测直航、转向与客户端预测。具体 NeoForge 接入点要在开发构建中验证，不能假设只改 Walker 即可生效。

基础几何类型保留在 core。移动空间内的支撑与碰撞规则放在 moving-space，玩家移动接入放在根项目，镜头与本地预测放在 src/client。G0-0.3 通过[几何依赖检查](../gradle/core-only.gradle)限制两个独立模块的生产类路径。后续 G0-0.4 记录性能基线，G0-0.5 核对单 JAR 打包。

## 4　后续会碰到的代码

| 时点 | 预计位置 | 做到哪里 |
| --- | --- | --- |
| G0-B 真实方块 | [ShipSave](../src/main/java/dev/starship/storage/ShipSave.java)、[DecorCodec](../src/main/java/dev/starship/storage/DecorCodec.java)、[ShipTracker](../src/main/java/dev/starship/ship/ShipTracker.java)、[ShipProtocol](../src/main/java/dev/starship/network/ShipProtocol.java) 和新增的房间存储与容器接入 | 在独立测试世界验证单一库存、方块运行和菜单距离。旧版装修存档只读保护保持有效，迁移另行测试 |
| G0-C 整舰转移 | [CruiseCommands L32](../src/main/java/dev/starship/command/CruiseCommands.java#L32)、[CruiseController L97](../src/main/java/dev/starship/navigation/CruiseController.java#L97)、[CruiseProtocol L25](../src/main/java/dev/starship/network/CruiseProtocol.java#L25)、[CruiseClient L38](../src/client/java/dev/starship/client/CruiseClient.java#L38)、[CruiseSky L33](../src/client/java/dev/starship/client/CruiseSky.java#L33) | 保留驾驶员发起检查。用同一份随舰名单做转移前校验、转移、到站回执与画面同步。用站立、跳起和断线场景核对同一次转移 |
| G1 生存交互 | [ShipAccess](../src/main/java/dev/starship/platform/ShipAccess.java)、[ShipCommands](../src/main/java/dev/starship/command/ShipCommands.java)、[ShipEntity L183](../src/main/java/dev/starship/ship/ShipEntity.java#L183)、[ShipSpace](../src/main/java/dev/starship/platform/ShipSpace.java) | 分离管理员与普通玩家资格，加入舱门、驾驶台、接驳和安全离舰 |

**G0 暂时保留**　推进参数、飞行公式、旧版远航计时与区块预算、两舰美术模型及旧存档格式。[地表巡航与亚空间跃迁](cruise-and-jump.md)列入 G5，G0 无需新增高速模式或更改协议名称。测试室可用简化几何，不要求重烘焙全舰。

## 5　第一包的验证顺序

1. 给 [GeometryTest](../core/src/test/java/dev/starship/core/GeometryTest.java)、[InteriorTest](../core/src/test/java/dev/starship/core/InteriorTest.java)、[SimulationTest](../core/src/test/java/dev/starship/core/SimulationTest.java) 和 [CellPickTest](../src/test/java/dev/starship/platform/CellPickTest.java) 补边界用例。新增非骑乘状态下的占员、禁删和禁止整舰转移测试。
2. 以 `.\gradlew.bat build` 检查所有模块、依赖方向与打包内容。以 `.\gradlew.bat -Psmoke runClient` 复跑旧舰试飞。专服双客户端测试与真实键鼠操作单独记录。
3. 实测直飞 256 格、升降、转向、急停。把同一间试验舱从转轴中心移到半径 60 格处，以每秒 12° 旋转一整圈。建议静止站立时相对甲板最大漂移 ≤ 0.05 格。
4. 连续走跳 10 次，放置、踩上、拆除整块和下半砖。保持舱内成员身份，观察者看到相同结果。全程不得依靠逐刻传送掩盖位置偏差。

这些是待执行的验证步骤。按 [G0.1～G0.3](g0-moving-cabin.md) 记录实际结果，G0-B 的容器和 G0-C 的整舰转移分别验收。
