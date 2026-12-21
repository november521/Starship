# 移动空间验收

每项默认在项目的 `build` 下创建测试实例。不要把个人存档或游戏目录放进去。需要 Java 21、NeoForge 开发依赖和 Python 3.10 以上。Python 只用标准库。

## 行走、重登和多舰

在项目根目录运行。重开场景使用同名测试上一次成功的存档。测试程序在结果文件中写入 `PASS` 才算成功。

```powershell
.\gradlew.bat build -Psmoke smokeClasses
.\gradlew.bat -Psmoke -Pg0=controls runClient
.\gradlew.bat -Psmoke -Pg0=edges runClient
.\gradlew.bat -Psmoke -Pg0=motion runClient
.\gradlew.bat -Psmoke -Pg0=pace runClient
.\gradlew.bat -Psmoke -Pg0=footing runClient
.\gradlew.bat -Psmoke -Pg0=catchup runClient
.\gradlew.bat -Psmoke -Pg0=return runClient
.\gradlew.bat -Psmoke -Pg0=formation runClient
.\gradlew.bat -Psmoke -Pg0=cargo runClient
.\gradlew.bat -Psmoke -Pg0=cargo-reload runClient
```

- `controls` 在墙的前后各放一个盔甲架，核对遮挡、戴头盔、左键攻击和举盾松盾。再在转弯的机库里双击空格，检查两端飞行权限、舱顶、悬停、横移、降落与生存模式。最后让服务端否决一次放置，复核两端方块和物品数量。轨迹写入 `build/smoke-controls/controls.csv`。
- `edges` 在静止和转弯的船里开箱，转身后箱子应保持打开，移除箱子后菜单应关闭。`motion` 记录第一人称和第三人称镜头、单键冲刺和双击前进。
- `pace` 和 `footing` 使用游戏里绑定的按键。分别对照平地和特殊表面的运动轨迹。每组从脚底起点计算位移，避免把整舰的转向与位移算成玩家的误差。
- `catchup` 暂停一份本机测试客户端，确认在服务器继续运行 68 刻后，乘员仍能走动并可用传送离舰。
- `return` 使用登录恢复的同一入口，先放入测试玩家记录，再等待 56 个服务器刻才生成对应舰船。还会模拟缺失、错误维度、无效位置和主动传送。实际重新启动另用 `cargo-reload` 测试。
- `formation` 在普通地形上观察四艘机库。记录真实绘制次数、活动列与设备产量。四名驾驶员是模拟玩家，一名观察员是游戏客户端。
- 检查旧版货运时，把对应版本运行 `cargo` 生成的 `cargo-save.txt` 和匹配的 `saves/FlightTest-…` 副本置于独立的 `build/smoke-cargo-replay`，执行 `.\gradlew.bat -Psmoke -Pg0=cargo-reload -Preplay runClient`。不要使用已经重进过并再次保存的世界替代出错前的备份。

可将输出整理到同一目录复核。下例适用于 Windows PowerShell。

```powershell
$dest = New-Item -ItemType Directory -Force -Path build/flight-evidence
foreach ($test in @('footing','formation','catchup')) {
    Copy-Item -LiteralPath "build/smoke-$test/result.txt" -Destination (Join-Path $dest.FullName "$test.txt")
    if ($test -ne 'catchup') {
        Copy-Item -LiteralPath "build/smoke-$test/$test.csv" -Destination $dest.FullName
    }
}
python verification/verify_motion.py build/flight-evidence
```

## 舱内挖掘

在根目录执行 `gradlew -Psmoke -Pg0=mining runClient`，检查 `build/smoke-mining/result.txt` 与同目录的 `mining-aim.png`、`mining-orbit.png`、`mining-burst.png`、`mining-scatter.png`。要核对碎片和声音出现的具体时刻，见[四组按键复测](../benchmarks/README.md#挖掘行为对照)。`verify_mining.py` 只用 Python 标准库。

## 舱内实体

```powershell
.\gradlew.bat -Psmoke -Pg0=residents runClient
.\gradlew.bat -Psmoke -Pg0=residents-reload runClient
.\gradlew.bat -Psmoke -Pg0=passage runClient
.\gradlew.bat -Psmoke -Pg0=crowd runClient
```

第一项核对生存扣数、原版寻路绕墙、雪球撞墙和 4,096 格移动。第二项重开第一项的原档，核对 UUID、落脚和命名。第三项检查倾斜舱口的归属切换、压力板与外部传送。第四项以 13,712 个方块、96 只动物和 32 个盔甲架测试纯随舰和开启 AI 后的行为。采样为集成服务器每刻 Pre 到 Post 的耗时，包含世界的其他工作，不能单凭这项结果推断相对其他引擎的快慢。

## 容器掉落与坐垫

`spill` 可以单独运行。测试读取原版生成物品实体时的位置、速度和物品组件，核对投影及第一步移动。分别检查移动中拆满箱、两次拒绝放置、双箱只拆一半、木桶和漏斗、潜影盒保留内容，以及踩下压力板触发的拆桶回调。输出里背包数量和甲板余量分开统计。原版随机拆分的堆数每次会变。

`seats` 和 `seats-reload` 依次运行，两次使用同一个测试目录。先在 `build/smoke-seats/mods` 放入与当前游戏版本匹配的机械动力及其所需依赖。本次使用 NeoForge 版机械动力 6.0.10。检查生成前后被拦截、占用查询、转弯、拆座、坐着放置和开箱、转移、重登，以及离舰后普通坐垫的存档。每次重跑重登测试前重新运行 `seats`，因为测试会在末尾离舰。

```powershell
.\gradlew.bat -Psmoke -Pg0=spill runClient
.\gradlew.bat -Psmoke -Pg0=seats runClient
.\gradlew.bat -Psmoke -Pg0=seats-reload runClient
```

## 专服和两名玩家

`tools/verify-crew.ps1` 启动仅本机可连的隔离测试服务器，输出目录为 `build/crew-check-日期-时间`。它使用两个白名单测试账号，本机离线登录，关闭游戏飞行许可，端口动态分配。脚本会依次启动两份游戏客户端。请勿对外开放这个测试实例。

```powershell
.\tools\verify-crew.ps1 -Offline
python verification/verify_link.py build/crew-check-日期-时间
```

若要加测双人坐垫，给 `build/server-crew/mods`、`build/smoke-pilot/mods` 和 `build/smoke-mate/mods` 放入相同版本的机械动力及依赖。额外阶段会让一人坐下，另一人也右键同一块坐垫，确认乘客仍是第一人，再拆掉坐垫并验证两端都能恢复站立。未加载机械动力时会跳过这个阶段。

先跑双人动作、破坏和推挤。两人同时挖黑曜石再依次松手，随后抢挖一块钻石矿，再让一人挖石头、另一人只旁观。检查每名玩家只有一轮 64 片的破碎效果和一次破坏声音请求。最后跑 13,712 个可编辑方块的机库。按服务端游戏刻区分初次填充、静止、绕飞、每 5 刻改一格、每 5 刻改 48 格、绕飞剩余段。更换材质的两个阶段分别执行 20 次。两个客户端都要看到单块修改、整片修改和全部 48 格最终材质。

`pilot-positions.csv` 和 `mate-positions.csv` 分别记录自己和对方的甲板坐标、步长、朝向误差及对方的腿部动作。测试输入有延时，因此只在停稳后交叉核对双方最后位置。运动阶段验证双方都有观察到跳跃和迈步动作，停下后行走动作会收住。

`link.csv` 在本机连接两端的 Netty 处理链上统计两类数据。套接字侧的字节数含协议帧、原版地形、其他实体和模组通信，受压缩、保活和线程调度影响，不含 TCP/IP 头。消息侧数的是房间数据包、方块记录、完整快照起点与船员数据包。测试只累计数字，不保存网络内容。两种统计不能互相替代。带宽比较时要同时注明视距、游戏刻数与线路延迟。

## 从空世界到整舰转移

```powershell
.\gradlew.bat -Psmoke -Pg0=lifecycle runClient
python verification/verify_lifecycle.py build/smoke-lifecycle
```

在同一份集成服务器中依次测量超平坦地面、没有内装的机库、厚墙机库加一个有货的箱子。每阶段预热 240 刻，记录 3 个 400 刻窗口。客户端只统计起止都处于同一窗口的连续帧间隔。帧率上限 45，因此应结合尾部耗时和服务器结果，不能用这些数据推算无限帧率。地面与机库的可见场景不同。试验按固定顺序进行，属于本项目的诊断，不能据此比较其他引擎。

`life.csv` 保留每个服务器刻的工作耗时、活动列、转移区块票计数以及单次调用耗时，`plateaus.csv` 分窗保留帧间隔和刻时间。服务器计时从 NeoForge 刻前事件到刻后事件，含测试在两个事件间执行的操作。同步、休眠与释放行标记观察到结果的那一刻，调用耗时列为零。同步等候时间另用刻数表示。检查脚本复核迁移距离对应的结果、物品和工具耐久记录、活动列的注销与恢复、原始窗口以及服务器和客户端状态变化顺序。游戏内断言负责验证飞行距离与库存，CSV 本身不包含物品明细。

## 实际安装与跨引擎对照

- [发布 JAR 的独立启动检查](installed/README.md)会核对已加载文件的 SHA-256，同时检查专服、客户端和旧演示世界。
- [独立对照工程](../benchmarks/README.md)提供地面、星舰与 Sable 的机器和渲染对照。第三方依赖不随仓库或验收输出分发。
