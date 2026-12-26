# G0.15.4　通用实体第一阶段

**Alpha.21 让 G0 机库里的普通活动实体随舰移动。** 可以用刷怪蛋生成动物，放置盔甲架，在转弯时让地面生物绕过障碍，朝舱内方块扔雪球。白昼号和冈格尼尔级仍使用旧装修系统。运行时代码为 `df7b6cc`，原有 G0.16 巨构对照计划保留。

## 用几分钟验收

1. 备份测试存档，退出游戏。使用 Minecraft Java 1.21.1、Java 21 和 NeoForge 21.1.248。移出旧版星舰，将 `starship-0.1.0-alpha.21.jar` 放进 `mods`。G0 协议升至 15，联机双方同时更新。星舰可以独立运行。
2. 在允许命令的创造超平坦世界，找空地执行 `/starship g0 hangar`。G0 需要 2 级命令权限。也可以直接进验收包里的甲板地图。把内层 `Starship-Deck-Lab.zip` 解压到游戏实例的 `saves`，确认存在 `saves/Starship-Deck-Lab/level.dat`，保留已有同名存档。
3. 在一块颜色醒目的地板上放盔甲架。旁边用刷怪蛋放一只猪，给它起名。砌一道宽 3 格、高 2 格的实心墙，留出两侧的路。
4. 执行 `/starship g0 orbit`。盔甲架应留在标记上。手持胡萝卜尝试引猪绕墙，观察它能否自由走动。对准墙扔雪球，雪球应在墙面消失。手测时动物还会受原版兴趣和距离影响，自动测试直接向原版导航器指定目标。
5. 用 `/starship g0 stop` 停车。在测试存档中执行 `/starship g0 transfer`，等 4,096 格转移完成，再保存退出、重开世界、再次绕行。核对动物名字、数量和盔甲架落点。该命令用于测试整舰转移。
6. 试生存扣数时，每种物品各拿两个，切到生存再放。一次成功操作应消耗一个刷怪蛋或盔甲架。展示框暂不支持，尝试放置应保留两个。切回创造模式后才可驾驶。

## 一头牛怎样跟着船走

牛在原版世界里只有一个实体。它的 UUID、装备、生命值、AI 和存档都由游戏维护。船额外记录它站在甲板的哪一点。整船转向时把这一点换算成新的世界位置，牛自己走动时再更新它相对甲板的位置。这样牛能在甲板上自由行走。

找路时，原版导航器需要看到甲板和那堵墙。我们将起点、目标和碰撞盒换算成船上方块所在的坐标，让原版计算可走节点和路径。下一步移动之前，再把当前节点换算到世界。船转弯本身不会改变墙在甲板上的位置，已有路径可以继续用。

| 机制 | 原版负责 | 星舰负责 |
| --- | --- | --- |
| 生成、离开、存档 | 实体注册、更新、状态保存、销毁 | [归属管理](../src/main/java/dev/starship/cabin/DeckResidents.java)和[舱口判定](../src/main/java/dev/starship/cabin/DockIndex.java)。从方块地址生成时，在注册前换算成可玩世界的位置 |
| 走路与碰撞 | 实体移动、形状碰撞、跨步、脚下方块回调 | [碰撞入口](../src/main/java/dev/starship/cabin/mixin/ResidentMotion.java)换算方向和包围盒，在甲板方向上扣除被墙挡住的速度 |
| 地面导航 | 原版路径搜索、移动控制、卡住检测 | [目标](../src/main/java/dev/starship/cabin/mixin/DeckGoal.java)、[起点与身体净空](../src/main/java/dev/starship/cabin/mixin/DeckNodes.java)、[路径跟随](../src/main/java/dev/starship/cabin/mixin/DeckNavigation.java)共用同一套坐标 |
| 投掷命中 | 原版方块形状、射线、命中事件与实体后续行为 | [实体射线](../src/main/java/dev/starship/cabin/mixin/DeckRays.java)保留真实方块地址，把命中点换回世界坐标 |
| 显示 | 原版生成、销毁、动画、装备与跟踪 | [位置校正](../src/main/java/dev/starship/cabin/CargoView.java)按船、转移代数、实体 ID 和 UUID 匹配，防止旧船或旧实体的数据串到新对象 |

初次退出重进时，盔甲架掉到了地面。检查区块文件发现，实体仍在，船上的位置记录已经清空。原因是停止追踪可能先于区块存盘。现在卸载时先保留 UUID 与局部坐标，再释放内存中的实体引用。重载只尝试认领同一世界、UUID 相同且接近预期位置的原实体，找不到就放弃，不会凭空复制一只。待恢复的记录最多等待 100 个船体刻，等待期间禁止发起转移。

## 参考 Sable 的位置

阅读的是 Sable 源码提交 `b3ce94b`。参考了[实体位置转换](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/api/entity/EntitySubLevelUtil.java)、[碰撞入口](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/mixin/entity/entity_sublevel_collision/EntityMixin.java)、[地面节点](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/mixin/entity/entity_pathfinding/WalkNodeEvaluatorMixin.java)、[导航](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/mixin/entity/entity_pathfinding/PathNavigationMixin.java)和[实体命中距离](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/mixin/entity/entity_interaction/ProjectileUtilMixin.java)。共同思路是让普通实体保留原版生命周期，在接触移动空间时转换坐标。星舰的实现利用舰体保持直立、只绕竖轴转向这一约束，沿用自己的整数方块区和原版碰撞求解。运行时无需 Sable。

新增移动逻辑按几何特征和原版行为入口工作，生产代码没有猪、牛、羊、盔甲架或雪球的分支。测试代码会显式选择这些样本。玩家、掉落物与经验球、机械动力坐垫仍沿用各自已有的稳定路径，共享查询与部分同步能力。

## 巨构开销

- 出生和从外部进入时，只查实体所在世界区块覆盖的舰船。局部查询通过[分层空间索引](../moving-space/src/main/java/dev/starship/space/cabin/BodyIndex.java)缩小范围。每个实体只进入一个尺寸层的一个格子。大型实体不会迫使全部小实体扩大搜索范围。
- [索引测试](../moving-space/src/test/java/dev/starship/space/cabin/BodyIndexTest.java)摆了 65,536 个普通包围盒和 1 个百格宽的大包围盒。指定小范围查询检查了 5 个候选，找到 2 个相交对象。另有 8,192 个随机包围盒和 200 次查询，与逐个比较的结果一致。此项只测索引。
- 舰体运动时仍要逐个更新已绑定实体的世界位置，成本随实体数增加。相对位置和尺寸没变就沿用索引。静止时跳过整船搬移。仅有实体增删时才重建遍历数组。正常随舰时每轴相对变化不超过 1/4096 格就省略位置增量，初次跟踪和整舰转移另发坐标。
- [机库测试](../src/smoke/java/dev/starship/smoke/CrowdSmoke.java)使用 31 × 64 × 8 的试验空间，填入 13,712 个方块，放置 96 只动物和 32 个盔甲架。关闭 AI 的纯随舰阶段，140 次采样分别核对所有实体位置和一处局部查询，额外索引更新 0 次，相对位置增量 0 条。原版网络同步、实体更新和渲染仍有成本。

### 集成服务器短测

两轮都在同一台电脑上以新世界运行，每个阶段取 120 个服务器刻，从 NeoForge 的刻开始事件计到刻结束事件。第二阶段打开 96 只动物的 AI，给它们分配第一条路线，预热约 40 刻后再采样。盔甲架始终有 32 个。单位为毫秒。

| 构建 | 纯随舰中位数 | 纯随舰 P95 | 开启 AI 中位数 | 开启 AI P95 |
| --- | ---: | ---: | ---: | ---: |
| 开发中首测 | 4.26 | 12.19 | 4.45 | 11.36 |
| 最终候选版 | 6.04 | 16.20 | 5.33 | 13.31 |

P95 表示 95% 的样本耗时不超过这个值。最终复测期间本机也在跑独立安装检查。两阶段先后执行，预热和后台负载不同。数据包含世界的其他工作，不能用两列相减来估计单个动物的成本，也不能据此推断开启 AI 能提速。开启 AI 后有 984 条额外位置记录，128 个实体全部留在机库。此次目标是核对归属、位置和额外工作量，持续多人吞吐量与对照跑分仍待验证。

## 是否通过

| 项目 | 验收结果 |
| --- | --- |
| 构建 | 198 项自动化测试通过，无失败、错误或跳过。独立客户端与专服都从指定 JAR 加载成功 |
| [生存与寻路](../src/smoke/java/dev/starship/smoke/ResidentSmoke.java) | 展示框、刷怪蛋、盔甲架从各 2 个变成 2、1、1。牛用原版导航生成 10 个节点，绕开两格高的墙，侧移约 2 格，最近距指定点 1.24 格。雪球命中预期的墙格且仅触发一次撞击 |
| 随舰与重开 | 转弯时连续 90 次核对服务端与客户端的盔甲架位置。整舰转移 4,096 格并关闭游戏，重开后猪与盔甲架的 UUID 保留，猪的名字与两者落脚高度正确。整个过程未在方块地址注册第二份实体 |
| [进出舱口](../src/smoke/java/dev/starship/smoke/PassageSmoke.java) | 舰首朝向 37°，从外部发出的雪球能进入并飞出。盔甲架踩下石质压力板，移至船外后解除归属，压力板弹起。移除试验舱后没有残留专用区块 |
| [独立安装](../verification/installed/src/main/java/probe/DeckResidentsCheck.java) | 纯星舰用 NeoForge 21.1.248，混装用 21.1.268。两者均通过绵羊的真实生成、地面寻路、局部查询、移除和清理。两次都核对了破坏产生的 64 片碎片、创造飞行与 128 颗钻石的掉落总数 |
| 混装环境 | Sable 2.0.7、Create 6.0.10、Create Aeronautics 1.3.3、Sodium、Iris 和 Sound Physics。机械动力坐垫转弯采样 36 次，Shift 起身成功。未启用光影包 |
| 拆箱守恒 | 创造拆箱后，1,600 颗钻石中拾取 1,239 颗，舰内剩 361 颗。7 颗绿宝石和命名剑仍在。生存双箱保留另一半的 31 个金锭，斧头损耗一次，漏斗和潜影盒检查通过 |
| 掉落物与经验 | 移动舱门内外抛物、7 点经验、半砖支撑与下落、带货转移通过。冷启动后核对两份舰内货物和一份地面物品的原 UUID |

复现命令见[场景测试](../verification/README.md)与[成品安装](../verification/installed/README.md)。成品 JAR 的 SHA-256 为 `69cce1762747f9e41e2757b7a12d88ffeb6e45eb55fa1743fd7621a47e235795`。

## 尚未覆盖的行为

- 画和物品展示框需要持续附着在特定面上。当前拒绝固定挂件的放置，保留原物品。骑乘链、载具、矿车轨道和自定义坐骑上下车还需专门验证共用的父子关系。
- 现有导航适配面向地面移动。游泳、飞行、跨舱口自动寻路、远程目标选择和动态改路未全面验证。舱口测试覆盖穿过开口的投掷物。
- 雪球命中通过，长时间插在墙内的箭、爆炸破坏、下落方块重新落地、绕过原版移动入口的模组实体仍有独立风险。请勿在珍贵存档中直接试爆。
- 移动空间当前只支持直立刚性舰体。未做全轴旋转、长时间多人拥挤、启用光影包或同场景 Sable 性能对照。下一步优先验证载具父子关系与跨舱口连续运动，再逐步解决固定附着和方块回写。
