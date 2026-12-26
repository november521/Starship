# Starship · 星舰

在 Minecraft 里驾驶白昼号或冈格尼尔级星舰。舰船飞行时，乘员可以在舱内行走，布置书架和灯光。

A NeoForge mod for Minecraft Java Edition. Pilot Daylight or Gungnir, walk aboard and decorate the deck in flight.

Minecraft Java 1.21.1 · NeoForge 21.1.248 · JDK 21 · Alpha · [MIT](LICENSE)

[双舰驾驶](docs/g1-daylight.md) · [G1 高空巡航](docs/cruise-visuals.md) · [巡航操作](#高速巡航) · [构建与验证](#构建与验证) · [架构设计](docs/architecture.md) · [变更记录](CHANGELOG.md) · [参与开发](CONTRIBUTING.md)

![白昼号在超平坦测试世界中的实机画面](docs/flight/exterior.png)

## 试飞

从当前源码构建时，客户端与服务端应使用同一份 `0.1.0-alpha.34-cruise.dev` 开发包和移动空间协议 22。`/starship g1 gungnir` 与 `/starship g1 daylight` 用于真实甲板、舰内建造与舰桥驾驶。`/starship spawn` 保留旧舰玩法。参见[两条运行路径](docs/architecture.md)和[冈格尼尔 Flank 资源](docs/gungnir-flank.md)。

**巡航视野**　选择定程巡航，仪表下沿会显示已飞距离的比例。按 **F5** 可从舰外看转向、加速和进场，鼠标始终能自由观察。高空航段会铺开近处云层、海岸和远山，日落和夜间会跟随世界时间变化。详见[巡航画面与实测方法](docs/cruise-visuals.md)。

**驾驶与导航界面**　按 **V** 查看本舰投影、所在甲板、舱内位置和操作提示。驾驶时按 **G** 规划航线，或从舰船页切换到航向、坐标和航点页。方位盘上的白箭头是舰首，琥珀色光点指示目标方位。可选巡航速度为 32、64、256 m/s。详见[按键、布局与界面扩展](docs/flight-interface.md)。

**工作区开发版 · 白昼号 G1 与远航**　在开阔平地站稳，关闭飞行，使用有 2 级命令权限的创造角色执行 `/starship g1 daylight`。从前方三阶踏板走进侧门，沿过道走到舰首，携带星舰驾驶钥匙右键任一驾驶椅。钥匙在背包或副手里就能用，普通生存玩家也能驾驶。B 原地急停，Shift 离座。离座时默认停船，主动开启自动巡航后可继续航行。高处走出侧门会坠落。详见[白昼号和通用驾驶钥匙](docs/g1-daylight.md)。两舰均可用 **R** 持续巡航，按 **G** 选择航点并确认跃迁。选择 [G5.1 高空巡航](docs/g51-high-cruise.md) 可自动爬升到 256 m/s 航段。开发版使用移动空间协议 22，客户端和服务端应一起更新。

**随时离舰**　两舰均可按 **V → 离舰**。冈格尼尔级也可以在 D4 玻璃井按 Shift，白昼号可直接走出侧门。飞行中也能下船，生存模式高处落地会摔伤。详见[自由落体与高空舰影](docs/g51b-freefall.md)。


**舱内人物光照**　冈格尼尔级和白昼号的乘员、装备和第一人称双手随舱灯照明。夜间、飞行和多人登舰时，每名玩家按自己的位置取光。详见[舱内人物光照和实机验收](docs/g1-crew-lighting.md)。

[从试验舱到第一次生存远航](docs/g0-to-first-voyage.md)列出了当前能完成的操作、两套舰船系统的区别和后续验收点。

在当前工作区运行 `.\gradlew.bat '-Pmod_version=0.1.0-alpha.34-cruise.dev' build`，将 `build/libs/starship-0.1.0-alpha.34-cruise.dev.jar` 放进对应 NeoForge 实例的 `mods` 文件夹。项目默认版本号仍保留 Alpha.26，旧发布包不含 G5.1。如果已有旧版，请先将旧 JAR 移出该文件夹，只保留一个版本。客户端与服务端应使用同一版本。无需 Project MACH、Sable、VS、机械动力或单独的资源包。

**冈格尼尔级 G1**　在开阔平地执行 `/starship g1 gungnir`。走入舰腹蓝色光束，减速落在 D4 玻璃上。沿座椅之间的通道找到 LIFT 圆台，跳跃上楼、Shift 下楼，每按一次直接换一层，保持相对站位和视角。上到 D1 后转向前窗，携带驾驶钥匙右键左舷 HELM 或右舷 NAV 的椅背即可驾驶。W/S 前后，A/D 转向，空格/X 升降，B 急停，F5 切换视角，Shift 停船离座，V 查看操作。四层均可挖建。舰壳随船遮挡雨雪，窗外保留降水，见[天气测试与光影兼容](docs/g1-weather.md)。另见[登舰、驾驶、建造和验收说明](docs/g1-gungnir.md)。`/starship spawn gungnir` 保留原有骑乘玩法。

### 历史版本与 G0 试验舱

**Alpha.21 舱内实体**　在允许命令的创造超平坦世界执行 `/starship g0 hangar`。用刷怪蛋放一只猪，在旁边放盔甲架。执行 `/starship g0 orbit` 后观察它们与甲板的相对位置，试着用胡萝卜引导猪绕墙。见[适用范围、原理与验收](docs/g0-15-4-acceptance.md)。本轮仅覆盖 G0 移动空间。

**Alpha.20 容器掉落和机械动力坐垫**　在允许命令的创造世界输入 `/starship g0 hangar` 和 `/starship g0 orbit`。把几组物品放进箱子再打破，观察物品从原位散开。安装机械动力后，可空手右键坐垫，在转弯时开箱，按 Shift 起身。坐着退出游戏，重新登录会站在原舰坐垫上方。见[手测步骤与 Sable 实现对照](docs/g0-15-3-acceptance.md)。

**Alpha.19 舱内交互和创造飞行**　在有 2 级命令权限的创造世界输入 `/starship g0 hangar`。双击空格起飞，按住空格上升，按住 Shift 下降。用 `/starship g0 orbit` 转弯时试一下举盾、副手放置、开箱和挖矿。已修复钠环境中破坏碎片不可见的问题。见[实机验收和清理报告](docs/g0-15-2-acceptance.md)。

**Alpha.18 舱内挖掘**　在 G0 机库放三块石头，按住左键连挖。敲击碎屑来自被敲的一面，挖碎时按方块形状散开，随船转弯并落到甲板上。手持方块时只框选准星命中的目标。见[手测和逐刻对照](docs/g0-15-1-acceptance.md)。

**Alpha.17 甲板行走**　在 G0 机库放一段蓝冰，跑几步松手，转弯时再试一次。也可以用 [2,307 格体验存档](docs/g0-15-acceptance.md)直接试梯子、黏液块、蜂蜜和灵魂沙。见[生成体验地图](verification/installed/README.md#甲板体验地图)、[六轮产线对照](docs/g0-benchmark-factory.md)和[工程复测](verification/README.md)。

**Alpha.16 机库改建**　在转弯时改造长墙和地板、装窗户、点海晶灯，检查漏斗输送时地板是否稳定。固定舰壳共用模型，简单材质替换只上传改动面。见[上舰步骤与局部更新验证](docs/g0-14-acceptance.md)。

**活塞、压力板和水流**　进入 G0 机库，踩压力板点灯，试着用黏性活塞和蜂蜜块运货。也可以在绕行时用水桶给水道注水，观察漂浮的物品，跳进水池上浮。见[验收步骤和 Sable 对照](docs/g0-13-acceptance.md)。

**乘员推挤与物品出舱**　用 Q 把物品扔到舱里的台阶上，拆掉台阶，观察物品落到甲板。再对准敞开的舱口向外扔，物品会离舰。两名船员在狭窄空间里会相互推开。见[手测步骤和实测边界](docs/g0-12-acceptance.md)。

**舱内挖掘**　在 G0 舱内放置矿石和木桶，持铁镐切换生存模式。可以中途松手，再挖掉矿石获得经验和掉落物。见[方块破坏验收与 Sable 对照](docs/g0-11-1-acceptance.md)。

**步行登舰**　在开启命令的超平坦创造世界站稳，朝向空地输入 `/starship g0 dock` 或 `/starship g0 dock_hangar`。走过青色门框，到另一端右键墙上的青色箭头接管驾驶。沿原路可以走出或跳离。见[步行登舰验收](docs/g0-11-acceptance.md)。

**大机库**　在开阔的超平坦创造世界中开启命令，输入 `/starship g0 hangar`。机库内部为 31 × 64 × 8 格。用 `/starship g0 orbit` 让它转弯，走到另一头放置箱子、红石灯和机器。见[大机库验收](docs/g0-10-acceptance.md)和[独立性能对照](docs/g0-benchmark-hangar.md)。

**小型移动舱**　在超平坦创造测试世界里输入 `/starship g0 spawn`，再输入 `/starship g0 orbit`。用 WASD 走动，空格跳，按住 Shift 潜行，Ctrl + W 冲刺。按 V 打开舱内面板。试试橡木门、两段栅栏、床、发射器，或直接摆放其他模组的设备。输入 `/starship g0 help` 查看按键，`/starship g0 leave` 离舱。详见[自由建造试飞与已知边界](docs/g0-9-acceptance.md)和[通用移动空间引擎计划](docs/g0-engine.md)。

> 当前为实验版本。请使用开启命令的创造模式测试世界。命令需要权限等级 2。试验舱已在本机双客户端专服验证。公网、光影与大型整合包仍待验证。

### 旧版骑乘模式 · 白昼号与冈格尼尔级

本节适用于 `/starship spawn` 生成的舰船，Shift 用于离舰。使用 `/starship g1 gungnir` 生成的移动舰体请看 [G1 登舰与换层](docs/g1-gungnir.md)，其圆台使用跳跃和 Shift。

1. 在开阔高空用 `/starship spawn gungnir` 生成全长 120 格的冈格尼尔级，舰体中心在前方 38.5 格、上方 18 格处。建议视距至少 10 个区块。使用 `/starship spawn` 或 `/starship spawn daylight` 生成白昼号，中心在前方 26 格、上方 4 格处。
2. 输入 `/starship pilot` 进入 64 格内最近一艘星舰的驾驶席。W / S 前进和倒车，A / D 平转，空格上升，X 下降，B 紧急制动。松开后逐渐悬停。X 和 B 可以在按键设置的“星舰”分组修改。
3. 输入 `/starship cabin` 进入客舱。驾驶员切换到客舱会立即停车。其他乘员可在驾驶员操纵期间留在客舱。用 WASD 沿视线方向行走，空格跳跃。冈格尼尔级的登舰点就在升降台上，站在台上轻按一次 X 下行一层，按一次空格上行一层。
4. 在创造模式下手持书架，对准装修区的地板或已放好的方块。右键摆放，左键移除。中央通道和固定家具周围留空。物品不会消耗或掉落。
5. 按 Shift 离舰，留意高度。空舰可使用 `/starship remove` 移除。命令会检查 64 格内最近的一艘星舰。如果该舰可写且无人乘坐，就会删除它及其装饰，操作不可撤销。

支持石头、圆石、石砖、铁块、金块、钻石块、橡木木板、云杉木板、白桦木板、白色 / 黑色 / 灰色混凝土、平滑石英块、书架、海晶灯。它们使用原版模型，数据存放在舰体 NBT 中。暂不模拟光照更新、方块刻、红石或容器。

[驾驶席](docs/flight/helm.png) · [舱内摆放书架](docs/flight/shelf.png) · [试飞后回到客舱](docs/flight/interior.png) · [桌椅和窗户](docs/flight/booth.png)

## 高速巡航

### G1 白昼号与冈格尼尔级 · 工作区开发版

携带驾驶钥匙右键驾驶椅。详见[高空巡航和地表显示](docs/g51-high-cruise.md)及[常规巡航、航点和跃迁](docs/g5-navigation.md)。

- **G** 打开导航，选择前进距离、X/Z 坐标或私人航点。点 **256 m/s → 启动巡航**，舰船在主世界自动爬升至白昼号 Y326 或冈格尼尔级 Y328，已经更高则保持高度。32、64 m/s 常规巡航和跃迁仍保持出发高度。
- **R** 沿舰艏持续巡航。已达到高空条件时上限 256 m/s，其余情况为 64 m/s。再按一次停止。要边飞边走动，先在 G 面板开启自动巡航，启动后按 **Shift** 离座。
- **B** 舰内急停。高速航段的坐标立即冻结，等真实落点加载后恢复驾驶。跃迁转移前可取消。**V** 查看键位。
- **高空航段** 以舰上仪表的 X/Z 为准。舰内物理和原版 F3 坐标暂留在出发点，到站后整舰切换。地面优先使用已加载区块和可用的 DH 数据，未探索区域显示简化地形。

### 旧版骑乘舰 · `/starship spawn`

以下说明和配图仅适用于旧版骑乘模式，保留原有的巡航名称与计时。

驾驶星舰升到开阔处，在舰底下方留出至少 4 格空间。按 **G** 沿舰首方向巡航 4,096 格。按 **B** 在整舰转移前取消，键位可在“星舰”分组修改。巡航速度为每秒 1,024 格，按每秒 20 个游戏刻计算。巡航保持高度与舰体朝向，首次抵达未生成的地形时可能需要额外等待。

| 驾驶席指令 | 操作 |
| --- | --- |
| `/starship cruise` | 沿舰首方向航行 4,096 格 |
| `/starship cruise 16384` | 指定前进距离，支持 128 至 1,000,000 格 |
| `/starship cruise to 16384 -2048` | 飞往当前维度的绝对 X、Z 坐标，距离限制相同 |
| `/starship cruise cancel` | 整舰转移前取消本次航行 |

![白昼号驾驶席的巡航仪表](docs/flight/cruise.png)

沿途以航程模拟移动。船和乘员暂留起点，舱内可走动、装修，第一人称舷窗显示星流，外部观察者仍可看到起点的舰船。抵达前，服务端分批准备目标区块并复查整舰净空。若目标被挡、加载超时或转移前有人离舰，航行取消。转移完成后等待各客户端接收地形，随后恢复普通驾驶。重进世界不会续航。详见[高速航行设计与限制](docs/high-speed-flight.md)。

## 冈格尼尔级

![冈格尼尔级游戏内实测](docs/flight/gungnir.png)

全长 120 格。G1 的四层甲板用 LIFT 圆台换层，共有 [895 个可建造格](docs/g1-gungnir.md)。旧版骑乘舰保留 410 个可装修格。D1 舰桥显示实时航向和航速。D2 有星图室、全景餐厅、八个铺位和工坊。D3 配有穿梭艇机库、货舱和反应堆。到 D4 可以透过玻璃地板俯瞰飞过的地形。穿梭艇、炮座和雷达为固定装饰。

[舰桥](docs/flight/gungnir-bridge.png) · [仪表](docs/flight/gungnir-helm.png) · [星图室](docs/flight/gungnir-chart.png) · [餐厅](docs/flight/gungnir-lounge.png) · [机库](docs/flight/gungnir-hangar.png) · [反应堆](docs/flight/gungnir-reactor.png) · [观景舱](docs/flight/gungnir-glass.png)

造型参考超新星团 SuperNova 的[《星海巨舰冈格尼尔级》](https://www.bilibili.com/video/BV1Gs4y1B7ZS/)，视频署名模型作者为霍伯。详见[本地重建说明、试飞方法与方块版导出](Gungnir/README.md)。

## 白昼号主舱布置

主舱长 24 格、宽 7 格、净高 3 格。每把客椅、每张桌子各占一个完整地板格，窗台与一格高的方块平齐。两侧一共 8 把客椅和 4 张桌子，中央通道保留一格净宽。家具是固定模型，当前不支持单独坐下或移动。

![主舱布置](docs/daylight-grid.svg)

![白昼号从登舰区朝舰首看的实机画面](docs/flight/aisle.png)

新版舰体更宽。升级已有测试世界时，请先备份并把旧舰停在开阔位置，客户端和服务端使用同一版模组。

## 项目架构

每艘星舰采用单个刚性实体。服务端计算位姿、乘员和舱内交互，客户端提交输入并绘制。外壳使用烘焙好的网格。G1 按局部格维护方块，机器、居民与掉落物随舰存档。飞行性能由舰型的推进参数决定，不随乘员和装饰数量变化。

| 目录 | 职责 |
| --- | --- |
| [core](core/src/main/java/dev/starship/core) | 独立 Java 21 核心，定义舰型、飞行、舱内空间、乘员和固定步长模拟 |
| [cruise](cruise/src/main/java/dev/starship/cruise) | 独立 Java 21 巡航模块，定义推进参数、航程阶段和区块范围，仅引用核心几何类型 |
| [moving-space](moving-space/README.md) | 独立 Java 21 移动空间模块。G0 与 G1 使用它计算脚底位置、支撑、碰撞、视线、按键预测和航线 |
| [src/main](src/main/java/dev/starship) | NeoForge 注册、实体、世界查询、指令、网络、权限和存档 |
| [src/client](src/client/java/dev/starship/client) | 按键、模型解析和绘制，独立编译 |
| [core/src/test](core/src/test/java/dev/starship/core) 与 [src/test](src/test/java/dev/starship) | 规则、存档、网络、架构和交付包检查 |
| [src/smoke](src/smoke/java/dev/starship/smoke) | 独立测试世界的自动试飞，仅在显式启用时运行 |

扩展舰型、推进器、装修和网络前，请看[架构与开发约定](docs/architecture.md)。玩家只安装根项目生成的模组 JAR，不需要单独安装核心模块。

## 已知边界

- 常规飞行用整舰扫过的轴对齐包围盒检查地形。障碍物或区块未加载时可能提前制动。生成和巡航到站时检查附近舰船，常规飞行没有舰船间精确碰撞。暂不支持跨维度航行或高速时与沿途方块交互。
- `/starship spawn` 生成的旧舰仍使用乘客机制，需通过命令登舰。`/starship g1` 生成的移动舰可从舰腹引力井或白昼号侧门登舰，支持走跳、舱内建造与设备操作。
- 保留两艘旧舰的实体 ID、指令和版本 1 装修存档。当前移动空间使用协议 22，客户端与服务端需要一起升级。遇到暂时无法完整读取的数据，会保留舰船的相关原始字段并停用装修和模组移除命令。升级前仍应备份测试世界。
- 网格在资源加载时解析，冈格尼尔级按机位筛选可见部分，每帧仍会提交顶点。旧舰装修同步整张小表，G1 舱室使用初始快照和增量更新。G1 已在 Iris 和 BSL 组合中测试舰体投影。其他光影组合和多人长期负载仍待验证。

## 构建与验证

安装 JDK 21，将 `JAVA_HOME` 指向 JDK 目录，在项目根目录运行自带的 Gradle Wrapper。首次构建需要联网获取依赖。

```powershell
# Windows PowerShell
.\gradlew.bat build
```

```sh
# Linux / macOS
./gradlew build
```

| 任务 | 用途 |
| --- | --- |
| `.\gradlew.bat -Psmoke -Pg0=g5 runClient` | 试飞白昼号 G1 的巡航、航点和两段跃迁，冈格尼尔级改用 `-Pg0=g5-gungnir` |
| `.\gradlew.bat -Psmoke -Pg0=motion runClient` | 在新测试世界验证转弯、走跳、镜头、F5 和按键预测 |
| `.\gradlew.bat -Psmoke -Pg0=course runClient` | 在飞行中放置上半砖、合并台阶、走低通道、上下楼梯 |
| `.\gradlew.bat -Psmoke -Pg0=workshop runClient` | 从空舱搭建箱子、漏斗和熔炉，检查菜单、加工与休眠恢复 |
| `.\gradlew.bat checkFlight` | 检查核心、巡航与移动空间三个 Java 模块的测试和依赖边界，无需启动游戏 |
| `.\gradlew.bat :moving-space:check` | 单独运行移动空间的随动测试、编译与运行时依赖检查、独立 JAR 架构测试 |
| `.\gradlew.bat build` | 编译全部源集，运行核心与平台测试，检查实际 JAR。模组产物位于 `build/libs` |
| `.\gradlew.bat runClient` | 启动普通开发客户端 |
| `.\gradlew.bat -Psmoke runClient` | 在 `build/smoke` 创建独立客户端和新的超平坦世界，发包模拟驾驶及装修，截图并退出。通过时 `result.txt` 以 `PASS` 开头 |

要验证实际安装文件，可按[独立成品验收工程](verification/installed/README.md)运行。它会从隔离的 `mods` 目录加载指定文件，核对路径、摘要、命令和实体，并分别在客户端与专用服务器中检查启动。巨构对照的装载与复核方法见[基准测试工程](benchmarks/README.md)。

Linux 使用 `bash ./gradlew` 替代 `.\gradlew.bat`。测试报告位于各项目的 `build/reports/tests/test/index.html`。自动试飞覆盖生成、登舰、装修、转向、爬升、步行、实体 NBT 保存和读取、巡航制动、受阻到站、长途转移、离舰与移除。仍需单独检查真实键鼠、重进世界和多人连接。

## 模型资源

白昼号提供[建模脚本和 GLB](Daylight/README.md)。[烘焙脚本](tools/bake_daylight.py) 使用 Python 3 标准库把 `Daylight/Daylight.glb` 转为模组内的压缩网格。正常构建直接使用已有资源。改模后从项目根目录执行 `python tools/bake_daylight.py`，再核对外壳、入口、座椅与碰撞尺寸，更新对应的资源测试并运行自动试飞。

冈格尼尔级使用 [Flank 网格、图集和外壳](docs/gungnir-flank.md)，修改前请核对配套资源与源工程版本。[旧版生成工程](Gungnir/README.md)保留供历史对照，直接运行旧脚本可能覆盖当前舰体。运行 `./gradlew -Psmoke -PmodelViews=review runClient` 可输出固定机位截图和绘制提交数据。详见[机位对照和测量方法](docs/gungnir-performance.md)。

## 开源许可

本项目的原创代码、文档与白昼号模型采用 [MIT 许可证](LICENSE)。随附的 Gradle Wrapper 保留原有的 Apache-2.0 许可。第三方依赖与游戏画面中的第三方素材仍归各自权利人所有。

Starship 是独立开发的非官方 Minecraft 模组，与 Mojang 或 Microsoft 没有关联，也未获得其背书。
