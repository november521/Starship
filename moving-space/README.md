# MovingSpace · G0 移动空间

这个 Java 21 子项目用于计算移动空间内的几何变换。可在仓库根目录单独构建和测试，无需启动 Minecraft。

```powershell
.\gradlew.bat :moving-space:build --warning-mode fail
```

生产代码引用 JDK 和 `:core` 的四个几何值。生成的独立库位于 `moving-space/build/libs/`，供开发验证使用。Alpha.8 在根项目中打包同一份类，玩家只安装根项目的模组 JAR。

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

[Deck](src/main/java/dev/starship/space/cabin/Deck.java) 保存各格高度，负责命中选取和邻近碰撞。[Walker](src/main/java/dev/starship/space/cabin/Walker.java) 记录舱内脚底坐标和竖直速度。服务端直接把结果用最新位姿投到世界，每刻只投影一次。站立和腾空共用这套表示。[Route](src/main/java/dev/starship/space/cabin/Route.java) 根据起始位姿和刻数计算测试航线。

[几何和运动测试](src/test/java/dev/starship/space/cabin/DeckTest.java) 与[实机验收](../docs/g0-acceptance.md) 分别记录。设备库存、菜单和网络协议位于游戏接入层。
