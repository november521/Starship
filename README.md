# Starship · 星舰

在 Minecraft 里驾驶一艘能住进去的星舰。登上白昼号，从驾驶席起飞，或在飞行途中让同伴走进客舱、布置书架和灯光。

A NeoForge mod for Minecraft Java Edition. Pilot the Daylight, walk inside its cabin and decorate the deck while the ship is moving.

Minecraft Java 1.21.1 · NeoForge 21.1.248 · JDK 21 · Alpha · [MIT](LICENSE)

[高速巡航](#高速巡航) · [构建与验证](#构建与验证) · [架构设计](docs/architecture.md) · [变更记录](CHANGELOG.md) · [参与开发](CONTRIBUTING.md)

![白昼号在超平坦测试世界中的实机画面](docs/flight/exterior.png)

## 试飞

按照下方步骤构建，把 `build/libs/starship-0.1.0-alpha.5.jar` 放进对应 NeoForge 实例的 `mods` 文件夹。如果已有旧版，请先将旧 JAR 移出该文件夹，只保留一个版本。客户端与服务端应使用同一版本。无需 Project MACH、Sable、VS、机械动力或单独的资源包。

> 当前为实验版本。请使用开启命令的创造模式测试世界。命令需要权限等级 2。多人专服与光影兼容性仍待验证。

1. 在开阔处飞到离地约 10 格，面朝水平方向。输入 `/starship spawn`，白昼号会出现在前方 26 格、上方 4 格处。舰体会侧对玩家。
2. 输入 `/starship pilot` 进入 64 格内最近一艘白昼号的驾驶席。W / S 前进和倒车，A / D 平转，空格上升，X 下降，B 紧急制动。松开后逐渐悬停。X 和 B 可以在按键设置的“星舰”分组修改。
3. 输入 `/starship cabin` 进入舱门附近。驾驶员切换到客舱会立即停车。其他乘员可在驾驶员操纵期间留在客舱。用 WASD 沿视线方向行走，空格跳跃。
4. 手持书架，面朝舰首，向左偏约 30°，低头看入口前方两三格处的地板。右键摆放，左键移除。中央一格、驾驶台、入口和桌椅周围留空。可沿两侧摆放或叠高至三格。物品不会消耗或掉落。
5. 按 Shift 离舰，留意高度。空舰可使用 `/starship remove` 移除。命令会检查 64 格内最近的一艘白昼号。如果该舰可写且无人乘坐，就会删除它及其装饰，操作不可撤销。

支持石头、圆石、石砖、铁块、金块、钻石块、橡木木板、云杉木板、白桦木板、白色 / 黑色 / 灰色混凝土、平滑石英块、书架、海晶灯。它们使用原版模型，数据存放在舰体 NBT 中。暂不模拟光照更新、方块刻、红石或容器。

[驾驶席](docs/flight/helm.png) · [舱内摆放书架](docs/flight/shelf.png) · [试飞后回到客舱](docs/flight/interior.png) · [桌椅和窗户](docs/flight/booth.png)

## 高速巡航

驾驶白昼号升到开阔处，在舰底下方留出至少 4 格空间。按 **G** 沿舰首方向巡航 4,096 格。按 **B** 在整舰转移前取消，键位可在“星舰”分组修改。巡航速度为每秒 1,024 格，按每秒 20 个游戏刻计算。巡航保持高度与舰体朝向，首次抵达未生成的地形时可能需要额外等待。

| 驾驶席指令 | 操作 |
| --- | --- |
| `/starship cruise` | 沿舰首方向航行 4,096 格 |
| `/starship cruise 16384` | 指定前进距离，支持 128 至 1,000,000 格 |
| `/starship cruise to 16384 -2048` | 飞往当前维度的绝对 X、Z 坐标，距离限制相同 |
| `/starship cruise cancel` | 整舰转移前取消本次航行 |

![白昼号驾驶席的巡航仪表](docs/flight/cruise.png)

沿途以航程模拟移动。船和乘员暂留起点，舱内可走动、装修，第一人称舷窗显示星流，外部观察者仍可看到起点的舰船。抵达前，服务端分批准备目标区块并复查整舰净空。若目标被挡、加载超时或转移前有人离舰，航行取消。转移完成后等待各客户端接收地形，随后恢复普通驾驶。重进世界不会续航。详见[高速航行设计与限制](docs/high-speed-flight.md)。

## 主舱布置

主舱长 24 格、宽 7 格、净高 3 格。每把客椅、每张桌子各占一个完整地板格，窗台与一格高的方块平齐。两侧一共 8 把客椅和 4 张桌子，中央通道保留一格净宽。家具是固定模型，当前不支持单独坐下或移动。

![主舱布置](docs/daylight-grid.svg)

![白昼号从登舰区朝舰首看的实机画面](docs/flight/aisle.png)

新版舰体更宽。升级已有测试世界时，请先备份并把旧舰停在开阔位置，客户端和服务端使用同一版模组。

## 项目架构

白昼号采用单个刚性实体。服务端计算位姿、乘员和舱内交互，客户端提交输入并绘制。外壳使用烘焙好的网格，只有玩家摆放的装饰按格保存。飞行性能由舰型的推进参数决定，不随乘员和装饰数量变化。

| 目录 | 职责 |
| --- | --- |
| [core](core/src/main/java/dev/starship/core) | 独立 Java 21 核心，定义舰型、飞行、舱内空间、乘员和固定步长模拟 |
| [cruise](cruise/src/main/java/dev/starship/cruise) | 独立 Java 21 巡航模块，定义推进参数、航程阶段和区块范围，仅引用核心几何类型 |
| [src/main](src/main/java/dev/starship) | NeoForge 注册、实体、世界查询、指令、网络、权限和存档 |
| [src/client](src/client/java/dev/starship/client) | 按键、模型解析和绘制，独立编译 |
| [core/src/test](core/src/test/java/dev/starship/core) 与 [src/test](src/test/java/dev/starship) | 规则、存档、网络、架构和交付包检查 |
| [src/smoke](src/smoke/java/dev/starship/smoke) | 独立测试世界的自动试飞，仅在显式启用时运行 |

扩展舰型、推进器、装修和网络前，请看[架构与开发约定](docs/architecture.md)。玩家只安装根项目生成的模组 JAR，不需要单独安装核心模块。

## 已知边界

- 常规飞行用整舰扫过的轴对齐包围盒检查地形。障碍物或区块未加载时可能提前制动。生成和巡航到站时检查附近舰船，常规飞行没有舰船间精确碰撞。暂不支持跨维度航行或高速时与沿途方块交互。
- 舱内位移与跳跃基于乘客机制。需要命令登舰，不能从外部直接踩上模型，不能站在装饰顶面。当前只模拟单层甲板。
- 保留初版的实体 ID、指令、网络字段和版本 1 装修存档。遇到暂时无法完整读取的数据，会保留舰船的相关原始字段并停用装修和模组移除命令。升级前仍应备份测试世界。
- 网格在资源加载时解析，每帧仍会提交顶点。装修变更会同步整张小表。当前没有多人专服、跨版本完整世界迁移、光影兼容或长期性能实测结论。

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
| `.\gradlew.bat :core:check :cruise:check` | 测试核心、巡航模块和核心依赖约束，`checkFlight` 可运行两个模块的单元测试 |
| `.\gradlew.bat build` | 编译全部源集，运行核心与平台测试，检查实际 JAR。模组产物位于 `build/libs` |
| `.\gradlew.bat runClient` | 启动普通开发客户端 |
| `.\gradlew.bat -Psmoke runClient` | 在 `build/smoke` 创建独立客户端和新的超平坦世界，发包模拟驾驶及装修，截图并退出。通过时 `result.txt` 以 `PASS` 开头 |

Linux 使用 `bash ./gradlew` 替代 `.\gradlew.bat`。测试报告位于各项目的 `build/reports/tests/test/index.html`。自动试飞覆盖生成、登舰、装修、转向、爬升、步行、实体 NBT 保存和读取、巡航制动、受阻到站、长途转移、离舰与移除。仍需单独检查真实键鼠、重进世界和多人连接。

## 模型资源

仓库提供[建模脚本和 GLB](Daylight/README.md)。[烘焙脚本](tools/bake_daylight.py) 使用 Python 3 标准库把 `Daylight/Daylight.glb` 转为模组内的压缩网格。正常构建直接使用已有资源。改模后从项目根目录执行 `python tools/bake_daylight.py`，再核对外壳、入口、座椅与碰撞尺寸，更新对应的资源测试并运行自动试飞。

## 开源许可

本项目的原创代码、文档与白昼号模型采用 [MIT 许可证](LICENSE)。随附的 Gradle Wrapper 保留原有的 Apache-2.0 许可。第三方依赖与游戏画面中的第三方素材仍归各自权利人所有。

Starship 是独立开发的非官方 Minecraft 模组，与 Mojang 或 Microsoft 没有关联，也未获得其背书。
