# Boom

一个 Minecraft Fabric 模组：**除了玩家以外的所有实体都像苦力怕一样**——当生存/冒险模式玩家靠近时，实体开始点燃、闪烁发白并膨胀，并在引信结束后爆炸。

- 目标版本：Minecraft **26.4**（Mojang 官方映射）
- 加载器：Fabric Loader 0.20.1
- 依赖：Fabric API 0.169.3+26.4、Java 25
- 环境：客户端 + 服务端（`environment: "*"`）

## 功能

- 所有非玩家实体（生物、掉落物、矿车、盔甲架等）在玩家靠近时像苦力怕一样被点燃、闪烁并发白；**掉落物 `ItemEntity` 默认不参与**，需要配置 `explodeDroppedItems = true` 才会点燃和自爆；关闭时完全忽略，不点燃、不闪烁、不发声、不爆炸。
- 实体点燃时服务端只播放一次苦力怕点燃音效（`Entity.CREEPER_PRIMED`），不修改实体的移动逻辑、AI 目标、速度、位置、碰撞箱或缩放。
- 引信结束时在实体位置产生爆炸，是否破坏方块由配置决定（仍受原版 `mobGriefing` 游戏规则约束）：
  - 对**可以因受到伤害而消失**的实体（生物、盔甲架、矿车/船、展示框/画、末影水晶、经验球、开启开关后的掉落物等），改为承受相当于位于本次苦力怕式爆炸中心处的原版伤害（跟随 `explosionPower` 计算），走正常受伤/死亡流程，因此生物会正常掉落战利品，末影龙会正常进入死亡动画并触发 Boss 结算，不再被直接删除。
  - 对**不会因受到伤害消失**的实体（箭、其他弹射物、TNT、区域效果云、标记实体等，以及免疫该伤害的实体），维持直接 `discard()` 移除，避免无限自爆。
  - 可受伤实体若本次伤害后仍存活，会保留并重置引信，之后可再次点燃（例如末影龙需要多次爆炸才会死亡）；死亡动画中的实体（包括末影龙的 `DYING` 阶段）不会再次点燃。
- 客户端在本地独立推算引信（**不使用自定义网络包**）：点燃实体的**实际渲染几何**（模型、物品四边形、自定义几何）会叠加原版苦力怕同款的白色 overlay 闪烁，并带脉冲白色发光轮廓；同时按苦力怕同款公式随引信进度**平滑膨胀**（纯视觉，不影响碰撞箱/移动）。完全不提交几何的纯粒子实体（如区域效果云）维持原有白色粒子闪烁方案，不做膨胀渲染。
- 玩家被 boom 引爆的实体炸死时，死亡提示**始终点名爆炸的实体**（复用原版 `death.attack.explosion.player` 文案，例如“X 被 Y 炸死了”），无论爆炸的是生物、掉落物（需开启开关）还是其他实体；原版 TNT / 苦力怕等非 boom 触发的爆炸提示保持不变。
- 提供权限等级 2（OP）的 `/boom` 命令，可在游戏内开关、查看状态、重载配置以及动态修改各配置项。

## 行为规则

1. **触发条件**
   - 只有非玩家实体参与点燃；玩家永远不会被点燃，也不会闪烁或膨胀。
   - 只在 `enabled = true` 时工作。
   - `ItemEntity` 仅在 `explodeDroppedItems = true` 时参与点燃；默认 `false` 时完全忽略。
   - 已死亡/濒死实体（`LivingEntity#isDeadOrDying()`，以及末影龙的 `EnderDragonPhase.DYING` 阶段）不再参与点燃；末影龙部件（`EnderDragonPart`）也不单独参与。
   - 触发玩家需存活且不是旁观者；创造模式玩家默认不触发，除非 `triggerOnCreative = true`。
   - 搜索半径为 `cancelDistance`：只考虑距离 `<= cancelDistance` 的触发玩家，并取其中最近的一位。
2. **引信**
   - 最近触发玩家距离 `<= triggerDistance`：引信每 tick 加 1；引信从 0 变为 1 的那一 tick 播放一次点燃音效。
   - 否则（附近没有触发玩家，或最近玩家距离大于 `triggerDistance`）：引信每 tick 减 1，最低为 0。
   - 引信达到 `fuseTicks` 时：在实体位置爆炸（`breakBlocks ? MOB : NONE` 的 `ExplosionInteraction`），并移除引信；随后按以下规则处理爆炸实体本身：
     - `EXPLODED` 标记会在爆炸前写入，供死亡提示判断。
     - 如果实体已被移除或已进入死亡/濒死状态（例如末影龙 `DYING`），不再额外处理。
     - 否则使用 `Explosion.getDefaultDamageSource(level, entity)` 作为伤害源，造成原版爆炸中心处伤害：`14.0 × explosionPower + 1.0`（威力 3.0 时为 43 点；公式与 `ExplosionDamageCalculator#getEntityDamageAmount` 在距离 0、完全暴露时一致）。伤害正常受护甲、抗性提升、吸收心等原版机制影响。
     - 伤害后若实体被移除或进入死亡状态，交给原版处理死亡动画、掉落物、经验与末影龙 Boss 结算。
     - 若实体仍存活且确实受到伤害（生命值或吸收量变化；或者非生物实体接受了伤害，例如矿车累计损伤），则保留实体并允许下次引信重新点燃（引信已归零）。
     - 若伤害被原版受伤冷却拒绝/无效（例如短 `fuseTicks` 导致的 `damageCooldownTime`），保留实体，等待后续爆炸继续生效。
     - 若实体不会因该伤害消失（箭等弹射物、TNT、区域效果云、标记实体、免疫伤害/完全不掉血的实体），则直接 `discard()`，避免无限自爆。
   - 服务端逻辑注入在 `ServerLevel#tickNonPassenger` 与 `ServerLevel#tickPassenger`，因此不调用 `super.tick()` 的实体也能被覆盖。
3. **客户端表现（本地推算，与服务端规则一致）**
   - 每个客户端 tick 遍历客户端世界中的实体，用 `ClientLevel#players()` 按相同规则（包括 `ItemEntity` 开关、玩家/死亡状态过滤）计算本地引信，保存在 `WeakHashMap<Entity, Integer>` 中；世界切换/卸载时清空。
   - 本地引信达到 `fuseTicks` 时与服务端同拍归零，因此实体在爆炸后存活时可以重新开始闪烁和膨胀，不会卡在满强度状态。
   - 闪烁进度：`progress = clamp(fuse / fuseTicks, 0, 1)`；每 3 tick 切换亮/暗相位：`overlay = progress * (亮 ? 1.0 : 0.45)`，随引信接近结束而增强。
   - 膨胀进度：对前后 tick 的引信值按渲染 `partialTick` 线性插值得到 `swelling = clamp(lerp(prevFuse, fuse, partialTick) / fuseTicks, 0, 1)`；采用原版苦力怕渲染公式（`CreeperRenderer#scale`）：`wobble = 1 + sin(swelling * 100) * swelling * 0.01`，`eased = clamp(swelling, 0, 1)^4`，水平缩放 `(1 + eased * 0.4) * wobble`，垂直缩放 `(1 + eased * 0.1) / wobble`。只作用于渲染 PoseStack，不改变碰撞箱、移动或缩放属性。
   - 生物：注入 `LivingEntityRenderer#getWhiteOverlayProgress`（原版苦力怕白闪同一路径）；由于原版 `CreeperRenderer` 重写了该方法，也对其单独注入。
   - 所有点燃实体：渲染状态 `outlineColor` 设为脉冲白色 ARGB（影响 `appearsGlowing()` / 发光轮廓）。
   - 所有实体：在 `EntityRenderDispatcher` 中包裹 `SubmitNodeCollector`，把 `OverlayTexture.pack(flash, false)` 注入到 `submitModel` / `submitItem` / `submitBlockModel` / `submitCrumblingOverlay` 以及自定义几何的 `setOverlay`，因此闪烁贴合贴图与模型，而不是碰撞箱；并在调用实体渲染器前后对 PoseStack 做膨胀缩放（以实体脚底中心为基准）。
   - 纯粒子实体（渲染器不提交任何几何，例如区域效果云）：维持原有白色云雾粒子闪烁方案（在实体包围范围内生成，随闪烁强度变化），不做几何/粒子膨胀渲染。
4. **死亡提示**
   - 仅当受害者是玩家、伤害源是爆炸（`DamageTypes.EXPLOSION` / `PLAYER_EXPLOSION`），且爆炸实体被 boom 标记（`BoomLogic.isBoomExplosion()`）时才覆盖死亡提示；其他伤害与原版爆炸（TNT、苦力怕）不受影响。
   - 原版只在爆炸源是生物（`PLAYER_EXPLOSION`）时才点名来源，其他实体只显示“爆炸了”。boom 统一改用带来源的 `death.attack.explosion.player`（凶手手持带自定义名称的物品时用 `.player.item`），因此所有实体都会显示伤害来源，且文案与被苦力怕炸死一致、自动跟随客户端语言。
   - 默认关闭掉落物自爆时，掉落物不会成为 boom 爆炸源；开启后与生物一样点名来源。
5. **清理**
   - 服务端：`/boom off` 会调用 `BoomLogic.clear()` 清空全部服务端引信与爆炸标记状态；`/boom reload` 与 `/boom set explodeDroppedItems` 会调用 `BoomLogic.reconcileConfig()` 清理因配置变化而失效的引信。
   - 客户端：世界切换/卸载、`enabled = false`、实体移除/被过滤时清除本地引信与渲染状态。

## 配置项

配置文件位置：`config/boom.json`（首次启动自动生成，默认值如下）。

| 字段 | 类型 | 默认值 | 说明 | 清洗规则 |
| --- | --- | --- | --- | --- |
| `enabled` | boolean | `true` | 是否启用模组 | — |
| `triggerDistance` | double | `3.0` | 玩家进入该距离（格）内开始点燃 | 最小 `0.5` |
| `cancelDistance` | double | `7.0` | 触发玩家搜索半径（格） | 至少为 `triggerDistance + 1.0` |
| `fuseTicks` | int | `30` | 引信时长（tick） | 最小 `1` |
| `explosionPower` | float | `3.0` | 爆炸半径/威力（原版苦力怕为 3.0） | 最小 `0.0` |
| `breakBlocks` | boolean | `true` | 爆炸是否破坏方块（原版 `mobGriefing` 仍生效） | — |
| `triggerOnCreative` | boolean | `false` | 创造模式玩家是否也能触发实体 | — |
| `explodeDroppedItems` | boolean | `false` | 掉落物 `ItemEntity` 是否也会被点燃并自爆 | — |

## 命令

所有子命令都需要权限等级 2（`CommandPermissionLevels.LEVEL_GAMEMASTERS`，即 OP / 权限等级 2），反馈为中文：

| 命令 | 说明 |
| --- | --- |
| `/boom on` | 启用模组并保存配置，反馈“boom 已启用” |
| `/boom off` | 禁用模组、清空服务端引信状态（`BoomLogic.clear()`）并保存配置，反馈“boom 已禁用” |
| `/boom status` | 显示当前启用状态及全部配置项（含 `explodeDroppedItems`） |
| `/boom reload` | 通过 `BoomConfig.load()` 重新读取配置文件（自动清洗并写回），并清理失效引信 |
| `/boom set triggerDistance <value>` | 设置触发距离（double，最小 0.5） |
| `/boom set cancelDistance <value>` | 设置搜索半径（double，最小 1.0；会按规则抬高到至少 triggerDistance + 1） |
| `/boom set fuseTicks <value>` | 设置引信 tick 数（int，最小 1） |
| `/boom set explosionPower <value>` | 设置爆炸威力（float，最小 0.0） |
| `/boom set breakBlocks <true\|false>` | 设置爆炸是否破坏方块 |
| `/boom set triggerOnCreative <true\|false>` | 设置创造模式玩家是否触发 |
| `/boom set explodeDroppedItems <true\|false>` | 设置掉落物是否自爆（默认 `false`） |

> 命令注册说明：命令树由 `dev.laffey.boom.BoomCommand#register()` 通过 Fabric API `CommandRegistrationCallback` 注册，`Boom.onInitialize()` 已调用该方法（幂等）。参数类型使用 26.4 的 `net.minecraft.commands.arguments`（`DoubleArgument` / `IntegerArgument` / `FloatArgument` / `BooleanArgument`），brigadier 原生参数类型在 26.4 会被服务端拒绝。

## 构建与测试

详见 [docs/TESTING.md](docs/TESTING.md)。

简要命令：

```bash
cd /home/laffey/Projects/boom
JAVA_HOME=/usr/lib/jvm/java-25-openjdk ./gradlew build --console=plain
JAVA_HOME=/usr/lib/jvm/java-25-openjdk ./gradlew runGameTest --console=plain
```

构建产物：`build/libs/boom-1.1.0.jar`。

## 已知限制

- **没有自定义配置同步包**：客户端白闪与膨胀是根据客户端本地的实体、玩家与客户端本地 `config/boom.json` 独立推算的。单人游戏（集成服务器同进程）中配置共享、立即生效；专用服务器上执行 `/boom ...` 只修改并保存服务端配置，客户端视觉推算仍使用客户端本地配置，需要同步修改客户端配置文件（或重启客户端）才能保持一致；`explodeDroppedItems` 在两端不一致时也会出现服务端不爆但客户端闪烁/膨胀，或反之。
- **不修改实体移动/碰撞箱/缩放属性**：闪烁通过 overlay 坐标叠加在实际渲染几何上，膨胀仅在渲染时缩放 PoseStack；不会改变实体碰撞箱、模型缩放属性、移动逻辑或 AI。纯粒子实体只保留原有白色粒子闪烁，不参与膨胀渲染。
- **苦力怕白闪**：原版 `CreeperRenderer` 重写了 `getWhiteOverlayProgress`，因此额外注入 `CreeperRendererMixin`；其自带的膨胀/点燃 AI 仍然存在，最终由先触发者引爆。
- **发光轮廓依赖渲染设置**：轮廓脉冲依赖实体的发光轮廓通道（`outlineColor` / `appearsGlowing()`）。如果客户端关闭了实体轮廓/发光相关视频设置，脉冲轮廓可能不可见，但叠加在模型上的白色闪烁与膨胀仍会渲染。
- **自爆伤害的死亡归属**：可受伤实体的自爆伤害使用该实体自身的爆炸伤害源，因此掉落物正常、但按原版自伤规则通常不会给玩家经验/击杀统计（除非此前被玩家伤害过）；末影龙等会按原版死亡流程结算。
- **短引信与受伤冷却**：`fuseTicks` 最小允许 1，但原版生物受伤有无敌帧（10 tick 拒绝期/20 tick 冷却）；若设置得很短，高血量生物可能只能周期性受到伤害，未受伤害的轮次会保留实体而不是删除它。
- 爆炸行为完全遵循原版爆炸规则：会伤害玩家/生物、可能破坏地形并连锁影响周围实体；默认关闭掉落物自爆不会让掉落物免疫其他实体爆炸。
