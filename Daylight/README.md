# 白昼号 · Daylight

用 Blender 5.2.2 LTS 制作，按一米一格设计。仓库提供 `build.py` 与 `Daylight.glb`。普通开发直接使用已烘焙的网格。需要编辑 Blender 工程时，先按下文的导出步骤在本地生成 `Daylight.blend` 和预览图。

## 查看与编辑

- 打开 Daylight.blend。根对象 Daylight 的本地 −X 为舰首，Z 为上方，原点在全长中点的甲板基准面上。按小键盘 0 进入主相机，F12 可用 Cycles 渲染。需要显示选择轮廓和网格时，用视口的「叠加层」按钮重新开启。
- 在大纲视图选择 Daylight，打开对象属性下的自定义属性。hatch 从 0 调到 1，舱门先外移再向前滑开。step 从 1 调到 0，三级踏板收进底盘。默认关门、踏板放下。
- 隐藏 02 顶盖集合可从上方查看内部。隐藏 08 可选桌椅集合即可清空客舱。06 驾驶舱保留双人座、仪表和控制台。分组服务于美术编辑，整舰共用一个根坐标系。
- 舰长 38 米，主舱净长 24 米，净宽 7 米，净高 3 米。主体外宽 8 米，推进舱最宽约 8.56 米，展开踏板后总宽约 9.40 米。门洞净宽 2 米，净高 3 米。

## 甲板与舷窗

![白昼号整格甲板图](../docs/daylight-grid.svg)

以船身中线为第 0 列，宽度为 X = −3 至 +3。主舱纵向有 24 排，Z = −13 至 +10。单格占据 X 左右各半格、Z 至 Z + 1，高度从地板 Y = 0 起算。摄像机与玩家在连续空间移动，格线用于建模、摆放和碰撞。

| 部位 | 尺寸与位置 |
| --- | --- |
| 客舱桌椅 | 左右最外列各两组。桌子在 Z = −8、8，每张桌子前后各一把椅子。每件占地 1 × 1，整组预留 3 × 1 × 2 的碰撞空间 |
| 侧窗 | 两侧各四扇，前后短窗 3 × 2，中间长窗 5 × 2。窗台距地 1 格，窗间立柱宽 1 格。舰首风挡单独贴合斜面 |
| 可装修区 | 中间 20 排，保留中央一列。扣除桌椅后地面可放 108 格，第三层可利用桌椅上方，共 336 个可摆放位置 |
| 登舰区 | 尾部预留 3 排，入口对齐双格舱门中心。另有 1 排留给驾驶舱前的通行空间 |
| 驾驶舱 | 两座位于 X = ±2、Z = 11 的格心，坐垫高半格。只有一人可获得驾驶权。座椅、桌面和尾部柜体为固定模型 |

格子边界与占地严格对齐。扶手、软垫、窗框、灯带与倒角可在占地内使用小数尺寸。地板格线随舰体网格一起导出，不生成独立方块实体。

## 导出与验证

Daylight.glb 是 Y 轴朝上的静态交换文件，材质使用常量色，无需外置贴图。按材质和运动组批量合并。Hatch slider 和 Boarding stair 保留独立节点，Blender 驱动器不会在 GLB 内执行。Seats 前缀标记可选桌椅。没有游戏碰撞体、方块放置逻辑或运行时着色器。

生成的 Daylight.png 为外观，Boarding.png 为侧门开启的舰尾，Cockpit.png 为驾驶舱，Deck.png 为去顶俯视图，Lounge.png 和 Aisle.png 展示桌椅及通道。Blender 输出可能包含本地路径，这些文件默认不进版本库。

在本目录用 Blender 命令行运行下列指令。第一条会重新生成并覆盖同名模型与渲染图，手动修改后请先另存。第二条会重新打开源文件，检查长度、舱门和中线通道，并重新导入 GLB 检查尺寸。

```sh
blender -b --factory-startup --python-exit-code 1 -P build.py -- final
blender -b --factory-startup --python-exit-code 1 -P build.py -- verify
```

仅生成工程和 GLB 时可将 `final` 换为 `model`。建模脚本和游戏读取同一份[尺寸表](../core/src/main/resources/dev/starship/core/design/daylight.properties)。修改布局后，在项目根目录运行 `python tools/draw_deck.py` 更新甲板图。GLB 更新后，运行 `python tools/bake_daylight.py` 并一并提交生成的 `src/main/resources/assets/starship/models/daylight.bin.gz`。修改舰体轮廓还需复核包围盒、驾驶舱、推进器与舱门，见[架构与开发约定](../docs/architecture.md)。
