# G1 舱内人物光照修复方案

适用于冈格尼尔级和白昼号，基于 G5.1b。本文保留修复前的源码诊断和开发计划。实现与实机验收见 [G5.1c 舱内人物光照](g1-crew-lighting.md)。

## 结论

**先让人物与身边的方块使用同一艘船、同一位置的舱内光照。** 现有代码已把玩家移动到正确的绘制位置，人物渲染仍向外部世界查询光照。于是夜晚舱灯亮着，人物却会变暗，白天封闭舱室里的人物又可能像站在露天。光影包会进一步处理法线、遮挡和曝光，实际差异需要同机位对比。

| 渲染对象 | 已核对的取光路径 |
| --- | --- |
| 冈格尼尔级内装 | [HullView](../src/client/java/dev/starship/client/HullView.java#L110) 把方块光托到至少 13、天空光设为 0。内装还单独调整了法线。 |
| 舱内建造 | [静态方块](../src/client/java/dev/starship/client/CabinMeshes.java#L272) 使用局部顶点光。[动态方块](../src/client/java/dev/starship/client/CabinRenderer.java#L97) 使用 `surface.lightAt(cell)`，正常情况下天空光为 0。 |
| 本人和其他乘员 | [CrewProjection](../src/client/java/dev/starship/client/CrewProjection.java#L52) 处理位置、姿势和步态。[BridgePilot](../src/client/java/dev/starship/client/mixin/BridgePilot.java#L28) 处理驾驶坐姿。当前客户端没有将玩家所获的光照换成舱内采样。 |
| 白昼号原始船模 | [舱体部件](../src/client/java/dev/starship/client/CabinRenderer.java#L167) 仍传入整舰光照，[发光条](../src/client/java/dev/starship/client/ShipRenderer.java#L104) 单独全亮。对照测试要在两舰都放置相同的普通方块，避免用灯带当亮度标尺。 |

已核对项目内 NeoForge 21.1.248 和 21.1.268 源码。原版 `LevelRenderer.renderEntity` 与 `GameRenderer.renderItemInHand` 均调用 [EntityRenderDispatcher.getPackedLightCoords](https://mappings.dev/1.21.1/net/minecraft/client/renderer/entity/EntityRenderDispatcher.html)，再由 [EntityRenderer](https://mappings.dev/1.21.1/net/minecraft/client/renderer/entity/EntityRenderer.html) 在实体取光点查询世界方块光和天空光。本地 Iris 1.8.14-beta.1 的 `HandRenderer` 透明和不透明两遍也都走该入口。BSL v10.1.1 + Clrwl 1.0.5 的人物、手部着色器均读取光照贴图，但后续着色不同。

## 参考实现与取舍

- [Sable 的实体取光](https://github.com/ryanhcode/sable/blob/b3ce94b20b614822a255e13ee44aff9ff39cb699/common/src/main/java/dev/ryanhcode/sable/mixin/entity/entity_rendering/EntityRendererMixin.java#L38-L113) 依据渲染姿态把实体取光点反变换到子空间，补足方块光并限制天空光。已同项目内 Sable 2.0.7 核对。星舰客户端有现成乘员表，直接按人查船，可以省掉邻舰搜索和逐列查找。
- [VS2 的实体绘制变换](https://github.com/ValkyrienSkies/Valkyrien-Skies-2/blob/1de3cc3c1d26caaafaf7fb9654d68be812d46213/common/src/main/kotlin/org/valkyrienskies/mod/common/entity/handling/AbstractShipyardEntityHandler.kt#L30-L48) 使用渲染时的舰体变换。这里借鉴它的坐标一致性，保留现有玩家投影。
- [Create 的虚拟渲染世界](https://github.com/Creators-of-Create/Create/blob/c09e7a396d1a979ccd8637fd85551fa54132c33a/src/main/java/com/simibubi/create/foundation/virtualWorld/VirtualRenderWorld.java#L107-L134) 分别处理内外光照。星舰封闭舱室已有自己的天空光规则，直接取内外天空光的较大值会重新引入露天效果。

## 最短实施顺序

1. **先留一组对照。** 固定皮肤、机位和舱内位置，拍摄正午与午夜的第三人称、第一人称手臂及另一位玩家。仅在测试环境记录玩家、舰号、局部格、原版光照、舱内光照和最终光照。先测空舱，再放普通方块和灯。
2. **在客户端接一次取光。** 新增 `client/CrewLight.java` 与 `client/mixin/CrewLightMixin.java`，在 [客户端混入配置](../src/main/resources/starship.client.mixins.json) 注册。用 `@ModifyReturnValue` 调整调度器 `getPackedLightCoords` 的返回值，保留原版与 Sable 的上游计算。只处理当前客户端世界中的 G1 玩家。对被绘制的人调用 [CabinEntity.current(player)](../src/main/java/dev/starship/cabin/CabinEntity.java#L561)，本地与远端均按各自的船取光。非玩家、离舰、换维度、乘员状态失效及无有效采样时原值透传。
3. **取对格子。** 用玩家的 `getLightProbePosition(partialTick)` 与同一帧 [CabinClient.renderPose](../src/client/java/dev/starship/client/CabinClient.java#L242) 做逆变换。高空巡航使用当前绘制舰体的坐标，避开导航航点、相机、存储区和 Blender 原点。沿用 [舱内网格](../src/main/java/dev/starship/cabin/CabinFooting.java#L28) 的 `floor(x + 0.5), floor(y), floor(z)`。电梯换层和跃迁后丢弃旧帧采样，第一版无需跨帧缓存。
4. **按舱内规则合成。** 封闭舱内用 [CabinSurface.lightAt](../src/main/java/dev/starship/cabin/CabinSurface.java#L84) 作为方块光来源，天空光为 0。保留玩家着火时的 15 级方块光及独立发光层。保留皮肤法线、盔甲、披风、手持物、投影和驾驶时隐藏双手的现有行为。空舱的光场目前在首次编辑时才建立，未建立时 `lightAt` 可返回 13。若实测第一块普通方块引起人物变亮，将预设灯初始化移至客户端舱室重建阶段，避免在绘制回调中传播光照。
5. **按实测收尾。** 优先核对人物、手臂和相邻方块的输入光照。若输入正确但仍显暗，再单独比较光影开关、法线和曝光。若仅白昼号内壁偏色，单独检查内装分组。保留原版玩家绘制，避免全亮、二次绘制、修改世界光照、改模型或新增网络同步。

## 验收标准

| 场景 | 通过条件 |
| --- | --- |
| 封闭舱正午、午夜、雨天 | 同一静止角色在相同局部位置的取光与舱内一致。普通状态下方块光至少 13，天空光 0。保留人物明暗层次。 |
| 视角与装备 | 本人 F5、另一客户端观察、第一人称主副手均生效。盔甲、手持物跟随，驾驶员仍呈坐姿且驾驶时双手保持隐藏。 |
| 走动及动态光源 | 两舰空舱、首次放置、贴近强光源、拆灯、蹲伏、跨负坐标和换层均无异常闪黑。用实际局部光值检查变化，避开 13 级下限掩盖弱光的情况。 |
| 舰内外隔离 | 同屏两船、岸上观察者、舰外玩家分别取光。离舰后第一次有效世界绘制恢复原版光照，无亮度残留。 |
| 航行及兼容 | 停泊、转向、256 m/s、跃迁、读档，分别用原版渲染、Iris + BSL、叠加 DH、与 Sable 共装复测。无重复人影、漏光或混入冲突。 |
| 性能与范围 | 每次只查当前玩家的所属船和局部光场。无逐帧全舰扫描、区块加载、额外绘制或网络包。相同多人机位对比改动前后帧耗时中位数与 P95。 |

交付时附上同机位的日夜对比、双客户端录像和两路光照采样记录。首轮仅涉及客户端玩家渲染，沿用协议 22。
