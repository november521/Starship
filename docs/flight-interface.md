# 星舰驾驶与导航界面

适用版本为 Minecraft Java 1.21.1、NeoForge 21.1 和 Java 21。这一版用 `0.1.0-alpha.33-glass.dev` 标识开发包，保留移动空间协议 22。客户端和服务端仍应使用同一构建。白昼号与冈格尼尔级共用操作方式。

## 三个入口

| 入口 | 主要信息 | 操作 |
| --- | --- | --- |
| 驾驶仪表 | 左侧环形航速表，中间为舰首方向，右侧为世界高度和垂直速度 | 携带星舰驾驶钥匙，右键驾驶椅。手动驾驶时显示实际绑定键，航行时换成当前阶段、剩余距离和中止提示 |
| V 舰内面板 | 舰体投影、角色、航向、舱内相对位置、甲板和按键 | 驾驶员可发起航程，乘员可在允许中止的阶段按 B 或点中止航程。点离舰直接离开，高空会自由下落 |
| G 星舰导航 | 当前世界坐标、目标预览、方位、速度与自动巡航 | 可选择沿舰艏、输入坐标或私人航点。填写目标不会起飞，需另点启动巡航或确认跃迁 |

### 从舰内位置到航线

- **看本舰**　V 打开舰船页。上方是当前舰型的固定投影，下方的俯视图舰首朝右，琥珀色光点随玩家移动。图中显示舰体轮廓、所在甲板的固定通道与设施，玩家放置的方块不会出现在图中。
- **选目标**　驾驶员可点左侧的航向、坐标或航点图标进入对应编辑页。航向页沿舰首方向规划，可直接选择 1,024、4,096 或 16,384 格。坐标页填写世界 X、Z。航点页使用当前玩家的记录。巡航途中打开导航，飞船会先结束当前巡航并悬停。
- **读方位**　方位盘始终正北朝上，白箭头显示当前舰首。虚线和琥珀色光点显示目标方向，越界目标标为红色。光点在固定半径上，距离见右侧读数。方位盘不检测航路障碍。
- **返回**　从导航页点舰船图标，可以查看甲板和按键，再切回原页继续编辑。按 Esc 或点右上角的关闭按钮会退出整个界面。V 也可以收起舰船页。游戏时间持续推进。

**速度与离座。** 点选 32、64 或 256 m/s 设定巡航上限。256 档在支持的世界自动爬升，跃迁保留出发高度与舰艏朝向。自动巡航默认关闭，开启后可以在巡航中离座走动。按 R 仍然沿用原来的持续巡航规则。详见[导航与航点](g5-navigation.md)和[高空巡航](g51-high-cruise.md)。

**航点。** 用左右箭头切换记录，存当前位置、改名和删除各自独立。首次按删除后有 3 秒确认时间。更换目标、修改名称或收到新的航点列表会取消确认。在同一驾驶会话和同一条待规划航线中，换页与调整 GUI 缩放会保留距离、坐标、速度或自动巡航设置。关闭整个界面会结束这次编辑。

**显示。** 青色用于巡航和已选项，紫色表示跃迁，琥珀色用于离舰、删除和异常。当前页由实心图标和亮边标记，自动巡航同时显示文字和开关位置。驾驶 HUD 遵循 F1，打开菜单后让出视野。窄屏收起辅助图，V 面板把航行状态移到标题栏，保留甲板名。G 导航把方位角移到距离旁边。这里的尺寸均为 Minecraft 缩放后的 GUI 尺寸。

## 在项目里扩展

界面使用原版 GUI 管线。文字沿用游戏字体，仪表数字、航向缩写与图标来自模组内的图集。公共控件位于 [client/ui](../src/client/java/dev/starship/client/ui)，无独立着色器、额外资源包或服务端渲染依赖。

| 需求 | 入口与约定 |
| --- | --- |
| 调整主题或控件 | `Console` 提供颜色、图形批次和有宽度限制的文字。连续图元共用 GUI 缓冲。文字前自动提交，纯图形段结束时调用 `flush()`。按钮使用 `ConsoleButton.Kind`，输入框使用 `ConsoleField`，保留原版聚焦、旁白和点击逻辑 |
| 增加页面或内容区 | `ConsoleLayout.fit` 从窗口推导标题、辅助图、主体、提示和动作区。用 `Rect.column` 平分控件，绘制和命中共用同一矩形。宽度不足时辅助图可以省略，关键数据始终放在主体 |
| 新增导航输入 | 在 [BridgeScreen.Page](../src/client/java/dev/starship/client/BridgeScreen.java) 注册稳定 ID、图标和目标类型，在 [NavigationScreen](../src/client/java/dev/starship/client/NavigationScreen.java) 增加对应控件、说明和目标解析。能转成已有坐标类型的输入可复用 `RoutePreview`。若要新增协议类型，还要处理服务端校验与兼容 |
| 新增船型或角色提示 | [CabinPanel](../src/client/java/dev/starship/client/CabinPanel.java) 的 `instructions()` 返回按身份选择的说明行。为新船型在 `HullPlot` 中接入其俯视坐标、外壳与甲板数据。普通试验舱继续使用 G0 操作集 |
| 新增驾驶读数或按键 | [GungnirHud](../src/client/java/dev/starship/client/GungnirHud.java) 读取当前舰船同步状态，`FlightStrip` 布局绘制。新增快捷键用 `KeyLegend.Binding` 绑定真实 KeyMapping 和本地化标签，键位、修饰键、字体或语言变化后重新测宽 |

### 布局约定

- 窗口以缩放后的 GUI 像素计算。320 × 240 时保留完整输入区和底部操作，界面最大为 538 × 280。四个页面共享一条 36 或 46 像素宽的侧栏，辅助图区至少需要 93 像素，主区至少保留 227 像素。调整侧栏前可在 `ConsoleLayoutTest` 里检查宽度分界。
- 导航页共用一个草稿。输入区可以按目标类型变化，预览、速度、自动巡航和确认按钮的位置保持不变。需要追加目的地来源时，先把目标转换成可复用的坐标或航点，再接入服务端已有的校验。
- 手动驾驶时快捷键按实际字宽排列，长键名与动作成对换行，最多两行。航行时同一位置改为航程信息。靠近驾驶椅、升降台和离舰口时，当前能做的操作显示在准星下方。
- 舰内图只读取本地舰体轮廓和固定甲板信息。打开面板或改变尺寸时构建轮廓，后续绘制复用横向色段。导航方位图和按键说明无需额外发送网络消息。

提交按钮使用稳定的控件 ID。不要把本地化文案或某一分辨率下的坐标当作 ID。航行确认前重新检查驾驶席、会话、转移次数、航程编号和输入范围。服务端继续决定飞行、航点归属和实际落点。新增文案需同步维护中文与英文语言文件。

### 重新生成图集

[BridgeArt](../tools/console/BridgeArt.java) 用 JDK 自带的 Java2D 生成通用面板、刻度与光晕。[Symbols](../tools/console/Symbols.java) 绘制图标与仪表字形，其槽位和 `Glyph`、`Console.DIGITS` 一一对应。[ModelProjection](../tools/console/ModelProjection.java) 读取两艘舰的游戏网格，按三角形深度、法线和材质亮度预先生成投影。资源文件已随模组打包，正常构建无需执行以下命令。改动舰模、图标或图集时在项目根目录运行。

```powershell
New-Item -ItemType Directory -Force -Path build/console-art | Out-Null
javac -encoding UTF-8 -d build/console-art @((Get-ChildItem tools/console/*.java -File).FullName)
java '-Djava.awt.headless=true' -cp build/console-art BridgeArt
```

生成的 `assets/starship/textures/gui/console.png` 为 1024 × 1024 RGBA 图集。控件和文字分别使用图集和游戏字体。可着色图形走原版 `position_tex_color`，低透明度的光晕和舰体投影走 `position_tex`，避免前者的 0.1 透明度裁切。游戏运行时无需为投影再画一次舰体。更新图集后，用 `ConsoleArtTest` 检查 JAR 中两艘船的投影边缘、图标、仪表字形与光晕的低透明度过渡。

## 复测方法

在项目根目录使用 PowerShell。运行客户端测试时，Gradle 在构建目录下使用专用测试世界。切勿把测试目录指向个人实例。

```powershell
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' build
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke -Pg0=g5-ui-gungnir runClient
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke -Pg0=g5-ui-small runClient
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke -Pg0=g5-ui runClient
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke -Pg0=g5-range-gungnir runClient
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke -Pg0=g5 runClient
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke -Pg0=g5-reload runClient
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke -Pg0=panel runClient
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke -Pg0=g51-gungnir-drop runClient
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke -Pg0=g51-gungnir-drop-well runClient
.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke runClient
```

- `g5-ui-gungnir` 验证中文冈格尼尔级。`g5-ui-small` 在 960×720 窗口以 3 倍 GUI 缩放验证紧凑布局。`g5-ui` 验证英文白昼号。每个场景保存 15 张实机截图，检查角色权限、按钮边界、切回舰船页后的输入保留、缩放、航点删除确认、自动巡航、面板急停、改绑和 F1 隐藏。
- `g5-range-gungnir` 覆盖百万格斜向往返、128 格最短跃迁、8 格最短巡航和越界拒绝。读档场景需紧接 `g5` 执行。
- `g51-gungnir-drop` 验证巡航中的离舰按钮。`g51-gungnir-drop-well` 从驾驶席离座，逐层使用升降台，到 D4 玻璃井离舰。无 `-Pg0` 的 `runClient` 测试原有两艘实体舰、四层升降与旧式巡航仪表。
- 光影组合测试需先在独立的 `smoke-g51-gungnir-turn-dh-iris` 目录准备 Iris、Sodium、Distant Horizons 与光影包，使用 `.\gradlew.bat '-Pmod_version=0.1.0-alpha.33-glass.dev' -Psmoke -Pg0=g51-gungnir-turn-dh-iris '-Pneo_version=21.1.268' runClient`。案例会先填好坐标和速度，切到舰船页再返回坐标页，随后由冈格尼尔级自动转向并飞行 6,144 格。截图 `high-overview.png`、`high-plan.png` 和 `high-exterior.png` 分别对应舰船页、坐标页和高速巡航。
