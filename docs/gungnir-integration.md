# 冈格尼尔级接入交接 · Citadel 历史记录

> 下文保留静态接入的初始检查点。当前版本已使用 [Flank 资源](gungnir-flank.md)，两舰的移动空间入口见 [G1 使用说明](g1-gungnir.md)。

## 起点

G0 停在 Alpha.21（`14ac151`，运行时 `df7b6cc`），后续按可复现的缺陷修复。保留[验收步骤](g0-15-4-acceptance.md)。[PR #2](https://github.com/november521/Starship/pull/2) 以 [#1](https://github.com/november521/Starship/pull/1) 的分支为基线。PR #2 实际合入 `codex/g0-moving-space`，与 [#3](https://github.com/november521/Starship/pull/3) 的 G0 基线具有相同的文件树。船模工作从 `codex/gungnir-citadel-integration` 开始，单独审查。

## 模型输入

建模工作区的 `docs/gungnir-model-handoff.md` 指向 `output/Gungnir-Citadel/`。这是已合并 BAY A、推进器和中央装甲的独立副本。上述文件在本机，单独克隆 Git 仓库时还需取得 `Gungnir-Citadel.zip`。保留 Blender 源件及生成脚本，避免重复叠加早期版本。

首批文件按下表相对路径从副本映射到工程。网格和图集成对更新，配置只合并 `deck.3.fixtures`。已对比基线，其他配置行相同。

| 路径 | Citadel 交付文件 SHA-256 |
| --- | --- |
| `src/main/resources/assets/starship/models/gungnir.bin.gz` | `9f1b5cf895d325fa97cc80488c73fe7ca5d25a4e24fe3124a675eb3c44149ced` |
| `src/main/resources/assets/starship/textures/entity/gungnir.png` | `7141f01625a6169ac4262c4a8391428e584001a037849043f4b13c5870e723ff` |
| `core/src/main/resources/dev/starship/core/design/gungnir.properties` | `8cec0607abc8b7e7f3f04df730c8d3353d6f1120a1d124873d49cc6ed5d128fd` |

## 分步验收

1. **静态停靠。** 先在原有冈格尼尔级渲染和甲板系统加载三项变更。核对 120 格舰长、四层甲板、GNR3 网格、1024 × 1024 图集。独立验证记录为 31,333 个四边面、1,122 个批次。运行 `.\gradlew.bat build`，重点检查 ShipMeshTest、HullCoverTest、GungnirTest 和 DeckTravelTest。复核 D3 的 31 → 44 个占位、410 格装修容量、机库两侧通行与登坪。检查旧存档与新增占位重合时的处理，防止静默丢失装修。交付独立 JAR 和同机位截图。
2. **接入活动甲板。** 先标记舰体原点、朝向、各层地板高度、舱口和驾驶台。旧舰使用 ShipEntity，G0 使用 CabinEntity。当前 G0 最大试验布局为 31 × 64 × 8，不能直接容纳整艘 120 格舰船。先选 D3 一段验证坐标、碰撞、行走、挖建与停靠后读档，再决定整舰区域划分。保持一个权威船体位姿，避免两套移动重复叠加。
3. **机库动作。** Blender 已演示完整流程。游戏侧仍须联动开门、解锁、降坪、出动、返航和关门，逐段检查净空、载荷及中途读档。未接入控制器前只验收静态停靠。

首批变更可从 `14ac151` 单独恢复上述三个文件。涉及新存档格式前另存测试世界。每一阶段保留可独立验收的构建与结果。
