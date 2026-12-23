# 测试说明

## 环境

- Java 25：`/usr/lib/jvm/java-25-openjdk`
- Gradle Wrapper：9.8.2（项目自带 `./gradlew`）
- Fabric Loom 1.19.7（`loom_version=1.19-SNAPSHOT`）
- Minecraft 26.4（Mojang 官方映射）、Fabric Loader 0.20.1、Fabric API 0.169.3+26.4

以下命令均在项目根目录执行，并显式设置 `JAVA_HOME`：

```bash
cd /home/laffey/Projects/boom
export JAVA_HOME=/usr/lib/jvm/java-25-openjdk
```

## 构建

```bash
cd /home/laffey/Projects/boom
JAVA_HOME=/usr/lib/jvm/java-25-openjdk ./gradlew build --console=plain
```

- 产物：`build/libs/boom-1.1.0.jar`（以及 sources jar）。
- 首次运行或 Loom 缓存被判定为中断后，Loom 会重建缓存（需要访问 Mojang 版本清单/资源）；此时 `--offline` 会失败。缓存就绪后普通构建约数秒至十几秒。
- `build` 会执行 `check`，而 `check` 依赖 `runGameTest`（见下一节），因此构建过程会自动运行一次无头 GameTest。

## 自动化测试（Fabric GameTest）

项目通过 Loom 的 `fabricApi.configureTests` 创建了独立的 `gametest` 源集（`src/gametest`，独立测试模组 id `boom-gametest`）以及无头运行配置 `runGameTest`：

```bash
cd /home/laffey/Projects/boom
JAVA_HOME=/usr/lib/jvm/java-25-openjdk ./gradlew runGameTest --console=plain
```

- 运行目录：`build/run/gameTest`（每次运行前由 Loom 清空，因此 `config/boom.json` 始终为默认配置，其中 `explodeDroppedItems = false`）。
- 依赖：`fabric-gametest-api-v1:4.0.53+24b2efa972`（该模块不在 fabric-api 聚合 jar 内，已在 `build.gradle` 的 `gametestImplementation` 显式声明，版本与缓存中的 26.4 模块匹配）。
- 测试用例（位于 `src/gametest/java/dev/laffey/boom/gametest/BoomGameTests.java`）：
  1. `boom-gametest:boom_game_tests_nearby_survival_player_triggers_explosion`：生成一只无自由意志的羊（相对坐标 `(2, 1, 2)`），通过 `ServerPlayer` 子类 + `PlayerList.placeNewPlayer` 放置一名真实的生存模式模拟玩家（距离 1.0 格，注意原版 `GameTestHelper#makeMockServerPlayerInLevel()` 的 `gameMode()` 恒为 CREATIVE 且已过时，不能用于生存触发测试），断言实体在引信与死亡动画后因爆炸受伤正常死亡并被移除。
  2. `boom-gametest:boom_game_tests_entity_without_nearby_player_never_arms`：把羊生成在测试结构上方 50 格并禁用重力（避开同批次并发测试的玩家），45 tick 后断言实体已 tick 至少 40 次、未被移除且 `BoomLogic.fuse(entity) == 0`。
  3. `boom-gametest:boom_game_tests_death_message_names_living_entity` / `..._dropped_item` / `..._other_entity`：分别在 90 / 120 / 150 格高度放一只羊、一个钻石掉落物、一个盔甲架，旁边放一名生存模式模拟玩家；等实体被 boom 引爆移除后，用爆炸自身构造的伤害源（`Explosion.getDefaultDamageSource`）断言 `DamageSource#getLocalizedDeathMessage` 返回 `death.attack.explosion.player` 且第二个参数就是该实体的显示名，同时断言非 boom 的爆炸伤害源不会被覆盖。其中 `..._dropped_item` 会先在默认配置下观察 40 tick，断言掉落物未点燃且引信为 0；随后在内存中临时将 `explodeDroppedItems` 设为 `true`，断言掉落物被引爆且死亡提示点名它，成功时恢复为 `false`。
  4. `boom-gametest:boom_game_tests_arrow_is_discarded_without_damage`：在 180 格高度生成无重力静止的箭并放置生存模拟玩家，断言箭在引信结束后被移除且移除原因为 `DISCARDED`（不会因伤害消失的实体保持直接删除）。
  5. `boom-gametest:boom_game_tests_living_entity_explosion_drops_loot`：在 210 格高度生成无重力羊，并把生存模拟玩家放在 2.9 格处；断言羊被自爆伤害杀死后移除原因为 `KILLED`（而非 `DISCARDED`），且死亡时附近生成了 `ItemEntity` 战利品。
  6. `boom-gametest:boom_game_tests_dropped_items_ignored_by_default_config`：断言 `new BoomConfig.Data().explodeDroppedItems` 默认值为 `false`，`BoomLogic.canAffect(item, defaults)` 为 `false`，开启后为 `true`。
- 运行时日志显示共 9 个测试（本模组自定义 8 个，另 1 个来自游戏测试运行环境），当前全部通过。
- 通过标准：日志出现 `All ... required tests passed :)`，且 Gradle 任务 `runGameTest` 为 `BUILD SUCCESSFUL`。测试失败时 Fabric 会打印失败用例及 tick，并以非零状态退出，从而使 `build` 失败。
- 注意：`BoomConfig.get()` 是 JVM 静态单例，同批测试共享配置；目前只有 `..._dropped_item` 临时开启掉落物开关并在成功时恢复，新增测试应避免并发修改全局配置或依赖其他测试的残留状态。

## 服务端冒烟测试

```bash
cd /home/laffey/Projects/boom
mkdir -p run && printf 'eula=true\n' > run/eula.txt
timeout 120 env JAVA_HOME=/usr/lib/jvm/java-25-openjdk ./gradlew runServer --console=plain
```

检查日志（控制台或 `run/logs/latest.log`）：

- 出现 `Boom initialized`（模组主入口加载成功）。
- 出现类似 `Done (x.xxx s)! For help, type "help"`（服务端启动完成）。
- 没有 `Mixin apply` 失败、`InjectionError`、崩溃堆栈或 `Exception`。

测试结束后确认没有残留的服务端 Java 进程（`ps aux | grep runServer` 或对应 `net.fabricmc.loader.impl.launch.knot.KnotServer` 进程应不存在）。

## 手动测试步骤

1. **准备**
   - 开发环境：`./gradlew runClient` 启动客户端（单人世界或连接 `runServer`）；或者将 `build/libs/boom-1.1.0.jar` 与 Fabric API 0.169.3+26.4 放入正式客户端/服务端 `mods` 目录。
   - 进入一个生存/冒险模式世界（创造模式默认不触发，可先用 `/boom set triggerOnCreative true` 验证）。
2. **基础触发与闪烁/膨胀**
   - 靠近一只动物（猪/羊/牛）到 3 格以内：应听到一次苦力怕点燃音效；实体出现每 3 tick 明暗闪烁的白色覆盖层和脉冲白色轮廓，同时像苦力怕一样从脚底开始平滑膨胀（引信结束时最大，约水平 1.4 倍、垂直 1.1 倍，带轻微脉动）；约 30 tick（1.5 秒）后在原地爆炸。生物应正常受伤死亡并掉落战利品（例如羊掉羊毛/羊肉），约 20 tick 死亡动画后移除，而不是瞬间消失。
   - 掉落物：默认配置下靠近地上的掉落物，应**不点燃、不闪烁、不膨胀、不发声、不爆炸**；执行 `/boom set explodeDroppedItems true` 后再次靠近，掉落物应闪烁、膨胀并在引信结束后消失（走直接删除）。再设回 `false`，掉落物应恢复完全忽略，且正在点燃的掉落物引信立即清理。
   - 盔甲架、矿车、船等：白色闪烁与膨胀应贴合其模型/物品贴图，并带脉冲白色轮廓；矿车/船等应通过受伤销毁并正常掉落自身物品，盔甲架按原版爆炸破坏逻辑移除并掉落装备。
   - 箭等弹射物：引信结束时应直接消失（`DISCARDED`），但不会进入无限自爆；区域效果云等纯粒子实体维持原有包围范围内的白色粒子闪烁，不做膨胀渲染。
   - 末影龙：多次自爆会逐步扣血，致死时进入原版死亡动画（约 200 tick）并正常触发 Boss 结算/传送门/龙蛋，不再被直接删除；死亡动画期间不会继续点燃或爆炸。
3. **引信衰减**
   - 在引信未结束时迅速远离到 `triggerDistance` 之外（但仍在 `cancelDistance` 内）：实体停止变亮并逐渐恢复，膨胀也应平滑收缩；当距离回到触发距离内时会重新从 0 开始累积；引信降到 0 后不再播放点燃音效（下次重新点燃才播放一次）。
4. **不触发的情况**
   - 旁观者靠近实体：不触发。
   - 创造模式玩家靠近（默认配置）：不触发。
   - 玩家自身：永远不会被点燃或闪烁。
   - 默认配置下的掉落物：完全不触发；`/boom off` 后任何实体都不再点燃；之前已点燃实体的服务端引信被清空。`/boom on` 恢复。
5. **命令测试**
   - `/boom status` 查看当前配置（应包含 `explodeDroppedItems=false`）。
   - `/boom set triggerDistance 6`、`/boom set fuseTicks 60`、`/boom set cancelDistance 10`、`/boom set explosionPower 4`、`/boom set breakBlocks false`、`/boom set triggerOnCreative true`、`/boom set explodeDroppedItems true` 分别验证反馈与行为变化。
   - 非法值应由参数解析/清洗规则拒绝或修正（例如 `triggerDistance < 0.5` 无法设置；提高 `triggerDistance` 时 `cancelDistance` 自动至少为 `triggerDistance + 1`）。
   - 手动编辑 `config/boom.json` 后执行 `/boom reload`，再 `/boom status` 确认新值；文件会被清洗并写回；若重载后关闭了 `enabled` 或 `explodeDroppedItems`，正在点燃的对应实体引信应被清理。
6. **单人与专用服务器配置差异（已知限制）**
   - 单人世界中命令修改的配置由客户端/集成服务端共享，闪烁与膨胀立即跟随。
   - 专用服务器上命令只改服务端配置；客户端白闪与膨胀依赖客户端本地 `config/boom.json`，需要同步修改客户端配置文件后重启客户端（或保证两端配置文件一致），`explodeDroppedItems` 也需两端一致。
7. **死亡提示**
   - 让一只生物（例如 `/summon minecraft:pig ~2 ~ ~2 {NoAI:1b}`）在你身边引爆并炸死你：死亡提示应显示“<玩家> 被 <猪> 炸死了”（英文客户端为“<player> was blown up by <Pig>”），与被苦力怕炸死的措辞一致。
   - 开启 `explodeDroppedItems` 后，掉落物同样应点名来源；盔甲架、矿车、船等其他实体同样应点名来源（原版这些实体只会显示“爆炸了”）。
   - 用原版 TNT 或苦力怕炸死时，提示应保持原版内容，不被 boom 覆盖。
8. **模组开关与配置文件**
   - 修改 `config/boom.json` 中 `enabled` / `triggerDistance` / `fuseTicks` / `explodeDroppedItems` 等并重启或 `/boom reload` 验证。

## mcfunction / 命令示例

数据包示例（放到存档目录，`pack_format` 按 26.4 对应值填写，可复制一个现有数据包的 `pack.mcmeta`）：

```text
saves/<world>/datapacks/boom_test/
├── pack.mcmeta
└── data/boom_test/function/
    ├── spawn_test_entities.mcfunction
    ├── tune_fast.mcfunction
    └── disable_boom.mcfunction
```

`data/boom_test/function/spawn_test_entities.mcfunction`：

```mcfunction
say 生成测试实体
summon minecraft:sheep ~2 ~ ~2 {NoAI:1b}
summon minecraft:armor_stand ~-2 ~ ~2
summon minecraft:arrow ~ ~2 ~ {NoGravity:1b}
```

`data/boom_test/function/tune_fast.mcfunction`：

```mcfunction
boom set fuseTicks 10
boom set triggerDistance 6.0
boom set cancelDistance 10.0
boom set explodeDroppedItems true
boom status
```

`data/boom_test/function/disable_boom.mcfunction`：

```mcfunction
boom off
```

游戏内执行：

```text
/reload
/function boom_test:spawn_test_entities
/function boom_test:tune_fast
/function boom_test:disable_boom
```

也可以直接在聊天栏/命令方块执行：

```text
/summon minecraft:pig ~2 ~1 ~2
/boom status
/boom set fuseTicks 20
/boom set breakBlocks false
/boom set explodeDroppedItems true
/boom off
/boom on
```

> 说明：`/boom ...` 在函数中不需要前导斜杠；`NoAI:1b` 用于让生物停在原地便于观察引信，若当前版本实体 NBT 字段有变化可直接去掉该标签。
