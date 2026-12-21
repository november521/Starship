# 巨构测试舱

独立的 NeoForge 客户端工程。每次只装一个被测 JAR。测试工程、测试依赖和测量代码均不打入星舰模组。比较的是两种实现下相同厚壁舱室的开销。结果无法代表任意飞船、全功能通用物理、独立服务端或光影整合包。

## 重跑

使用 JDK 21，在仓库根目录运行。准备同一份 Sable 2.0.6 的 1.21.1 NeoForge JAR，放在本地 `build/subjects/sable.jar`。本项目不分发它。下方的路径从 `benchmarks` 解析。复查旧版本时应把星舰 JAR 参数替换为对应发行物，并核对 SHA-256。

```powershell
.\gradlew.bat build
.\gradlew.bat -p benchmarks -Pengine=starship -Psample=A1 '-Psubject=../build/libs/starship-0.1.0-alpha.11.jar' runClient
.\gradlew.bat -p benchmarks -Pengine=sable -Psample=B1 '-Psubject=../build/subjects/sable.jar' runClient
.\gradlew.bat -p benchmarks -Pengine=sable -Psample=B2 '-Psubject=../build/subjects/sable.jar' runClient
.\gradlew.bat -p benchmarks -Pengine=starship -Psample=A2 '-Psubject=../build/libs/starship-0.1.0-alpha.11.jar' runClient
python benchmarks/summarize.py benchmarks/build/measure-A1 benchmarks/build/measure-B1 benchmarks/build/measure-B2 benchmarks/build/measure-A2
```

需要图形环境。自动测试会隐藏自己的窗口。若只检查流程可加 `-Pquick`，缩短后的数字不得与正式样本混用。使用新样本名，避免误用旧的存档或旧的性能数据。控制台应报告成功，样本目录的 `result.txt` 需以 PASS 开头。程序重启之间不要改变系统电源模式、操作显卡或并行启动其他游戏。

## 负载与核验

- 原版超平坦世界，种子 7，和平，创造。1280 × 720，视距 6，模拟距离 5，关闭垂直同步，最大帧率设置为 260（无限制档位）。每轮重建一个世界和一个 31 × 64 × 8 格舱室，挖出 15 × 24 × 6 格空腔。共 13,712 格普通方块，材质为平滑石头、平滑石英、灰色混凝土和海晶灯。无方块实体。玩家静止站在相同的局部位置。
- 分四段运行。先静止，然后沿 Z 轴以 200 刻为周期往返 32 格，再绕垂直轴每刻转 0.6 度，最后停止旋转，每 5 刻在正前方替换一格石英和蓝色混凝土。每段预热 400 个客户端刻，取三个连续的 500 刻窗口。采样外保存实机截图。每段结束逐格校验所有方块。平移阶段检查船体和镜头位移，转向检查实际角度。编辑结束复原墙体。
- 两端均在测试中按预设轨迹写入变换。Sable 使用公开的组装入口和刚体位姿接口，保留它自己的物理系统。星舰使用机库的位置更新入口，带独立外壳及船员控制。两者没有执行同一套碰撞求解、寻路或地形探测。Sable 接近超平坦地面，星舰的甲板高 6 格。方块光、环境遮蔽、最低照明、外壳绘制、世界 Y 坐标存在差异。
- `ServerTickEvent.Pre` 到 `Post` 是集成服务端事件间耗时，包含测试位姿写入，无法覆盖其他线程的全部工作。连续 `RenderFrameEvent.Post` 之间是客户端帧间隔，包含其他客户端工作。图形窗口隐藏，系统合成和显示器实际呈现开销不同。结果不能直接换算成游玩时屏幕 FPS。
- 一份 CSV 的两列是独立时间序列，单位纳秒。同一行的两个值没有一一对应的意义。汇总器先在各窗口取向上取整的百分位，再对同一 JAR 的各窗口取中位数。最大值取所有窗口的最大值。相同环境、通过完整场景、采样长度合格的样本才进入汇总。报告实际窗口数、尾部和最大值，不能只选最快一段。
- `subject.txt` 记录 JAR 摘要，`environment.txt` 记录游戏实际使用的显卡与设置，`measurements.txt` 给出各窗口的初步统计。`summarize.py` 只需要 Python 标准库。

## 挖掘行为对照

在同一台机器上分别运行普通地面、Sable 2.0.6、星舰和延迟回包的星舰。每次使用新样本名。地面只加载 NeoForge 和测试夹具。两个星舰样本应使用同一个 JAR。这里比较输入与行为，帧率测试另见上文。

```powershell
.\gradlew.bat -p benchmarks -Pdig -Pengine=terrain -Psample=digV runClient
.\gradlew.bat -p benchmarks -Pdig -Pengine=sable -Psample=digB '-Psubject=../build/subjects/sable.jar' runClient
.\gradlew.bat -p benchmarks -Pdig -Pengine=starship -Psample=digA '-Psubject=../build/libs/starship-0.1.0-alpha.18.jar' runClient
.\gradlew.bat -p benchmarks -Pdig -PdigLag -Pengine=starship -Psample=digL '-Psubject=../build/libs/starship-0.1.0-alpha.18.jar' runClient
python verification/verify_mining.py benchmarks/build/measure-digV benchmarks/build/measure-digB benchmarks/build/measure-digA benchmarks/build/measure-digL
```

夹具只在隔离进程内驱动按键，按下前核实准星和触及距离。在同一局部坐标对准连续三块石头。第 25 刻按住，50 刻松手。换生存铁镐，第 91 刻开始挖，94 刻打断，120 刻再挖。154 刻放入装有七颗绿宝石的木桶，185 刻开始创造破坏，220 刻合计背包和掉落物。250 刻拆上半砖，305 刻切到生存后按住攻击连续拆除三块黏液块。

每个目录的 `mining.txt` 记录服务端方块与客户端观察到的耐久。`feedback.tsv` 按客户端测试刻记录两端实际方块、准星深度、原版裂纹阶段、手臂动画、附近新加入的地形粒子及声音请求。声音在静音运行时由 NeoForge 事件获取，坐标相对玩家眼睛，距离超过六格的声源和粒子不计。粒子高度以目标格底面为零。掩码的低三位分别代表从近到远的三格。客户端这一列是保留的真实方块镜像，预测期间已经看不见的方块仍可能在其中。可以用 `breaking.png` 复核裂纹。

延迟组在第 24、119、304 刻开始暂扣舱室编辑、挖掘阶段和拒绝回包，分别在第 41、136、317 刻检查服务端已完成、镜像仍有原方块，再按顺序交还。第 311 刻开始收集发往服务器的舱内输入，第 313 刻把最后两次秒挖一起送出，检查服务器按顺序处理，三块黏液块全部消失。夹具保留正常的按键和服务器时钟。四组的 `result.txt` 都须成功，脚本再逐刻对照六段操作，包括上半砖采样范围、重复爆散和音源偏差。详见[挖掘验收](../docs/g0-15-1-acceptance.md)。

## 舱内物品与查询对照

用独立游戏进程运行星舰、Sable 和仅装 NeoForge 测试夹具的地面组。按上文准备环境和对应版本的 JAR。每次更换样本名。测试使用在相同局部坐标组装的 13,712 格房间，站位与挖掘测试一致。关闭其他游戏，让每个进程独立完成。

```powershell
.\gradlew.bat -p benchmarks -Pcargo -Pengine=starship -Psample=qA '-Psubject=../build/libs/starship-0.1.0-alpha.14.jar' runClient
.\gradlew.bat -p benchmarks -Pcargo -Pengine=sable -Psample=qB '-Psubject=../build/subjects/sable.jar' runClient
.\gradlew.bat -p benchmarks -Pcargo -Pengine=terrain -Psample=qV runClient
```

1. 在漏斗上方投入 7 个绿宝石，在半砖上方释放 13 个金锭，在浮冰上给一个铜锭每刻 0.05 格的水平速度。检查漏斗内外物品总量，记录吸入时间、铜锭速度比和拆半砖后的落差。接触行为单独记录。PASS 只表示数量守恒、实体身份及拾取查询通过。
2. 清理测试设备，在 128 个相邻格中心各放一个不会被玩家拾取、不会因重力下落的原版物品。先在主世界确认能查到全部 128 个实体。每组用原版 `getEntitiesOfClass` 对本地每格查询 4 次，每次验证只返回期望的那个原生对象。
3. 在集成服务端每刻结束时运行一批 512 次查询。预热 40 批后记录 160 批。每个样本的 81,920 次查询都要核验通过。输出 `cargo.txt`、`queries.csv`、`result.txt` 和运行环境信息。每个 CSV 样本是整批查询、循环与身份检查的耗时。只用于比较这个固定查询负载，不能换算成整刻或帧率。

## 机关与水流对照

三次独立启动。请在新样本目录中运行，区别于上方的计时试验。

```powershell
.\gradlew.bat -p benchmarks -Pmechanics -Pengine=starship -Psample=mA '-Psubject=../build/libs/starship-0.1.0-alpha.15.jar' runClient
.\gradlew.bat -p benchmarks -Pmechanics -Pengine=sable -Psample=mB '-Psubject=../build/subjects/sable.jar' runClient
.\gradlew.bat -p benchmarks -Pmechanics -Pengine=terrain -Psample=mV runClient
python benchmarks/mechanics.py benchmarks/build/measure-mA benchmarks/build/measure-mB benchmarks/build/measure-mV
```

- 每组都在相同的 13,712 格静止房间运行。把脚底换算到压力板所在方块的底面中心，起始偏差必须小于 0.02 格。只有这一处比较局部起点。机械位移均使用实体的主世界坐标减去它的起点，保留船体自然微动造成的误差。
- 时间以集成服务端观测刻计。第 0 刻生成机关和水源，4 刻投入两组铜锭，19 刻检查脚下石板、灯、木板上的物品和水面。启动架空一格的蜂蜜块活塞，30 刻断电并收走水源，46 刻检查收回后的货物，移除脚下石板。55 刻启动推石英块的活塞，逐刻记录推人过程，76 刻断电，95 刻再次检查。
- 第 95 刻重新注水并搭好水道。在原站位四周围起 3 × 3 格、两格深的水池，覆盖活塞推人后的不同落脚位置。保留原站位，不对玩家做额外传送。138 刻各向静水池和水道释放 7 个零初速铜锭。再过 20、55、100 刻检查玩家眼睛、物品浮力及水平漂移。每组 7 个铜锭均在检查后移除，木板上的一组专门用于检查松开开关。
- `result.txt` 的 PASS 覆盖房间完整性和三组运动货物数量。运行 `mechanics.py` 复核样本身份、环境、记录完整性、起点、开关状态、活塞目标格、水格数、玩家位置是否在池中和浸水状态，并打印各组位移。位移存在差异时保留原始数字。对比时不要把 PASS 解释成所有细节与原版完全相同。

## 核对静态网格的局部更新

本组只做正确性核验，在捕获时同步读取 GPU 数据。每个场景都要用同一份 Alpha.16 JAR。请使用支持 OpenGL 4.5 的测试机完成三路对照。游戏在较老的桌面 OpenGL 上会自动选择绑定缓冲区的路径。

```powershell
$jar = '-Psubject=../build/libs/starship-0.1.0-alpha.16.jar'
.\gradlew.bat -p benchmarks -Pengine=starship -Psample=ds1 -Pmesh=direct $jar runClient
.\gradlew.bat -p benchmarks -Pengine=starship -Psample=gl1 -Pmesh=bound $jar runClient
.\gradlew.bat -p benchmarks -Pengine=starship -Psample=pg1 -Pmesh=page $jar runClient
python benchmarks/meshes.py benchmarks/build/measure-ds1 benchmarks/build/measure-gl1 benchmarks/build/measure-pg1
```

1. 三个进程按完全相同的顺序改动 13,712 格厚壁房间。先改单块，再同时修改两处分区内的多块，替换被遮挡的一格，挖出窗口、装玻璃、安装光源、还原。最后实际放入箱子和漏斗，确认 16 个金锭守恒且中途仍在输送，再拆除还原。每个阶段保存一帧图像及 8 个不透明分区的哈希。
2. `direct` 使用 OpenGL 4.5 直接上传改动，`bound` 强制先绑定再恢复，`page` 关闭局部上传作为对照。验证程序逐一比对分区与阶段，检查拆墙触发重建、隐藏面没有泄漏、原状可恢复、漏斗输送没有重建地板。顶点按原始字节比较，仅清除每个 36 字节顶点末尾没有定义的填充字节。玻璃和箱子由独立路径绘制，另看截图检查。
3. `meshes.txt` 的数字为本次进程的累计计数。`rebuilds` 与 `visits` 统计分区重建次数和重建访问的静态格数。`uploads` 为整批上传的顶点字节数，含舰壳。`patches`、`cells`、`patchBytes` 分别为局部更新的分区批数、格数与上传字节数。所有计数均在独立性能测试时关闭。不要把网格字节数当成网络流量或帧率。

## 按服务端执行步数测量

原有模式把每 500 个客户端刻作为一个窗口，在服务器过载时，两个引擎完成的动作次数会不同。加 `-PfixedTicks` 后，预热与采样由服务端推进。**两套模式的数字必须分开报告。** 正式测量每次换新的样本名，交错启动不同引擎，不能同时启动其他游戏。

```powershell
.\gradlew.bat -p benchmarks -PfixedTicks -Pengine=starship -Psample=ship01 '-Psubject=../build/libs/starship-0.1.0-alpha.16.jar' runClient
.\gradlew.bat -p benchmarks -PfixedTicks -Pengine=sable -Psample=sable01 '-Psubject=../build/subjects/sable.jar' runClient
python benchmarks/summarize.py benchmarks/build/measure-ship01 benchmarks/build/measure-sable01
```

- 服务端每段预热 400 刻，之后连续记录三个各 500 刻的窗口。每段共执行 1,900 步，直线往返、转向和改墙由同一计数器驱动。改墙阶段含预热共切换 380 次。每段结束验证所有 13,712 个方块。
- 渲染线程丢弃横跨窗口边界的帧间隔。截图只在预热中采集，采样期间不回读缓冲区。全部工况结束后才在客户端写结果。各时间序列仍独立。
- `windows.csv` 记录每段具体样本数、首刻开始到末刻结束的墙钟时长、超过 50 毫秒的服务端事件区间数。该时长包含正常的刻间等待，不等于计算耗时之和。汇总时逐项同原始 CSV 交叉验证。文件缺失或即便少 1 个服务端刻也会报错。

## 同一分区、同一时刻的材质更新

```powershell
$jar = '-Psubject=../build/libs/starship-0.1.0-alpha.16.jar'
.\gradlew.bat -p benchmarks -Pengine=starship -Psample=cost1 -Pmaterial $jar runClient
.\gradlew.bat -p benchmarks -Pengine=starship -Psample=cost2 -Pmaterial -PreverseOrder $jar runClient
python benchmarks/material.py benchmarks/build/measure-cost1 benchmarks/build/measure-cost2
```

- 服务端先把前墙的一格在蓝色混凝土与平滑石英之间真实切换。客户端收到变化并绘制后，夹具在同一帧的末尾重放两次该分区的上传，分别强制标记一次单格替换和一次分区失效。重放只更改本地绘制缓存，计时包含真实分区更新函数和反射调用开销。两种方式都有新版的面索引。
- 每轮先预热 64 对，再采集 200 对。先后顺序以 ABBA 为一组，第二个进程改为 BAAB，每种材质两种顺序出现次数相同。每次先等待之前的图形调用完成，测 CPU 提交时长与等待本次 OpenGL 完成的总时长。逐项检查全量和局部传输计数及显卡错误。
- `material.csv` 负号行是预热。汇总器分别给出第 50、95、99 百分位（微秒）、每对整页耗时除以局部耗时的比值中位数和局部耗时更低的次数。此实验强制同步显卡，只用于定位局部处理成本，不能和正常帧间隔相加，也不能代表整场游玩速度。

## 混合生产线

```powershell
$deps = '-PfactoryMods=../build/subjects/factory'
.\gradlew.bat -p benchmarks -Pengine=starship -Psample=fabA $deps '-Psubject=../build/libs/starship-0.1.0-alpha.16.jar' runClient
.\gradlew.bat -p benchmarks -Pengine=sable -Psample=fabB $deps '-Psubject=../build/subjects/sable.jar' runClient
.\gradlew.bat -p benchmarks -Pengine=terrain -Psample=fabV $deps runClient
python benchmarks/factory.py benchmarks/build/measure-fabA benchmarks/build/measure-fabB benchmarks/build/measure-fabV
```

- 在本机准备原始 NeoForge 版 Create 6.0.10、Mekanism 10.7.19.85、AE2 19.2.20、GuideME 21.1.22。文件名和 SHA-256 在 `build.gradle` 的 `devices` 表中。夹具只复制这四个文件和指定被测 JAR，每次用一个新样本目录，不修改本机游戏实例。依赖不在仓库或测试包里分发。
- 房间里安装 6 排设备。每排 11 个方块实体，包括电动马达与石磨、创造能源单元与充能器、满电创造能量立方与基础通用线缆和通电熔炼炉、三只漏斗与普通熔炉。每台加工设备安排 4 份原料，用各模组的设备和原生配方完成生产，不在夹具中调用机器更新或直接注入能量。
- 模组设备由测试程序每 5 刻通过 NeoForge 物品接口尝试送入或取出 1 份，取走上一份产物才发下一份。原版链由漏斗自动供料、供煤和卸货，持续核对铜总量。第 40 至 239 刻往返 32 格，第 240 至 839 刻转一整圈，地面对照组同时间保持静止。全部产出后继续检查至少 100 刻。
- `factory.txt` 各行依次是已取出数量、已投入数量、第 40 至 839 刻间观察到的产物数量、最后一次取出时刻。原版铜链只记前三项。核验 66 个在役设备与最终合计 96 个产物。观察时刻受轮询间隔和配方随机性影响，不用于性能排名，也不证明任意工厂都能运行。
