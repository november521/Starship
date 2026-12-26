# 冈格尼尔 Flank 模型基线

当前 G1 与旧舰绘制共用 120 格、四层甲板的 Flank 网格。D3 BAY A 按固定停靠处理。常规游戏构建直接读取仓库资源，安装或运行无需 Blender、外部模型压缩包或另装资源包。

## 必须配套的文件

| 文件 | SHA-256 |
| --- | --- |
| [GNR3 网格](../src/main/resources/assets/starship/models/gungnir.bin.gz) | `4ac8cfad283e303398ebd691bc6984c5150a16a6e2e5550772f09859bb8b0e20` |
| [1024 × 1024 图集](../src/main/resources/assets/starship/textures/entity/gungnir.png) | `763185e126234c21092b63e62b1e5c86c34e5c4ea260b4316b68091cea649da4` |
| [外壳碰撞](../src/main/resources/dev/starship/cabin/gungnir.skin.gz) | `5209755533f4d9e647162dc6f614e09dfdbdbd6640ae1d23ca92f440a98c906f` |
| [甲板定义](../core/src/main/resources/dev/starship/core/design/gungnir.properties) | `8cec0607abc8b7e7f3f04df730c8d3353d6f1120a1d124873d49cc6ed5d128fd` |

SHA-256 按文件原始字节计算。游戏网格有 30,123 个面、60,152 个有效三角形。碰撞文件以 `G1S1` 开头，包含压缩网格的 SHA-256 和 20,211 个碰撞盒。替换网格后即使外形不变，也要核对图集和重建外壳。只更换图集时同样检查 UV 是否匹配。

## 维护与复测

1. 在独立工作目录核对模型来源和本地修改。比较甲板定义，检查 D3 门洞、支架和小艇。保留原有存档的坐标、甲板编号和 D4 原点迁移。
2. 用带 NumPy 的 Python 运行 `python tools/bake_gungnir_skin.py`。脚本读取当前压缩网格，直接重写该工作目录内的碰撞文件。不同 Python 或压缩库可能产生不同 gzip 封装，复核时同时比较解压后的头部和碰撞数据。
3. 运行 `./gradlew build --warning-mode fail`，检查 `ShipMeshTest`、`GungnirDeckTest`、`GungnirRoofTest`、`GungnirUpgradeTest` 和 `EngineeringSightTest`。随后按[双端登舰与移动测试](g1-gungnir.md)复核入口、驾驶椅、光照、舱内建造和读档，并按[天气测试](g1-weather.md)检查遮雨与阴影。
4. [HullSight](../src/client/java/dev/starship/client/HullSight.java) 的 `FIXED_TENDER` 为 `true`，只适用于小艇固定停放。加入离舰、移位或升降功能前，先禁用小艇遮挡或按每艘舰的停靠状态判断，同时复核碰撞、雨线和两侧通道。Blender 的出动返航演示尚无对应的 MC 动态控制器。

## 归档来源

原始建模工程、验证页面和独立试验输出保存在仓库外。下表用于辨认交接版本。新一轮开发应先比较实际差异，避免从旧归档整目录覆盖已修改的代码。

| 归档 | SHA-256 |
| --- | --- |
| `Gungnir-Flank-MC.zip`，游戏资源三件套 | `e8fee9edc38f3f1291f7eec5163023e0c2fd378fb501ab0f2dbb884e97098f74` |
| `Gungnir-Flank-D3.zip`，`review/HullSight.java` | `44f38a27183747d8fa8c8f1b4bb5b36dc3dda07ba61abca33abe9b4ed0538093` |
| `Gungnir-Flank.zip`，完整工程和验证记录 | `7e9ebbfdae8cfc9bb344ef3179bf401b26a78e1f80d5b9fe8fc37652807c2c82` |

早期 Citadel 的[交接记录](gungnir-model-handoff.md)和[分步接入记录](gungnir-integration.md)用于追溯历史。新开发优先参考本页和[当前架构](architecture.md)。
