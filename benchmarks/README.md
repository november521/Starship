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

在相同机器上分别装 Starship、Sable、只含 NeoForge 和测试夹具的原版地面。最后一组不传 `subject`。这组测行为，不计入上面任何性能样本。

```powershell
.\gradlew.bat -p benchmarks -Pdig -Pengine=starship -Psample=digA '-Psubject=../build/libs/starship-0.1.0-alpha.13.jar' runClient
.\gradlew.bat -p benchmarks -Pdig -Pengine=sable -Psample=digB '-Psubject=../build/subjects/sable.jar' runClient
.\gradlew.bat -p benchmarks -Pdig -Pengine=terrain -Psample=digV runClient
```

每次按下攻击键前检查原版准星命中和交互距离。在同一局部坐标对准连续三块石头。第 25 刻按住，50 刻松手。换生存铁镐，第 91 刻开始挖、94 刻打断，120 刻再挖。154 刻重建为放有七颗绿宝石的木桶，185 刻开始创造破坏，220 刻合计玩家背包和附近掉落实体。夹具仅在独立游戏进程里驱动按键，不接管桌面鼠标。

每个目录的 `mining.txt` 记录客户端测试刻和服务端实际状态。掩码的最低三位依次代表从近到远三块石头，1 表示该格仍有方块。工具耐久为客户端观察值，离散采样无法确定首次同步刻。可在启动日志里找 `DigAction`、`DigEvent` 和 `DigSpeed`。比较服务端同一动作的结束与开始之差，三个进程的绝对世界刻可以不同。用 `breaking.png` 复核裂纹，`result.txt` 需报告 PASS。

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
