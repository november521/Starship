# 参与 Starship 开发

欢迎提交复现步骤、测试用例、模型修正和功能改进。首次参与可以从修复一个可复现的问题开始。涉及存档格式、网络协议或操作方式的改动，建议先在 Issue 中说明场景和兼容方案。

## 本地准备

1. 安装 JDK 21，克隆仓库，在根目录运行 `./gradlew build`。Windows PowerShell 使用 `.\gradlew.bat`。
2. 从默认分支创建工作分支。保持一个拉取请求解决一个独立问题。
3. 查看[架构与开发约定](docs/architecture.md)。常规飞行、舱内与乘员规则放入 `core`，高速航行规则放入 `cruise`，移动空间的坐标变换放入 `moving-space`。Minecraft 世界访问放在游戏接入层，客户端类放进 `src/client`。
4. 修改后补充回归用例，运行下表中的检查。在拉取请求中说明复现步骤、改变的行为和验证结果。

| 改动 | 验证 |
| --- | --- |
| 所有改动 | `./gradlew build --warning-mode fail` |
| 飞行、巡航、移动空间、舱内、权限 | 先运行 `./gradlew checkFlight`，再用 `./gradlew -Psmoke runClient` 复测真实客户端 |
| 存档、协议 | 增加旧版样本、新旧互读或明确拒绝场景的测试，说明升级影响 |
| 模型、渲染 | 按[模型说明](Daylight/README.md)重新烘焙，附上实机截图并核对舱门、过道与外壳边界 |

## G1 开发入口

- 新的可行走舰船功能从 [CabinEntity](src/main/java/dev/starship/cabin/CabinEntity.java) 和 [CabinPlan](src/main/java/dev/starship/cabin/CabinPlan.java) 查起。旧版 `ShipEntity` 仍负责 `/starship spawn`。两条路径的权限、协议和存档分开维护。
- 移动空间与巡航模块的生产依赖只允许 JDK 和 `core.geometry`。Minecraft 世界访问留在游戏接入层。跨端接口变动需同时检查客户端命中预测、服务端校验、编解码与 Mixin 清单。
- 在隔离世界用 `./gradlew -Psmoke -Pg0=g1 runClient` 测试，随后复用该目录执行 `-Pg0=g1-reload`。白昼号对应 `g1-daylight` 与 `g1-daylight-reload`。涉及巡航、光影或联机时，分别参阅[高空实测](docs/cruise-visuals.md)与[人物光照验收](docs/g1-crew-lighting.md)。
- `output/` 用于本地生成结果。保留独立源工程和校验记录，提交时按[Flank 说明](docs/gungnir-flank.md)配套核对网格、贴图、碰撞和甲板定义。

## 提交前检查

- 保持 UTF-8 与项目的 `.editorconfig` 约定。新增界面文案时同时更新中英文语言文件。
- 不提交存档、构建缓存、私人路径、访问令牌、游戏本体或没有再分发权限的资源。
- 怀疑存在可被利用的安全问题时，请参阅[安全问题报告说明](SECURITY.md)。
- 提交原创贡献前，请确认你有权按本项目的 [MIT 许可证](LICENSE) 提供这些内容。
