# MovingSpace · G0 移动空间

这个 Java 21 子项目用于计算移动空间内的几何变换。可在仓库根目录单独构建和测试，无需启动 Minecraft。

```powershell
.\gradlew.bat :moving-space:build --warning-mode fail
```

生产代码引用 JDK 和 `:core` 的四个几何值。生成的独立库位于 `moving-space/build/libs/`，供开发验证使用。根项目打包同一份类，玩家只安装根项目的模组 JAR。

## 依赖约束

1. [核心项目](../core/build.gradle)在 `core/build/api/` 生成仅含几何类的编译用 JAR。巡航和移动空间通过 `geometryElements` 使用它。编译器看不到飞行、控制和乘员实现，连按键常量也不能直接引用。
2. [verifyCoreOnly](../gradle/core-only.gradle) 检查两个模块的生产编译和运行时类路径。额外的工程、第三方库或文件依赖会让检查失败。JUnit 与 ArchUnit 只在测试中使用。
3. [架构测试](src/test/java/dev/starship/space/SpaceArchitectureTest.java) 检查可见的核心类型与独立 JAR。模块内部类必须位于 `dev.starship.space` 下，一级子包之间不能循环依赖。对外仅允许 `java.*`、`Point`、`Pose`、`Cell` 和 `Box`。后两个值分别用于稳定的局部格编号和身体占位检查。继续隔离加载器、物品、按键与世界对象。

运行 `.\gradlew.bat :moving-space:check --rerun-tasks` 可单独复验。测试结果位于 `moving-space/build/reports/tests/test/index.html`。根项目的 `checkFlight`、`check` 和 `build` 也会执行这些检查。

## 一步运动

为同一平台的同一刻创建一个 [SpaceMotion](src/main/java/dev/starship/space/motion/SpaceMotion.java)，在所有受支撑的点之间复用。传入实际执行的起止位姿。若本刻被障碍挡停，终点应等于起点。

```java
var before = new Pose(8, 90, -7, 0);
var after = new Pose(10, 91, -8, 90);
var step = new SpaceMotion(before, after);
Point next = step.carry(new Point(8, 92, -3)); // 约为 (6, 93, -8)
```

`carry` 的输入和输出都是世界坐标。输入点的局部坐标保持不变，结果等价于 `after.world(before.local(point))`。绕竖轴正向转动 90° 时，局部正 Z 转向世界负 X。`yawDeltaDegrees()` 返回区间 `[-180, 180)` 内的最短有符号转角。

调用方负责判断脚下是否存在支撑面，并单独处理个人走跳、碰撞和网络同步。不要对同一步同时施加骑乘定位与平台位移。

## 随动计算的验收范围

[单元测试](src/test/java/dev/starship/space/motion/SpaceMotionTest.java) 覆盖静止、平移升降、偏心旋转、角度跨界、空输入和 2,000 组大坐标样本。另一个用例在半径 60 格处按每秒 12° 连续旋转 600 刻，每刻检查局部位置和移动距离。

## 试验舱

- [Deck](src/main/java/dev/starship/space/cabin/Deck.java) 按空间尺寸分区保存碰撞形状和准星选取形状。每格可有多个长方体，碰撞只访问本步扫过的格子。红石线可以选中，走过时脚底仍接触甲板。
- [Walker](src/main/java/dev/starship/space/cabin/Walker.java) 在船内更新脚底坐标、三轴速度、支撑、潜行、冲刺和起跳冷却。每一步都保存下一刻能继承的水平速度。默认按干燥石材计算，常规地面每刻保留 54.6% 速度，空中保留 91%。冲刺起跳单独添加向前推力。转向或急停改变船的位姿，玩家仍保留自己的舱内运动。登舱由 [Boarding](src/main/java/dev/starship/space/cabin/Boarding.java) 检查净空和其他乘员，优先恢复上次位置。
- [CrewContactTest](src/test/java/dev/starship/space/cabin/CrewContactTest.java) 覆盖成对推挤。两人走完当前步后，给发生接触的乘员加上相反方向的速度。下一步由同一套扫掠检测处理墙、台阶和边缘。队伍和权限检查留在游戏层。
- [CargoSweepTest](src/test/java/dev/starship/space/cabin/CargoSweepTest.java) 验证物品的实际宽高、滑动、支撑和舱口。调用方传入已包含重力的速度，`moveCargo` 只处理被阻挡的分量。[Gangway](src/main/java/dev/starship/space/cabin/Gangway.java) 在离舰时按同一点的前后位置计算随船速度。
- [MotionInbox](src/main/java/dev/starship/space/cabin/MotionInbox.java) 给服务端限定每刻一步，缓冲 4 步。输入成批到达时短暂等待缺口，持续静默则用中性输入继续重力与刹停。[MotionPrediction](src/main/java/dev/starship/space/cabin/MotionPrediction.java) 在客户端最多保存 32 步。确认、重放、断续和过载均可脱离 Minecraft 测试。
- [RemoteMotion](src/main/java/dev/starship/space/cabin/RemoteMotion.java) 为旁观者播放已确认的姿态。最多暂存 4 个样本，每刻取一个。若网络停顿过久或刚摆的方块占用了旧位置，改从最新的有效姿态显示。不会用世界速度推算乘员脚步。
- [CabinAddress](src/main/java/dev/starship/space/cabin/CabinAddress.java) 定义设备地址与局部坐标换算，具体方块、区块、库存和网络包由游戏接入层管理。[Route](src/main/java/dev/starship/space/cabin/Route.java) 给出测试航线。

[运动和延迟](src/test/java/dev/starship/space/cabin/MotionTest.java)、[队友动作缓冲](src/test/java/dev/starship/space/cabin/RemoteMotionTest.java)、[混合障碍与登舱](src/test/java/dev/starship/space/cabin/MovementCourseTest.java) 及[游戏验收](../docs/g0-8-acceptance.md) 分层验证。
