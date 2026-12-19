# MovingSpace · G0-0.2

这个 Java 21 子项目用于计算移动空间内的几何变换。可在仓库根目录单独构建和测试，无需启动 Minecraft。

```powershell
.\gradlew.bat :moving-space:build --warning-mode fail
```

生产代码引用 JDK 和 `:core` 的 `Point`、`Pose`。Gradle 将 `:core` 声明为 API 依赖，供调用方使用这两个类型。生成的库位于 `moving-space/build/libs/`，供开发验证使用。Alpha.7 的客户端和服务端仍使用原有乘员逻辑，玩家无需另装此库。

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

## 验收范围

[单元测试](src/test/java/dev/starship/space/motion/SpaceMotionTest.java) 覆盖静止、平移升降、偏心旋转、角度跨界、空输入和 2,000 组大坐标样本。另一个用例在半径 60 格处按每秒 12° 连续旋转 600 刻，每刻检查局部位置和移动距离。

本阶段只验证坐标计算。玩家站立、支撑面脱离、真实客户端画面与专服同步仍需游戏内验证。
