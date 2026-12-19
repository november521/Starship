# 冈格尼尔级 · GN 01

120 格长的单体星舰，四层甲板，410 个可装修格。此说明对应 `0.1.0-alpha.7` 本地试飞版。

## 先看模型

解压完整包后，双击本目录的 **Gungnir.html**。有 WebGL 2 支持的浏览器可以直接打开，全程离线。巡览读取游戏的顶点和贴图，自带独立灯光。只想看静帧可以先打开下列文件。

| 想看什么 | 文件 |
| --- | --- |
| 轨道上的舰艏和舰艉 | `Passage.png`、`Return.png` |
| 舰桥、餐厅和舷窗的轨道视角 | `Watch.png`、`Horizon.png`、`Window.png` |
| 比例与轮廓 | `Profile.png`、`Plan.png`、`Ventral.png` |
| 舰艏准直环、推进器、塔台和舰腹阵列 | `Nose.png`、`Drives.png`、`Tower.png`、`Dome.png` |
| 逐层布置 | `Deck1.png` 至 `Deck4.png`，图内舰艏在左 |
| 星图、船员区、机库、动力舱与观景井 | `Chart.png`、`Crew.png`、`Hangar.png`、`Reactor.png`、`Lookout.png` |

巡览里用 **0–4** 切换整舰和各层，左右方向键切换机位。拖动环顾，滚轮缩放，舱内用 WASD 步行。按 **P** 看剖视，按 **G** 显示装修格和升降台，空格暂停动画，R 复位，F 全屏。行星是 Blender 摄影布景，游戏内舷窗和观景井显示当前世界。

## 在模组里试飞

[全舰](../docs/flight/gungnir.png) · [舰桥](../docs/flight/gungnir-bridge.png) · [转向中的仪表](../docs/flight/gungnir-turn.png) · [放置预览](../docs/flight/gungnir-guide.png) · [玻璃井](../docs/flight/gungnir-glass.png) · [120 格方块版](../docs/flight/gungnir-schematic.png)

1. 使用 Minecraft Java 1.21.1、NeoForge 21.1.248 和 Java 21。将 `starship-0.1.0-alpha.7.jar` 放进实例的 `mods` 文件夹，同一实例只保留一个 Starship 版本。完整包里的其他文件不必放入游戏。
2. 建立允许命令的创造模式测试世界，需要权限等级 2。建议在开阔高空、视距至少 10 个区块时试飞，等待附近地形加载。
3. 输入 `/starship spawn gungnir`。舰体侧向生成，中心在玩家前方 38.5 格、上方 18 格处。默认的 `/starship spawn` 仍生成白昼号。
4. 在舰体中心 64 格内输入 `/starship cabin` 登上最近一艘舰的舰桥。登舰点就是升降台，轻按 X 下一层，轻按空格上一层，松开再按可继续换层。走出升降台后，空格恢复跳跃。
5. 在工坊或货舱手持书架，对准中央通道旁的浅色地板。第一人称下青色角标标出目标格。右键放置、左键移除，F1 隐藏角标。装修不消耗物品，也不产生掉落。
6. 输入 `/starship pilot` 驾驶。W 和 S 前进或倒车，A 和 D 转向，空格上升，X 下降，B 制动。G 开始同维度 4,096 格巡航。驾驶员转入客舱会停车。仪表的 HDG 为航向，M/S 显示估算航速，超过三位时显示 `>>>`。
7. Shift 离舰，留意高度。`/starship remove` 会永久删除最近的可移除空舰和它的装修。试飞前先备份已有世界。

### 甲板和格位

从舰艏到舰艉的纵向坐标记为 s，范围 0 至 120。以下坐标以米为单位，1 米等于游戏 1 格，高度相对舰体中心。每侧尺寸按宽 × 长 × 高计，中央留一格净空。升降台位于 s = 76.3 的中线上。

| 甲板 | 高度 | 主要空间 | 装修段 s | 每侧尺寸 | 两侧合计 |
| --- | ---: | --- | --- | --- | ---: |
| D1 舰桥 | +8.5 | 驾驶位、双侧值班席 | 73–76 | 2 × 3 × 2 | 24 |
| D2 生活 | +1.5 | 星图室、全景餐厅、八个铺位、工坊 | 80–91 | 3 × 11 × 3 | 198 |
| D3 工程 | −3.5 | 机库、货舱、诊断台、反应堆 | 62–72 | 3 × 10 × 3 | 180 |
| D4 观景 | −10.5 | 玻璃井、双侧观景席 | 85–86 | 2 × 1 × 2 | 8 |

可放置石头、圆石、石砖、铁块、金块、钻石块、橡木木板、云杉木板、白桦木板、白色 / 黑色 / 灰色混凝土、平滑石英块、书架和海晶灯。装修跟随舰体存档。尚未实现红石、容器、方块刻、动态光源和踩上装饰块。座椅与床铺是固定家具，穿梭艇无法单独起飞，炮座、雷达与反应堆没有独立玩法。

已在单人超平坦世界验证舱内行走、升降、装修、存档读写、普通飞行和巡航。未验证多人专服和第三方光影。

## 在世界中放置静态方块版

这两份蓝图可以单独使用。放置后是普通方块。两种比例都用实体梯子连接甲板，无法通过 Starship 的驾驶指令移动。

| 文件 | 长 × 宽 × 高 | 非空气方块 | 建议用途 |
| --- | --- | ---: | --- |
| Gungnir-120.schem | 120 × 30 × 30 | 22,175 | 快速试摆、改造舰体 |
| Gungnir-480.schem | 480 × 120 × 120 | 1,205,936 | 保留较多甲板、雷达和支架细节 |

在装有 WorldEdit 的测试实例中，将文件放入 `config/worldedit/schematics/`。参见 [WorldEdit 剪贴板与蓝图文档](https://worldedit.enginehub.org/en/latest/usage/clipboard/)。建议先在空白世界试摆，留足高度和水平空间。以下命令会跳过空气，但舰体仍能覆盖已有建筑。

```text
//schem load Gungnir-120
//paste -a
```

大版将文件名换为 `Gungnir-480`。大型粘贴可能会卡顿或超过服务器编辑额度。两份文件使用 [Sponge Schematic v2](https://github.com/SpongePowered/Schematic-Specification/blob/master/versions/schematic-2.md) 和原版方块。已核对 NBT、方块状态和连通性。小版通过测试代码直接放入新建的 MC 世界，未运行 WorldEdit 插件本身。

## 编辑和复现

- `Gungnir.blend` 用 Blender 5.2.2 制作，501 个可编辑网格，27 台相机。默认视图层是完整舰体。另有四个单层视图，切到对应甲板便可单独编辑。进入编辑模式后，将鼠标放到构件上按 L 选择相连的部分。仪表图集已打包进工程。
- `Gungnir.glb` 以甲板、材质和独立运动部件分组，82 个网格、183,894 个三角形、22 种材质。星图每 20 秒转一圈，反应堆光带反向转四圈。两组动画共用一个 20 秒循环。第 1 帧与第 481 帧姿态相同，导出无重复帧的视频时选第 1–480 帧。
- 游戏直接读取专用网格。Blender 中的手动编辑不会自动写回生成脚本。重新生成前请将手工修改另存。代码包、完整包均含建模脚本，重建游戏资源和巡览需在完整项目目录下进行。

从项目根目录执行。建模与渲染需要 Blender 5.2。方块版使用 Python 3 与 NumPy，巡览生成只依赖 Python 3 标准库。`build.py` 使用 `model` 只写工程和 GLB，使用 `all` 同时输出 27 张渲染图。`stage.py` 额外输出 5 张轨道布景图。

```text
blender -b --factory-startup --python-exit-code 1 -P Gungnir/build.py -- all
blender -b --factory-startup --python-exit-code 1 -P Gungnir/stage.py -- render
blender -b --factory-startup --python-exit-code 1 -P Gungnir/flightmesh.py
python Gungnir/schematic.py
python Gungnir/showcase.py
blender -b --factory-startup --python-exit-code 1 -P Gungnir/audit.py
```

`hull.py` 和 `armour.py` 定义舰体，`interiors.py`、`engineering.py`、`deckhouse.py` 定义舱室与构件。`layout.py` 定义甲板、装修区和行走边界。修改家具时一并调整其占用体积。运行 `flightmesh.py` 会更新客户端网格、表面图集和游戏内甲板定义。不要将 `-- quick` 的临时无烘焙网格用于交付。复查命令和实测数据见[性能与画面对照](../docs/gungnir-performance.md)。

## 参考与署名

参考超新星团 SuperNova 的[《星海巨舰冈格尼尔级》](https://www.bilibili.com/video/BV1Gs4y1B7ZS/)。原片署名模型作者为霍伯。本版根据视频可见轮廓重新建模，未获得原作者工程文件。尺寸按星舰模组的运行范围选取，未公开发布。原片和原设计的权利归原作者所有。

可对照 [01:42 上甲板](https://www.bilibili.com/video/BV1Gs4y1B7ZS/?t=102)、[02:08 侧影](https://www.bilibili.com/video/BV1Gs4y1B7ZS/?t=128)、[02:22 舰桥](https://www.bilibili.com/video/BV1Gs4y1B7ZS/?t=142) 和 [02:50 舰艉](https://www.bilibili.com/video/BV1Gs4y1B7ZS/?t=170)。重点保留上下错位的舰艏、贯通槽、外扩平台、成对推进舱和上下阵列。舰桥内部、灯带、炮座、舱门和喷口细节按游戏尺寸重做。
