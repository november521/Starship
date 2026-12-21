# G0.15.3　拆箱与机械动力坐垫

**Alpha.20 在 G0 试验舱和机库修复了拆箱时物品被挪到邻格、转弯时新物品重复旋转和坐垫把玩家带到世界边界外的问题。** 白昼号和冈格尼尔级仍使用旧装修系统。运行时代码为 `527368e`，联机协议为 14。

## 先用三分钟验收

1. 退出游戏，备份世界。移出旧星舰，将 `starship-0.1.0-alpha.20.jar` 放进 `mods`。使用 Minecraft Java 1.21.1、Java 21、NeoForge 21.1.248。多人游戏的客户端与服务端同时升级。坐垫测试另装机械动力 6.0.10。星舰本身无需安装机械动力或 Sable。
2. 用允许命令的创造超平坦新世界，在空旷处执行 `/starship g0 hangar`。也可以把体验包内的 `Starship-Deck-Lab.zip` 解压到实例的 `saves`，确认存在 `saves/Starship-Deck-Lab/level.dat`，打开这个世界就已经在甲板上。请保留已有的同名存档。G0 当前要求 2 级命令权限。
3. 执行 `/starship g0 orbit`。在空地放一个新箱子，装两组钻石、7 颗绿宝石和一把命名的剑。退开两三格，横移时打破箱子。物品应从箱子原位散开，靠近后可以拾取。清点时把地上剩余的算进去。创造模式下不用等箱子本身掉落。
4. 拼一个双箱，两半分别放铁和金。拿铁斧，切到 `/gamemode survival`，只拆有铁的半边。应掉一个箱子和铁，另一半仍能打开，里面的金保留。切回 `/gamemode creative`。
5. 放一个机械动力坐垫，上方留两格净空。空手右键坐下，按 F5 看转弯时的位置。坐着试放箱子、开箱和拆箱，按 Shift 起身。再坐下让同伴拆座，或坐着退出后重进。两种情况下都应该在原舰恢复站立。
6. 可选的转移测试只用测试存档。坐好后先 `/starship g0 stop`，再 `/starship g0 transfer`。整舰移动 4,096 格，到达后玩家仍应坐在原坐垫上。只想试附近的飞行时可以直接停车，用 `/starship g0 leave` 离舰。

## 原版、Sable 与星舰各自做什么

**拆箱的原版逻辑一直都在。** [CabinMining](../src/main/java/dev/starship/cabin/CabinMining.java) 将玩家动作交给 `ServerPlayerGameMode.handleBlockBreakAction`。箱子移除回调由原版调用 `Containers.dropContents`。堆如何拆分、原位的随机偏移和抛出速度由原版产生。星舰沿用同一个物品实体，保留名称和组件，不再额外搬动刚冒出来的物品。

核对 Sable 的源码快照 `b3ce94b`，它在 [addFreshEntity 入口](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/mixin/entity/entity_kicking/ServerLevelMixin.java#L19-L28)判断新实体的空间归属，用 [kickEntity](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/api/entity/EntitySubLevelUtil.java#L53-L76) 转换位置和初速度，并考虑移动空间带来的速度。星舰的 [LooseCargo](../src/main/java/dev/starship/cabin/LooseCargo.java) 在甲板上用局部碰撞，随舰产生的位移由船的位姿提供。物品通过舱口离开时才携带离舰速度。两套实现都保留了原生物品实体。源码对照和同装测试分别回答设计思路与兼容性，未做两套引擎的帧率排名。

| 实测项目 | 旧行为或风险 | Alpha.20 结果 |
| --- | --- | --- |
| 绕飞中打破装满 27 格的箱子 | 箱子移除回调执行时，缓存里还有箱子的碰撞形状。94 堆全部被挪走，最大约 0.955 格 | 这次也随机分成了 94 堆，偏移 0 堆。92 堆钻石的第一步相对初速度和重力推算值，最大误差约 5.3 × 10⁻¹⁵ 格 |
| 数量和组件 | 未复现总量丢失，单看背包容易漏掉甲板上的物品 | 1,362 颗钻石进了背包，238 颗仍在甲板上，合计 1,600。另有 7 颗绿宝石和 1 把保留自定义名称的剑 |
| 机关在船转向后拆掉木桶 | 碰撞更新前第一步偏移 0.718 格。更新碰撞后仍多转了一次，偏移约 0.00075 格 | 压力板触发的测试回调在同一刻拆桶。现在按每个物品实际对应的朝向换算，误差约 7.2 × 10⁻¹⁵ 格 |
| 生存拆双箱 | 只拆一半时须区分两个库存 | 53 块铁锭和 1 个箱子掉落，另一半保留 31 块金锭，铁斧耐久减少 1 |
| 漏斗与潜影盒 | 机器收走和容器自行封装有不同规则 | 漏斗收到 47 个青金石和 1 个木桶。蓝色潜影盒只掉 1 个，17 个下界合金碎片仍在原槽位 |
| 放置被取消 | 客户端预判方块消失后可能留下箱子方块实体 | [CabinColumn](../src/main/java/dev/starship/cabin/CabinColumn.java) 让临时实体与预测一同结束。服务端连续两次在不同同步阶段拒绝放置后，均无残留 |

堆数和被角色自动捡走的数量随随机散落与走位改变。验收条件是生成坐标与原版一致、第一步误差小于百万分之一格、物品和组件守恒。每次无需恰好分成 94 堆。

## 坐垫为什么能传到边界外

一块舱内方块需要存放位置，乘客则需要能游戏的世界位置。旧版阻止新坐垫实体在存储区域注册后，机械动力仍尝试让玩家坐到它上面。旧版复测在原版发送骑乘传送前拦下了这次请求，目标实体位置为 `(31,000,009.5, 64, 512,009.5)`。这足以解释玩家被传到边界外的症状。

Sable 把 `create:seat` 放入[保留在子空间的实体列表](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/resources/data/sable/tags/entity_type/retain_in_sub_level.json)，在[骑乘更新和乘客定位](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/mixin/entity/entity_rotations_and_riding/EntityMixin.java#L108-L145)时换算[乘客视点](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/mixinhelpers/entity/entity_riding_sub_level_vehicle/EntityRidingSubLevelVehicleHelper.java#L11-L27)，[下座](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/mixin/entity/entity_rotations_and_riding/LivingEntityMixin.java#L59-L80)也会做坐标换算。

星舰在 [CabinSeat](../src/main/java/dev/starship/cabin/CabinSeat.java) 记录坐垫所属的船和局部格，在实体加入世界前就把座位放到可游玩的坐标。玩家仍然骑乘真正的机械动力座位。机械动力负责坐姿、乘客高度、下座和座位移除。[CreateSeat](../src/main/java/dev/starship/cabin/create/CreateSeat.java) 让座位检查正确的舱内方块。实体未注册、生成被拦截、位于保留区、座位被占用或没有安全起身空间时，拒绝上座。漏斗查找物品时不会额外遍历船员找座位。

[SeatSave](../src/main/java/dev/starship/cabin/create/SeatSave.java) 在玩家存档中排除舰上的临时坐垫实体，避免重登时在世界里再创建一份。**坐着保存后，重新登录会站在原舰座位上方并保留驾驶身份。** 普通地面坐垫仍写入 `RootVehicle`，已核对地面上座、保存和 Shift 下座。

## 验收范围与证据

| 场景 | 检查内容与结果 |
| --- | --- |
| 构建 | 195 项测试通过，失败、错误、跳过均为 0。发行包结构检查核对了可选坐垫适配类。成品 JAR 的四次安装验收均核对了文件摘要 |
| 无机械动力，NeoForge 21.1.248 | 成品 JAR 在独立客户端和专服通过注册及启动检查。使用不同角色打开体验地图，检查物资保留、绕飞、创造飞行和着陆、拆箱的 128 颗钻石。破坏石头时生成 64 片碎片，截图中央 32,400 个像素中有 17,782 个明显变暗 |
| 组合环境，NeoForge 21.1.268 | 同一 JAR 加载机械动力 6.0.10、Sable 2.0.7、航空学 1.3.3、钠 0.8.15、Iris 1.8.14-beta.1、声音物理 1.5.1。核对 128 颗钻石和 64 片碎片，截图中央 17,958 个像素明显变暗。真实右键坐下，客户端和服务端各检查 36 次乘客距离与世界边界，Shift 起身 |
| 独立机库的机械动力 6.0.10 | 红蓝坐垫，绕飞时两端各 60 个位置样本。就座时放置、开箱与拆箱，拆除有人坐的坐垫，下座后再坐，坐着转移 4,096 格，保存后重启。两次分别在坐垫投影前后取消生成，均未越界 |
| 双人本机专服 | 两个客户端，第二名玩家的测试链路对 480 条舱内输入消息施加了 97–157 毫秒延迟。第二人也点击被占的坐垫，只有第一人乘坐，拆座后双方确认起身。双方各观察到 60 个骑乘样本，记录到的座位最大位置误差均为 0。另测同一矿石只掉一颗钻石并只扣一次耐久、双人动作和 13,712 格机库的 980 格改动 |
| 相关回归 | 跨区块双箱内容，原版实体优先级、格挡与放置拒绝，创造开关飞行，穿过移动舱门的物品、货物转移与重启。机械动力置物台、Mekanism 冶金灌注机、AE2 驱动器均用按键完成放置和破坏，未据此推断全部模组库存行为 |

组合环境第一次启动时测试窗口为 1 × 1，截图超时。独立验收程序现会在启动时恢复隐藏的渲染目标，同一 JAR 重跑取得 9 张有效画面。实测未开启光影包。详细复现步骤在[源码场景说明](../verification/README.md)和[独立 JAR 安装检查](../verification/installed/README.md)。完整测试类为 [SpillSmoke](../src/smoke/java/dev/starship/smoke/SpillSmoke.java)、[SeatSmoke](../src/smoke/java/dev/starship/smoke/SeatSmoke.java) 和 [DeckCargo](../verification/installed/src/main/java/probe/DeckCargo.java)。

### 代码取舍与已知边界

- [上一轮清理](g0-15-2-acceptance.md)删除了专门为桶做的射线与使用逻辑、强制关闭创造飞行、自写双击冲刺、手动主副手循环、重复的挖掘完成判定和持续盯箱要求。运行时 Java 删除 329 行、新增 507 行，净增 178 行。
- 本轮从 `e163c93` 到 `527368e`，按相同的三个运行时 Java 目录统计，删 38 行、增 309 行，净增 271 行。新增部分主要是存储坐标和可玩世界之间的座位关联、离座和同步保护。另有 861 行新增测试代码，未打入成品。
- 当前适配机械动力玩家坐垫。起身净空不足会拒绝上座。动物、其他模组载具和旧版已经被传走的角色没有纳入自动处理。联机实测为本机专服模拟延迟。普通生存玩家无权限直接创建或驾驶 G0 试验舰。
- 成品文件为 `starship-0.1.0-alpha.20.jar`，SHA-256 为 `9478fb1420a36e3ffe129422c9a3a2bf0b7181a0d73a44cd8364214847607198`。
