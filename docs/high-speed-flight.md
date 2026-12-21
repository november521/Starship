# 星舰高速巡航

Starship 0.1.0-alpha.7 · Minecraft Java 1.21.1 · NeoForge 21.1.248 · JDK 21

白昼号的常规飞行保持每秒 14 格的前进上限。高速巡航按每秒 1,024 格计算航程，保持高度和舰体朝向。在 20 TPS 下，4,096 格需要 4 秒，16,384 格需要 16 秒。目标地形生成和乘员同步可能增加等待时间。操作方式见[试飞说明](../README.md#高速巡航)。

## 模块边界

| 位置 | 负责的工作 | 不应承担的工作 |
| --- | --- | --- |
| [核心模拟](../core/src/main/java/dev/starship/core/simulation/ShipSimulation.java) | 停止推进、独立推进舱内移动和装修 | 区块、航线和传送 |
| [巡航子项目](../cruise/src/main/java/dev/starship/cruise) | 航程、速度、等待上限、到站条件、区块列索引 | Minecraft、网络与绘制 |
| [服务端控制器](../src/main/java/dev/starship/navigation/CruiseController.java) | 协调一艘船的航行、复查与同维度转移 | 客户端镜头、玩家移动拦截 |
| [区块申请](../src/main/java/dev/starship/platform/ArrivalTickets.java) | 分批申请、续期、确认就绪、释放与限额 | 修改全服视距、永久强载 |
| [客户端](../src/client/java/dev/starship/client/CruiseClient.java) | 采集快捷键、绘制仪表、核对本地地形、发送到站回执 | 决定到站位置或越过服务端碰撞检查 |

巡航规则仅引用 JDK 和核心几何类型。常规飞行和舱内系统均可独立运行。[架构测试](../src/test/java/dev/starship/ArchitectureTest.java)在实际 JAR 上检查依赖方向。注册新舰型时可以省略巡航推进器，或者传入独立的 [CruiseDrive](../cruise/src/main/java/dev/starship/cruise/CruiseDrive.java)。所有船只仍由一个模组 JAR 提供。

## 一次航行

1. **出发。** 驾驶员按 G 或输入指令。服务端核对驾驶权、存档可写状态、距离、边界和起点净空，按最终朝向计算包含出口和舰底下方 4 格的检查范围。清空推进惯性，保留甲板、乘员和装修。
2. **巡航。** 服务器推进 [Voyage](../cruise/src/main/java/dev/starship/cruise/Voyage.java) 的航程，实体留在起点。乘客仍可走动、装修。驾驶员无法中途换席。舷窗星流只对第一人称乘员绘制，外部玩家仍能看到实体。此阶段没有沿途地形交互或真实的航线地图。
3. **接近。** 剩余时间进入 100 刻后，按航次 UUID 申请目标区块票。单航次每刻最多新增 2 张，全服每刻最多新增 8 张。最多预留 128 个着陆范围内的区块列。票据中心间距最多 5 列，包含范围两端。每个中心半径 2 列内可以更新实体，半径 4 列内加载完整地形，以覆盖相邻大型舰船的锚点。实际加载范围大于预留列数。主动票每 40 刻续期，100 刻无续期后自动过期。
4. **等待。** 航程结束后，确认整舰覆盖区块可读、实体可更新、邻舰搜索范围的实体已加载。对目标地形、边界、出口和其他舰船复查。阻塞或等待超过 600 刻则中止。驾驶员按 B、失去权限，或转移前成员发生变化，也会取消。无人从客户端指定待加载的区块列表。
5. **整舰转移。** 只有一次成功复查会触发转移。保留原舰 UUID，使用原版同维度实体转移让已有乘员按舱内坐标重新定位。客户端长距离跳过常规插值。各乘员收到目的地区块后通过[独立回执](../src/main/java/dev/starship/network/CruiseProtocol.java)确认航次。客户端使用服务端计算的区块范围，避免航向量化引起误差。
6. **恢复。** 转移后不再回退。等待最多 600 刻，确认完成或到时释放临时票并恢复驾驶。个别乘员离线后，其余乘员继续同步。主动取消、实体移除、读档和异常结束也会释放对应预留。航次本身不写入存档，按最后保存的实际舰位重新停泊。

## 验证范围

- [巡航单元测试](../cruise/src/test/java/dev/starship/cruise/VoyageTest.java)覆盖到站前不查询沿途世界、转移仅触发一次、边界距离、负坐标、45° 停靠、取消和两种超时。核心测试另行检查暂停推进后乘员仍能走动。
- [实机脚本](../src/smoke/java/dev/starship/smoke/ClientSmoke.java)在独立超平坦世界中驾驶、摆放、行走和读写 NBT，测试向前巡航制动、被障碍物挡住的目的地、约 1.65 万格的长途转移，以及再次起航后驾驶员离舰。检查目标坐标、驾驶权、舰船 UUID、书架和预留额度回收。
- 尚未验证专服多客户端、跨文件崩溃恢复、真实键鼠与光影。未接入 Distant Horizons、Xaero 或真实沿途地图。巡航无独立的持久化航次日志，重启后不自动恢复驾驶权。异步区块申请不能保证任何地形生成器的耗时。
- 本版依据调研独立实现，没有复制 Project MACH 的程序代码或美术资源，也没有添加运行时依赖。

## Project MACH 能提供什么

原作者 YppahnU982 公开的是 [1.1.11 的 Forge 1.20.1 源码快照](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/README.md)，本次核对的提交为 `11a2c1b`。允许按 [MIT](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/LICENSE) 复用代码，分发副本或实质性代码时应保留原版权和许可声明。贴图、声音、模型和界面美术另有[素材许可](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/LICENSE-ASSETS)。[CurseForge 发布页](https://www.curseforge.com/minecraft/mc-mods/project-mach) 的整包标注与仓库的分项许可不同。选取代码时应固定来源和版本。另一个 [NeoForge 社区移植版](https://github.com/mcdia1/ProjectMach-1.21.1-NeoForge#readme) 将移植者新增和修改的代码标作 GPL-3.0-only，本方案不引入它的代码。

| 核对的实现 | 给白昼号的设计启发 |
| --- | --- |
| [ChunkSkip.evaluate](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/client/ChunkSkip.java#L503-L609) 结合速度、地形缺失和延迟，进出条件不同 | 让驾驶员主动进入巡航。连续多刻满足条件再切换，区块跟不上时先限速或刹停，避免卡顿触发穿障。 |
| [定点预加载](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/client/ChunkSkip.java#L2042-L2116) 与[服务端区块队列](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/network/PeerBridgeServer.java#L449-L515) 分批请求、重试、释放 | 最值得移植的是限额队列和完成后的清理逻辑。队列按航次管理，同时限制全服在途量。一个乘员无需另开一队。 |
| [路径高度采样](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/survival/PathSurfaceProbe.java#L89-L134) 与[地形预测](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/client/ChunkSkip.java#L1121-L1154) | 高度图、生成器估算和远景数据可辅助导航。估算可能漏掉玩家建筑，不能据此签发到站许可。 |
| [玩家位置同步](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/mixin/LocalPlayerSendPositionMixin.java#L23-L31)、[重定位](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/network/PeerBridgeServer.java#L359-L408) 和[公开 API](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/api/ProjectMachApi.java#L45-L192) | 公开接口主要围绕玩家飞行条件、等级和事件。保留星舰自己的服务端控制权，避免接管原版玩家移动包或把单个玩家的落点套给整舰。 |
| [XaeroTrackedFeed](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/client/XaeroTrackedFeed.java#L35-L96) 把远端飞行者的平滑位置提供给地图 | 只借鉴位置同步。白昼号需要自己的航线、已知区域和到站状态。 |

原作者还发布了 NeoForge 1.21.1 的 JAR。[1.1.12 的更新说明](https://www.curseforge.com/minecraft/mc-mods/project-mach/files/10369003) 记录了等待服务端明确回复的改动，[1.1.13](https://www.curseforge.com/minecraft/mc-mods/project-mach/files/10388036) 记录了乘员跟随和客户端区块缺失的修复。这两项作为联机测试依据，具体实现不能从旧快照推断。

## 离线实验与常规飞行的变化

[白昼号参数](../core/src/main/java/dev/starship/core/design/DaylightSpec.java) 定义船长 38 格，前进上限 14 格/秒。[ShipSimulation.tick](../core/src/main/java/dev/starship/core/simulation/ShipSimulation.java) 原先只检查每刻的候选位姿，[ShipSpace.clear](../src/main/java/dev/starship/platform/ShipSpace.java) 检查该位姿对应的边界、区块与方块碰撞。自 alpha.5 起，常规驾驶通过 ShipSpace.clearMotion 查询起止包围盒的并集，并考虑舰体转动的圆弧余量。下列实验保留旧的终点检查作为对照。

[离线实验](../tools/HighSpeedProbe.java) 用同一套核心和包围盒，在 Z 从 25 到 26 的位置设置一格厚的墙。船从 (0, 100, 0) 朝 +Z 出发。为单独测试满速的一刻，实验舰临时提高了速度和加速度。

| 条件 | 观察结果 |
| --- | --- |
| 默认参数 | 第 25 刻制动，舰体中心停在 Z = 5.700。 |
| 满速 1,024 格/秒，只检查终点 | 一刻移动 51.2 格。舰体从 Z ∈ [−19, 19] 到 [32.2, 70.2]，漏掉整面墙。 |
| 相同速度，检查直线扫过的范围 | 碰撞被拦下。这一实验只覆盖定高、固定航向、沿 +Z 直飞。 |

另取同一起点到 (0, 100, 16,384) 的直线，按现有碰撞查询的一格余量计算。沿全程扫过 **2,056 个不同区块列**，只查起终点共 **16 列**。单独看终点，航向 0° 时为 8 列，45° 时为 16 列。数量随位置和方向改变。这些是几何覆盖数，未计入玩家视距、生成依赖和区块票扩散，不能换算成提速倍数。

在项目根目录用 JDK 21 复跑，无需启动游戏。Linux 和 macOS 将类路径分隔符改为 `:`。

```powershell
javac --release 21 -encoding UTF-8 -sourcepath core/src/main/java -d build/high-speed-probe tools/HighSpeedProbe.java
java -cp "build/high-speed-probe;core/src/main/resources" HighSpeedProbe
```
