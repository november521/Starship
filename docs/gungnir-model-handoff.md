# 冈格尼尔级 Gungnir 模型交接报告

**给主对话：部分建模优化已完成并通过独立验证。可以使用中央装甲轻量版作为后续建模基线，并接入 MC 的静态停靠场景。** 当前成果保存在独立副本，尚未合并至正式工程或发布目录。

## 使用哪一版

请以 [Gungnir-Citadel](../output/Gungnir-Citadel/README.md) 为准。它已包含 D3 BAY A 舰腹升降机库、推进器轻量化和本轮中央装甲优化，无需叠加旧版。保留 120 格舰长和四层甲板。

- [完整交付包](../output/Gungnir-Citadel.zip) 包含生成脚本、模型、游戏资源、实拍和检查记录。
- [游戏轻量模型](../output/Gungnir-Citadel/Gungnir/Gungnir-MC.blend) 用于核对 MC 网格。默认相机对准肩甲，切换至 BAY A 演示场景可查看出动和返航。
- [可编辑工艺模型](../output/Gungnir-Citadel/Gungnir/Gungnir.blend) 保留高细节原件。后续结构修改请同步到同目录生成脚本，按[重建说明](../output/Gungnir-Citadel/verification/README.md) 在新目录生成。
- [前后对照与 MC 实拍](../output/Gungnir-Citadel/Citadel.html) 可离线查看。

## 接入主工程

以 `output/Gungnir-Citadel/` 为源目录，按以下相对路径对应主工程。先在集成分支核对差异，保留现有手改模型和并行开发内容。

| 资源 | 接入方式 |
| --- | --- |
| [GNR3 网格](../output/Gungnir-Citadel/src/main/resources/assets/starship/models/gungnir.bin.gz) | 与下方图集成对接入，避免 UV 错位 |
| [1024 × 1024 图集](../output/Gungnir-Citadel/src/main/resources/assets/starship/textures/entity/gungnir.png) | 使用同一副本的贴图 |
| [甲板占位](../output/Gungnir-Citadel/core/src/main/resources/dev/starship/core/design/gungnir.properties) | 与推进器版一致。若主工程仍用旧机库布局，核对并合并 BAY A 占位，保留主线新增配置 |

**运行边界**　MC 已验证停靠状态、舱内通行和登坪。开门、解锁、降坪、起飞、返航及关门的连续动作已在 Blender 和离线巡览演示，尚未接入 MC 运行时控制器。本次没有改动 G0 试验机库、移动引擎、版本号或发布目录。接入当前主线后请再做一次客户端加载与通行复测。

## 验证摘要

- 相对推进器轻量版，中央装甲从 2,361 面降至 1,943 面。计入两侧接缝合并，全舰从 31,753 面降至 31,333 面，共 62,570 个三角面、1,122 个批次。图集尺寸不变，压缩网格和 PNG 合计增加约 56 KiB。
- 独立 MC 客户端完成 83 个机位检查。75 个共同计数机位的提交面数合计下降 1.75%，49 个下降、22 个持平、4 个上升。未测 FPS 增幅。详见[机位对照](../output/Gungnir-Citadel/checks/citadel-client.csv)。
- [Java 检查](../output/Gungnir-Citadel/checks/MC.txt)通过网格读取、410 格装修容量、D3 的 44 个固定占位及满载 858 步行走测试。[离线碰撞复核](../output/Gungnir-Citadel/checks/sweep-grid.json)覆盖 29 段运动，无未解决碰撞。
- [重建核验](../output/Gungnir-Citadel/checks/rebuild.json)通过 34 个文件逐字节比对和两份 Blender 场景签名比对。客户端测试网格与交付网格仅 gzip 系统标记不同，解压后完全一致。
