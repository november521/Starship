# 成品 JAR 安装检查

独立 NeoForge 验收工程。它只编译自己的探针，将指定星舰 JAR 放进全新的 `mods` 目录。启动时同时核对加载位置和 SHA-256，检查模组内容、实体和命令注册。开发环境保持 Java 21。图形测试需要本机图形环境。

从仓库根目录运行。以下 `subject` 路径相对 `verification/installed`。每次换一个新样本名。

```powershell
.\gradlew.bat build
$jar = '-Psubject=../../build/libs/starship-0.1.0-alpha.21.jar'
.\gradlew.bat -p verification/installed -Psample=trial1 $jar runServer runClient
```

- 服务端检查只在 `127.0.0.1` 请求临时端口，启用在线模式配置，禁用 RCON 和查询。Gradle 在启动前检查运行目录和配置，探针在加载时再次核对。服务端就绪后记录结果并自行停止。开发启动器可能有自己的认证行为，请勿将测试配置用作公开服务器。
- 客户端在单独目录创建超平坦新档，检查登舰、舱内设备、绕飞、第三人称冲刺跳、落地、潜行和离舰。窗口自动隐藏。每张截图至少 640 × 360 像素，并检查画面中有不同颜色。缺图或全色帧无法通过。两个进程的 `result.txt` 都须以 PASS 开头，并含与输入 JAR 相同的摘要。
- 输出在 `verification/installed/build/sample-trial1-server` 和 `sample-trial1-client`。测试目录不会作为后续样本复用。不要把本机游戏目录或玩家存档作为测试目录。
- 另有可选的旧存档检查。需要本地 G0.10 演示包 `releases/g0-10/Starship-Hangar.zip`，程序先检查原包摘要，再复制到新测试世界，检查 1,156 个方块及登舰关系。仓库不包含演示存档和第三方 JAR。

```powershell
.\gradlew.bat -p verification/installed -Psample=trial1demo -PdemoCheck $jar runClient
```

### 甲板体验地图

先在项目根目录生成独立体验存档。打包脚本只读取测试生成的超平坦世界。允许打包的文件包括地形、实体、全局数据和星舰房间数据。不会收集本机 Minecraft 目录、账号文件或其他世界。内置的单人测试角色随 `level.dat` 保留，以便从甲板开始。

```powershell
.\gradlew.bat -Psmoke -Pg0=decklab runClient
python verification/package_deck.py
$hash = (Get-FileHash -Algorithm SHA256 -LiteralPath build/smoke-decklab/Starship-Deck-Lab.zip).Hash.ToLowerInvariant()
.\gradlew.bat -p verification/installed -Psample=trial1deck -PdeckCheck -PdeckResidents -PdeckMining -PdeckFlight -PdeckCargo "-PdeckHash=$hash" $jar runClient
```

加入 `-PdeckResidents` 会在转弯时从甲板的方块地址生成一只绵羊，核验其真实世界位置、按局部范围查询、原版地面寻路和移除后清理。需要已经打包的 Alpha.21 或后续兼容版。检查旧版时可去掉该参数。

使用 `-PdeckMining` 会通过游戏按键放置和打碎石头。探针核对客户端与服务端的方块状态，统计 64 片新地形粒子，并对比 `installed-fragments.png` 与 `installed-clear.png` 的画面中心。石块碎片须实际遮住后方的浅色地板，中心区域绿色通道变暗超过 32 级的像素比例须大于 5%。加入 `-PdeckFlight` 还会双击空格，在船转弯时检查客户端和服务器都认可飞行、悬停和落地。加上 `-PdeckCargo` 会实测空箱放置、填满首尾两格、破坏和 128 颗钻石守恒，同时保存 `installed-spill.png`。当测试模组名包含 `create` 时，还会放置机械动力坐垫，检查真实右键、两端转弯时的边界、乘客距离、Shift 起身和 `installed-seat.png`。单测旧版地图时可去掉这三个参数。

指定 `-PprobeNeo=21.1.268` 可切换验收工程的 NeoForge 版本。用 `-PprobeMods=sodium,iris,sable,create,aero,sound` 可额外加载项目根目录 `build/compat` 下同名的六个 JAR。这里只接受本地文件名，每次检查都会创建新实例。探针不会到玩家目录查找模组。Iris 按默认配置启动，光影包需要单独验证。

体验地图检查使用另一个测试玩家 `DeckVisitor` 和全新实例。验证特殊地面、设备数量、站位和驾驶权，实际绕飞后再停车。在飞行和停车时各检查一次服务端物资箱及燃料，确认换角色加载还能拿到原来数量的粗铜、铁镐、石头、火把和煤。它与 `-PdemoCheck` 的 1,156 格旧存档检查相互独立。体验地图是封闭机库，步行登舰和青色箭头另用开放机库检查。
