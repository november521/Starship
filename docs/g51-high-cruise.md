# G5.1 高空巡航

> 本页记录 G5.1 首版的实现和验收。Alpha.34 开发版沿用协议 22，详见[巡航画面与实测方法](cruise-visuals.md)。飞行中可按 **V → 离舰** 在航线当前位置自由下落，详见[离舰与舰影更新](g51b-freefall.md)。

适用于白昼号和冈格尼尔级 G1。开发包版本 `0.1.0-alpha.29-g51.dev`，Minecraft Java 1.21.1，Java 21，移动空间协议 **21**。服务端和客户端使用同一份 JAR。原版区块、Distant Horizons（DH）和光影的选择都保留给玩家。驾驶无需安装 MACH 或 DH。

## 第一次试飞

1. 带上星舰驾驶钥匙，右键驾驶椅。普通生存玩家也能驾驶。要在试验世界生成船，使用有权限的创造角色执行 `/starship g1 daylight` 或 `/starship g1 gungnir`。
2. 确认整艘船上方净空，按 **G**，输入前进距离、X/Z 或选择私人航点。试飞可用 **6144 格**。点 **256 m/s**，再点「启动巡航」。旁边的「确认跃迁」仍使用原有跃迁规则。
3. 舰船以每秒 16 格爬升，途中每刻检查整舰净空，受阻即停。普通主世界白昼号最低 Y326、冈格尼尔级最低 Y328，已经更高时保持高度。转向和地面准备完成后加速。用 **F5** 切到舰外向下看，或从舰桥侧窗观察。
4. 要在巡航期间走动，启动前开启「自动巡航」，随身保留钥匙，按 **Shift** 离座。能走动、上下甲板、放置方块、使用容器和熔炉。到站后可重新右键驾驶椅。关闭自动巡航时离座会停船。
5. **B** 可由舰内乘员触发。高空航段会马上冻结仪表上的航点，等真实区块就绪后恢复手动驾驶。未生成过的区域可能要等数秒或更久。定程巡航会提前准备落点，通常更快。到站后保持高度，用 **X** 手动下降。

| 操作 | 结果 |
| --- | --- |
| 低空按 R | 沿舰艏持续巡航，上限 64 m/s。需要自动爬升时用 G 选 256 m/s |
| 已达到高空条件按 R | 沿舰艏持续高空巡航，再按一次中止。驾驶席 R 与 Iris 重载同键时，优先执行驾驶操作 |
| 巡航中按 G | 先停下本航段，恢复手动后重新打开导航 |
| G 中选 32 或 64 m/s | 保持当前高度，按完整区块和碰撞检查飞行，详见 [G5](g5-navigation.md) |
| G 中选 256 m/s | 支持主世界的普通、大型生物群系、放大化和超平坦原版生成器。其他生成器由服务端拒绝高速请求 |

## 航行位置和地面

**看舰上仪表的 X/Z。** 服务端以每游戏刻最多 12.8 格推进航线，20 TPS 对应 256 m/s。游戏刻变慢时，现实时间内的速度也会下降。起飞、爬升、加速、制动和落点等待另计。有限航程的目标始终由服务端解析。B 使用收到按键时的服务端位置。

高空阶段，舰内物理、乘员和原版区块跟踪暂留在爬升结束的位置。F3、读取实体位置的地图以及出发地旁观者看到的仍是这个位置。沿途地面玩家看不到整舰逐格飞过，不能与沿途地面交互。到站会一次性迁移真实舰体和整组乘员。关服或无人留舰时，未提交的航段不会在读档时自行续飞。

**地面按可用数据细化。** 已加载区块提供当前地表，缺失时读取 DH 公共接口可用的缓存。两者均不可用时，用这张世界的生成器地形曲线、海平面和生物群系做近似。近网格间距 8 格，远网格间距 32 格。未探索区域的树木、建筑、悬崖和玩家改造可能缺失或与实地不同。高空地形只用于显示，不能用于降落判定。真实落点和之后的手动飞行仍检查完整区块。

## 实现和性能边界

- [HighFlight](../src/main/java/dev/starship/cabin/HighFlight.java) 保留完整舰体爬升和转向的碰撞检查。只有整舰在世界建造上限上方至少 4 格才进入跳过阶段。每步检查世界边界和可查询的邻舰、玩家。全程不为航道逐列申请常规区块票。距目的地 6144 格内开始分批申请落点。整舰落点检查失败或等待超过 600 刻时，保留原来的物理位置。提交以后最多等待 200 刻乘员回执，再释放临时票，不再回退。
- [FlightSurvey](../src/main/java/dev/starship/platform/FlightSurvey.java) 使用两个共享后台线程，每舰最多 10 个未交付任务，每刻最多交付 10 张图块。后台任务不访问世界区块，也不把世界种子发给客户端。每张图块有 256 个 32 位采样值，只发给本舰乘员。
- [DhSurface](../src/client/java/dev/starship/client/DhSurface.java) 在客户端后台线程只读 [DH 地形接口](https://distant-horizons-team.gitlab.io/distant-horizons/com/seibel/distanthorizons/api/interfaces/data/IDhApiTerrainDataRepo.html)，用当前客户端世界校验缓存归属。DH 缺失或接口不可用时保留服务端地形。不会改动 DH 设置、区块数据库、原版视距或光影配置。
- [FlightGround](../src/client/java/dev/starship/client/FlightGround.java) 依服务端坐标插值，按相机方向裁剪网格，跳过阴影绘制。客户端检查舰下和航向前方 1 秒、2 秒覆盖，服务端按全舰最慢的视野反馈限速。起点和落点的实际地形生成仍可能占用 CPU。
- [MACH 的 ChunkSkip](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/client/ChunkSkip.java#L503-L609) 和 [定点预载](https://github.com/YppahnU982desuwa/project-mach/blob/11a2c1b40d829b999d574386b254dbf13c29fe68/src/main/java/dev/local/elytraflightfx/client/ChunkSkip.java#L2042-L2116) 提供设计参考。星舰独立实现服务端航线、整舰移动空间和落点事务，没有引入对 MACH 的代码依赖。

## 实机验收

Minecraft Java 1.21.1，Java 21，Windows 11。普通客户端与本机专服使用 NeoForge 21.1.248。光影组使用 NeoForge 21.1.268、[DH 3.5.0](https://modrinth.com/mod/distanthorizons/version/tEprc6zx)、Iris 1.8.14-beta.1、Sodium 0.8.15、BSL v10.1.1 + Clrwl 1.0.5。硬件为 Core Ultra 7 155H 和 RTX 4060 Laptop GPU。客户端 1280 × 720，上限 60 FPS，视距 10 区块，模拟距离 5 区块。光影组 DH 渲染半径 128 区块，4 个工作线程。以上均为隔离实例设置。

| 试飞 | 首段距离 | 连续满速 | 按实时时钟折算 | 满速平均帧率 | 常规到站交接 | 第二段临时急停 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 冈格尼尔级，光影，无录屏 | 6,144 m | 426 刻 | 256.03 m/s | 38.1 | 0.24 s | 5.30 s |
| 冈格尼尔级，光影，录屏 | 6,144 m | 426 刻 | 256.20 m/s | 36.9 | 0.24 s | 6.14 s |
| 白昼号，光影，舱内作业 | 8,192 m | 586 刻 | 256.02 m/s | 55.7 | 0.24 s | 4.92 s |
| 白昼号，无 DH 和光影 | 6,144 m | 426 刻 | 256.02 m/s | 58.9 | 0.25 s | 3.55 s |
| 冈格尼尔级，转向 90° | 6,144 m | 426 刻 | 256.01 m/s | 58.7 | 0.30 s | 5.29 s |
| 白昼号，受阻、制动后斜向航行 | 6,144 m | 426 刻 | 256.02 m/s | 58.9 | 0.30 s | 3.88 s |
| 冈格尼尔级，光影，长航 | 32,768 m | 2,506 刻 | 256.00 m/s | 36.4 | 0.25 s | 6.30 s |
| 冈格尼尔级，DH 3.4.1 对照 | 6,144 m | 426 刻 | 256.02 m/s | 35.4 | 0.30 s | 5.60 s |

- 航速按首段连续满速时的实际水平路程除以单调时钟经过时间计算，游戏刻调度存在小幅计时波动。服务端逐刻断言满速位移 12.8 格。冈格尼尔级 6,144 米无录屏组满速时，客户端 812 帧每帧都有地面绘制记录，P95 帧间隔 36.40 ms，最长 47.54 ms。服务端平均每刻 6.44 ms，P95 为 12.73 ms。除两次无录屏测试外，其余组包含截图开销，舱内组有较长时间在看容器，不能当作同一渲染负载的对比。
- 冈格尼尔级录像组、白昼号作业组的首段满速区间，航线中心分别经过 341、469 个未完整加载的不同区块。前者合入 612 个 DH 补充采样，后者合入 2,504 个。表中八组测试的常规航道区块票始终为 0。真实起点、原版周边加载、工作空间和落点仍会占用区块。急停耗时按冻结位置至整舰同步的记录计算，首次生成地形时浮动较大。
- 白昼号在满速期间保持自动巡航，离座步行约 1.19 格再返回，放下熔炉并用一份煤与一份原铁炼得一枚铁锭。到站时容器仍打开，取物后背包内数量正确。两舰均已用新客户端读档，校验舰号、位置、货物、驾驶权和临时票释放。
- 白昼号在头顶石块下方约 0.60 格停住，爬升途中按 B 同样能停。移除障碍后用 X/Z 坐标跨负坐标斜向飞行。冈格尼尔级验证了转过 90° 后按最终舰体方向申请区块。
- 本机专服与两个客户端完成 165 刻满速巡航。乘员输入注入 277 次延迟，满速建造并按 B。两端舰体跟踪中断为 0，1,780 个服务端样本中乘员位置与甲板投影最大偏差为 0 格。
- 单人满速时通过暂停菜单同等的离开流程退出。退出瞬间航线 X2300.54、实体 X11.5。重进后恢复在 X11.5，货物和驾驶钥匙保留，交接计数为 0，没有残留预载票或自行续飞。
- 32,768 米光影长航未截图、未录屏。连续满速 125.25 秒，经过 2,005 个不同的未完整加载区块，首段满速记录 4,565 帧。前 120 秒每 10 秒一段，实速 255.91 至 256.07 m/s，客户端最多缓存 503 张地表图块。距目标 6,133.36 米时首次预留落点。此前服务端每 10 秒测得的已加载区块数峰值为 2,586，预加载后升至 3,873。满速期间服务端平均每刻 4.68 毫秒，客户端帧间隔 P95 为 37.27 毫秒，最长 99.92 毫秒。
- 248 项 Java 测试通过，无跳过。实机另测 32 / 64 m/s 常规巡航、驾驶钥匙丢失、邻舰与地形障碍、落点占用、跃迁取消、4,096 与 16,384 米跃迁，以及同一开发版保存后私人航点重新读入与删除单条记录。

验收使用真实 Minecraft 客户端、游戏渲染和服务端，操作由测试程序驱动。测试世界会预置船只、玩家和材料，普通主世界航道中段没有提前生成。数据说明本机的表现，无法保证所有显卡、光影包、模组组合或远程服务器的表现。

### 兼容性记录

- [DH 3.4.1](https://modrinth.com/mod/distanthorizons/version/BoqqUsRP) 搭配同一套 Iris、Sodium 和 BSL，早期测试程序直接停止客户端时发生三次保存挂起。线程栈落在 Minecraft 的 `ChunkMap.processUnloads`，其中一次尚未生成舰船。测试改为落点稍作停留，再按暂停菜单的正常流程断开单人世界。3.4.1 和 3.5.0 均完成飞行、所有维度保存、新客户端读档和重新驾驶。没有改动 Minecraft 的卸载逻辑。测试没有单独证明造成挂起的根因。
- DH 3.5.0 初测采用 11 线程、256 区块，起飞前出现一次 `LodQuadTree` 细节等级异常，仍能飞行及正常保存。表中光影实例统一使用 4 线程、128 区块。保留原有光影包自身的选项警告。只验收了上列组合。
- 首次长航测试误用每 4 刻刷新的仪表剩余距离来断言预载时机。修正后按每个服务端游戏刻的真实航线坐标独立计算剩余距离，同时检查预载窗外无预留、进入后有预留和 R 无目标持续飞行时无提前预留，未放宽 6,144 米门槛。

## 复现

命令从项目根目录执行。单客户端脚本使用 `build/smoke-<场景>` 下的独立测试世界。以下命令使用项目默认的 NeoForge 21.1.248。下文的启动命令按默认目录描述，本次实测用 Gradle 初始化脚本将同样的实例隔离到 `build/g51/dev` 下。复测已有世界时，先运行同名基础场景，再依次运行带 `-reload` 的场景。

```powershell
.\gradlew.bat '-Pmod_version=0.1.0-alpha.29-g51.dev' :test :core:test :cruise:test :moving-space:test build
.\gradlew.bat -Psmoke -Pg0=g51 runClient
.\gradlew.bat -Psmoke -Pg0=g51-reload runClient
.\gradlew.bat -Psmoke -Pg0=g51-gate runClient
.\gradlew.bat -Psmoke -Pg0=g51-gungnir-turn runClient
.\gradlew.bat -Psmoke -Pg0=g51-interrupt runClient
.\gradlew.bat -Psmoke -Pg0=g51-interrupt-reload runClient
.\gradlew.bat -Psmoke -Pg0=g5 runClient
.\gradlew.bat -Psmoke -Pg0=g5-reload runClient
.\gradlew.bat -Psmoke -Pg0=g5-reliability runClient
.\tools\verify-crew.ps1 -High
```

光影组分别在对应测试目录的 `mods` 放入该版本的 DH、Sodium 和 Iris，在 `shaderpacks` 选用本机光影并在该实例启用，保持统一视距。下列命令本身不会安装或打开光影。性能组会跳过截图和视频采集。若要记录原始帧，在普通录像组追加 `-PtransitCapture`，1280 × 720 约需额外 2 GB 空间。

```powershell
.\gradlew.bat '-Pneo_version=21.1.268' -Psmoke -Pg0=g51-gungnir-dh35-iris runClient
.\gradlew.bat '-Pneo_version=21.1.268' -Psmoke -Pg0=g51-gungnir-dh35-iris-reload runClient
.\gradlew.bat '-Pneo_version=21.1.268' -Psmoke -Pg0=g51-work-iris runClient
.\gradlew.bat '-Pneo_version=21.1.268' -Psmoke -Pg0=g51-work-iris-reload runClient
.\gradlew.bat '-Pneo_version=21.1.268' -Psmoke -Pg0=g51-gungnir-dh35-iris-perf runClient
.\gradlew.bat '-Pneo_version=21.1.268' -Psmoke -Pg0=g51-gungnir-long-dh35-iris-perf runClient
.\gradlew.bat '-Pneo_version=21.1.268' -Psmoke -Pg0=g51-gungnir-dh34-iris runClient
.\gradlew.bat '-Pneo_version=21.1.268' -Psmoke -Pg0=g51-gungnir-dh34-iris-reload runClient
```

同时核对进程正常结束、日志出现 `All dimensions are saved` 和结果文件中的 `PASS`。首次试飞写入 `high-result.txt`、`flight.csv`、`frames.csv` 和 `navigation.txt`。重新进入世界后，`result.txt` 保存读档结论。逐刻数据的 `x/z` 是服务器航线坐标，`anchorX/anchorZ` 是实体位置，`groundChunk` 表示航线中心的完整区块在该刻是否已就绪，`window` 与 `arrival` 分别统计常规巡航票和落点预留列。掉帧排查时使用无录屏组的 `frames.csv`。
