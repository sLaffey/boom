package dev.laffey.boom.gametest;

import com.mojang.authlib.GameProfile;
import dev.laffey.boom.Boom;
import dev.laffey.boom.BoomConfig;
import dev.laffey.boom.BoomLogic;
import dev.laffey.boom.network.BoomSync;
import dev.laffey.boom.network.ConfigSyncPayload;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Headless game tests for the server-side fuse behaviour and for the death
 * message shown when a player is killed by a boom explosion.
 *
 * <p>They rely on the default config (enabled, triggerDistance 3.0, fuseTicks
 * 30); the game test run directory is cleared before every run so no stale
 * config/boom.json exists.</p>
 */
public class BoomGameTests {
	private static final String DEATH_KEY = "death.attack.explosion.player";

	/**
	 * Coordination for the {@code explodePlayers} tests. They run concurrently on
	 * the same JVM and share {@link BoomConfig#get()}, so the tests that switch
	 * the flag on wait until the default-off test has finished observing, and the
	 * flag is only restored once the last of them is done.
	 */
	private static boolean defaultExplodePlayersCheckDone;
	private static int explodePlayersTestsRunning;

	@GameTest(maxTicks = 120)
	public void nearbySurvivalPlayerTriggersExplosion(GameTestHelper helper) {
		helper.setBlock(new BlockPos(2, 0, 2), Blocks.STONE);
		helper.setBlock(new BlockPos(3, 0, 2), Blocks.STONE);
		Entity sheep = helper.spawnWithNoFreeWill(EntityTypes.SHEEP, new BlockPos(2, 1, 2));

		Vec3 near = helper.absoluteVec(new Vec3(3.5D, 1.0D, 2.5D));
		spawnSurvivalMockPlayer(helper, near);

		helper.succeedWhen(() -> helper.assertTrue(sheep.isRemoved(), "位于触发距离内的实体应在引信结束后爆炸并被移除"));
	}

	@GameTest(maxTicks = 100)
	public void entityWithoutNearbyPlayerNeverArms(GameTestHelper helper) {
		// Spawn high above the test structures so no player from any concurrent
		// test can be within cancelDistance, and disable gravity to keep it there.
		Entity sheep = helper.spawnWithNoFreeWill(EntityTypes.SHEEP, new Vec3(2.5D, 50.0D, 2.5D));
		sheep.setNoGravity(true);

		helper.runAfterDelay(45L, () -> {
			helper.assertTrue(sheep.tickCount >= 40, "实体应持续 tick 40 次以上");
			helper.assertFalse(sheep.isRemoved(), "没有玩家靠近时实体不应爆炸");
			helper.assertValueEqual(BoomLogic.fuse(sheep), 0, "没有玩家靠近时引信应保持为 0");
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 120)
	public void deathMessageNamesLivingEntity(GameTestHelper helper) {
		Entity sheep = helper.spawnWithNoFreeWill(EntityTypes.SHEEP, new Vec3(2.5D, 90.0D, 2.5D));
		sheep.setNoGravity(true);
		assertBoomDeathMessage(helper, sheep);
	}

	@GameTest(maxTicks = 140)
	public void deathMessageNamesDroppedItem(GameTestHelper helper) {
		helper.assertFalse(BoomConfig.get().explodeDroppedItems, "掉落物自爆开关应默认关闭");

		ItemEntity item = helper.spawnItem(Items.DIAMOND, new Vec3(2.5D, 120.0D, 2.5D));
		item.setNoGravity(true);
		item.setNeverPickUp();
		item.setUnlimitedLifetime();
		ServerLevel level = helper.getLevel();
		ServerPlayer victim = spawnSurvivalMockPlayer(helper, item.position().add(1.5D, 0.0D, 0.0D));
		victim.setNoGravity(true);

		boolean[] enabled = {false};
		helper.succeedWhen(() -> {
			if (!enabled[0]) {
				if (item.tickCount >= 40) {
					helper.assertFalse(item.isRemoved(), "默认关闭时掉落物不应自爆");
					helper.assertValueEqual(BoomLogic.fuse(item), 0, "默认关闭时掉落物引信应保持为 0");
					BoomConfig.update(d -> d.explodeDroppedItems = true);
					enabled[0] = true;
				}
				helper.assertTrue(enabled[0], "等待默认关闭观察阶段结束");
			}

			helper.assertTrue(item.isRemoved(), "开启掉落物自爆后物品应被引爆并移除");
			assertBoomDeathMessageContents(helper, level, victim, item);
			BoomConfig.update(d -> d.explodeDroppedItems = false);
		});
	}

	@GameTest(maxTicks = 120)
	public void deathMessageNamesOtherEntity(GameTestHelper helper) {
		Entity armorStand = helper.spawn(EntityTypes.ARMOR_STAND, new Vec3(2.5D, 150.0D, 2.5D));
		armorStand.setNoGravity(true);
		assertBoomDeathMessage(helper, armorStand);
	}

	@GameTest(maxTicks = 100)
	public void arrowIsDiscardedWithoutDamage(GameTestHelper helper) {
		Entity arrow = helper.spawn(EntityTypes.ARROW, new Vec3(2.5D, 180.0D, 2.5D));
		arrow.setNoGravity(true);
		arrow.setDeltaMovement(Vec3.ZERO);
		ServerPlayer player = spawnSurvivalMockPlayer(helper, arrow.position().add(1.5D, 0.0D, 0.0D));
		player.setNoGravity(true);

		helper.succeedWhen(() -> {
			helper.assertTrue(arrow.isRemoved(), "箭应在引信结束后被移除");
			helper.assertValueEqual(arrow.getRemovalReason(), Entity.RemovalReason.DISCARDED,
					"不会因伤害消失的实体应保持直接 discard");
		});
	}

	@GameTest(maxTicks = 120)
	public void livingEntityExplosionDropsLoot(GameTestHelper helper) {
		Entity sheep = helper.spawnWithNoFreeWill(EntityTypes.SHEEP, new Vec3(2.5D, 210.0D, 2.5D));
		sheep.setNoGravity(true);
		ServerPlayer player = spawnSurvivalMockPlayer(helper, sheep.position().add(2.9D, 0.0D, 0.0D));
		player.setNoGravity(true);

		boolean[] sawLoot = {false};
		helper.succeedWhen(() -> {
			if (BoomLogic.isDying(sheep) && !sawLoot[0]) {
				sawLoot[0] = !helper.getLevel().getEntitiesOfClass(ItemEntity.class,
						sheep.getBoundingBox().inflate(4.0D), item -> !item.isRemoved()).isEmpty();
			}

			helper.assertTrue(sheep.isRemoved(), "羊应在自爆伤害后正常死亡并被移除");
			helper.assertValueEqual(sheep.getRemovalReason(), Entity.RemovalReason.KILLED,
					"生物应走正常死亡流程而非直接 discard");
			helper.assertTrue(sawLoot[0], "生物自爆应掉落战利品");
		});
	}

	@GameTest(maxTicks = 20)
	public void droppedItemsIgnoredByDefaultConfig(GameTestHelper helper) {
		BoomConfig.Data defaults = new BoomConfig.Data();
		helper.assertFalse(defaults.explodeDroppedItems, "掉落物自爆开关默认值应为 false");

		ItemEntity item = helper.spawnItem(Items.DIAMOND, new Vec3(2.5D, 240.0D, 2.5D));
		helper.assertFalse(BoomLogic.canAffect(item, defaults), "默认配置下掉落物不应参与点燃");
		defaults.explodeDroppedItems = true;
		helper.assertTrue(BoomLogic.canAffect(item, defaults), "开启开关后掉落物应可参与点燃");
		helper.succeed();
	}

	@GameTest(maxTicks = 120)
	public void playersIgnoreEachOtherByDefault(GameTestHelper helper) {
		ServerPlayer first = spawnSurvivalMockPlayer(helper, new Vec3(2.5D, 270.0D, 2.5D));
		first.setNoGravity(true);
		float firstHealth = first.getHealth();
		ServerPlayer second = spawnSurvivalMockPlayer(helper, new Vec3(4.0D, 270.0D, 2.5D));
		second.setNoGravity(true);
		float secondHealth = second.getHealth();

		helper.runAfterDelay(45L, () -> {
			helper.assertFalse(BoomConfig.get().explodePlayers, "玩家自爆开关应保持默认关闭");
			helper.assertValueEqual(BoomLogic.fuse(first), 0, "默认关闭时第一名玩家的引信应保持为 0");
			helper.assertValueEqual(BoomLogic.fuse(second), 0, "默认关闭时第二名玩家的引信应保持为 0");
			helper.assertFalse(first.isRemoved(), "默认关闭时第一名玩家不应被移除");
			helper.assertFalse(second.isRemoved(), "默认关闭时第二名玩家不应被移除");
			helper.assertValueEqual(first.getHealth(), firstHealth, "默认关闭时第一名玩家生命值不应减少");
			helper.assertValueEqual(second.getHealth(), secondHealth, "默认关闭时第二名玩家生命值不应减少");
			defaultExplodePlayersCheckDone = true;
			helper.succeed();
		});
	}

	@GameTest(maxTicks = 20)
	public void explodePlayersIgnoredByDefaultConfig(GameTestHelper helper) {
		BoomConfig.Data defaults = new BoomConfig.Data();
		helper.assertFalse(defaults.explodePlayers, "玩家自爆开关默认值应为 false");

		ServerPlayer player = spawnSurvivalMockPlayer(helper, new Vec3(2.5D, 300.0D, 2.5D));
		player.setNoGravity(true);
		helper.assertFalse(BoomLogic.canAffect(player, defaults), "默认配置下玩家不应参与点燃");
		defaults.explodePlayers = true;
		helper.assertTrue(BoomLogic.canAffect(player, defaults), "开启开关后玩家应可参与点燃");
		helper.succeed();
	}

	@GameTest(maxTicks = 160)
	public void singlePlayerNeverPrimesItself(GameTestHelper helper) {
		ServerPlayer player = spawnSurvivalMockPlayer(helper, new Vec3(2.5D, 330.0D, 2.5D));
		player.setNoGravity(true);
		float initialHealth = player.getHealth();

		boolean[] enabled = {false};
		int[] ticksEnabled = {0};
		helper.succeedWhen(() -> {
			if (!enabled[0]) {
				helper.assertTrue(defaultExplodePlayersCheckDone, "等待默认关闭观察用例结束后再开启玩家自爆开关");
				explodePlayersTestsRunning++;
				BoomConfig.update(d -> d.explodePlayers = true);
				enabled[0] = true;
			}

			ticksEnabled[0]++;
			helper.assertTrue(ticksEnabled[0] >= 45, "开启开关后应观察至少 45 tick");
			helper.assertValueEqual(BoomLogic.fuse(player), 0, "单人玩家不应被自己点燃");
			helper.assertFalse(player.isRemoved(), "单人玩家不应被移除");
			helper.assertValueEqual(player.getHealth(), initialHealth, "单人玩家生命值不应减少");
			releaseExplodePlayers();
		});
	}

	@GameTest(maxTicks = 160)
	public void playersExplodeEachOtherWhenEnabled(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		ServerPlayer first = spawnSurvivalMockPlayer(helper, new Vec3(2.5D, 360.0D, 2.5D));
		first.setNoGravity(true);
		float firstHealth = first.getHealth();
		ServerPlayer second = spawnSurvivalMockPlayer(helper, new Vec3(4.0D, 360.0D, 2.5D));
		second.setNoGravity(true);
		float secondHealth = second.getHealth();

		boolean[] enabled = {false};
		boolean[] firstPrimed = {false};
		boolean[] secondPrimed = {false};
		helper.succeedWhen(() -> {
			if (!enabled[0]) {
				helper.assertTrue(defaultExplodePlayersCheckDone, "等待默认关闭观察用例结束后再开启玩家自爆开关");
				explodePlayersTestsRunning++;
				BoomConfig.update(d -> d.explodePlayers = true);
				enabled[0] = true;
			}

			if (BoomLogic.fuse(first) > 0) {
				firstPrimed[0] = true;
			}
			if (BoomLogic.fuse(second) > 0) {
				secondPrimed[0] = true;
			}

			helper.assertTrue(firstPrimed[0], "第一名玩家应被另一名玩家点燃");
			helper.assertTrue(secondPrimed[0], "第二名玩家应被另一名玩家点燃");
			helper.assertTrue(isExplosionDamaged(first, firstHealth), "第一名玩家应受到爆炸伤害");
			helper.assertTrue(isExplosionDamaged(second, secondHealth), "第二名玩家应受到爆炸伤害");

			// The first player whose fuse completes explodes; the other one is caught in
			// that explosion and its death message must name the exploding player.
			ServerPlayer exploder = BoomLogic.isBoomExplosion(first) ? first : second;
			ServerPlayer other = exploder == first ? second : first;
			helper.assertTrue(BoomLogic.isBoomExplosion(exploder), "至少应有一名玩家完成引爆");
			if (other.isDeadOrDying() || other.isRemoved()) {
				assertNamesKiller(helper, Explosion.getDefaultDamageSource(level, exploder).getLocalizedDeathMessage(other), exploder);
			}
			if (exploder.isDeadOrDying() || exploder.isRemoved()) {
				// Killed by the centre damage of its own explosion: boom still names the source.
				assertNamesKiller(helper, Explosion.getDefaultDamageSource(level, exploder).getLocalizedDeathMessage(exploder), exploder);
			}
			releaseExplodePlayers();
		});
	}

	@GameTest(maxTicks = 20)
	public void sanitizeFallsBackForNonFiniteValues(GameTestHelper helper) {
		BoomConfig.Data config = new BoomConfig.Data();
		config.triggerDistance = Double.NaN;
		BoomConfig.sanitize(config);
		helper.assertTrue(config.triggerDistance == 3.0D && Double.isFinite(config.triggerDistance),
				"triggerDistance 为 NaN 时应回退到默认值 3.0");

		config = new BoomConfig.Data();
		config.triggerDistance = Double.POSITIVE_INFINITY;
		BoomConfig.sanitize(config);
		helper.assertTrue(config.triggerDistance == 3.0D && Double.isFinite(config.triggerDistance),
				"triggerDistance 为 Infinity 时应回退到默认值 3.0");

		config = new BoomConfig.Data();
		config.cancelDistance = Double.NaN;
		BoomConfig.sanitize(config);
		helper.assertTrue(config.cancelDistance == 7.0D && Double.isFinite(config.cancelDistance),
				"cancelDistance 为 NaN 时应回退到默认值 7.0");

		config = new BoomConfig.Data();
		config.cancelDistance = Double.POSITIVE_INFINITY;
		BoomConfig.sanitize(config);
		helper.assertTrue(config.cancelDistance == 7.0D && Double.isFinite(config.cancelDistance),
				"cancelDistance 为 Infinity 时应回退到默认值 7.0");

		config = new BoomConfig.Data();
		config.explosionPower = Float.NaN;
		BoomConfig.sanitize(config);
		helper.assertTrue(config.explosionPower == 3.0F && Float.isFinite(config.explosionPower),
				"explosionPower 为 NaN 时应回退到默认值 3.0");

		config = new BoomConfig.Data();
		config.explosionPower = Float.POSITIVE_INFINITY;
		BoomConfig.sanitize(config);
		helper.assertTrue(config.explosionPower == 3.0F && Float.isFinite(config.explosionPower),
				"explosionPower 为 Infinity 时应回退到默认值 3.0");
		helper.succeed();
	}

	@GameTest(maxTicks = 20)
	public void configSyncPayloadCodecRoundTrip(GameTestHelper helper) {
		ConfigSyncPayload payload = new ConfigSyncPayload(true, 4.5D, 9.5D, 47, 2.25F, false, true, true, false);
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(
				Unpooled.buffer(), helper.getLevel().registryAccess());
		try {
			ConfigSyncPayload.STREAM_CODEC.encode(buf, payload);
			ConfigSyncPayload decoded = ConfigSyncPayload.STREAM_CODEC.decode(buf);
			helper.assertValueEqual(decoded.enabled(), payload.enabled(), "编解码往返后 enabled 应保持不变");
			helper.assertValueEqual(decoded.triggerDistance(), payload.triggerDistance(), "编解码往返后 triggerDistance 应保持不变");
			helper.assertValueEqual(decoded.cancelDistance(), payload.cancelDistance(), "编解码往返后 cancelDistance 应保持不变");
			helper.assertValueEqual(decoded.fuseTicks(), payload.fuseTicks(), "编解码往返后 fuseTicks 应保持不变");
			helper.assertValueEqual(decoded.explosionPower(), payload.explosionPower(), "编解码往返后 explosionPower 应保持不变");
			helper.assertValueEqual(decoded.breakBlocks(), payload.breakBlocks(), "编解码往返后 breakBlocks 应保持不变");
			helper.assertValueEqual(decoded.triggerOnCreative(), payload.triggerOnCreative(), "编解码往返后 triggerOnCreative 应保持不变");
			helper.assertValueEqual(decoded.explodeDroppedItems(), payload.explodeDroppedItems(), "编解码往返后 explodeDroppedItems 应保持不变");
			helper.assertValueEqual(decoded.explodePlayers(), payload.explodePlayers(), "编解码往返后 explodePlayers 应保持不变");
		} finally {
			buf.release();
		}

		helper.assertValueEqual(ConfigSyncPayload.TYPE.id(), Boom.id("config_sync"), "payload 类型 id 应为 boom:config_sync");
		helper.assertValueEqual(ConfigSyncPayload.TYPE.id().getNamespace(), "boom", "payload 类型命名空间应为 boom");
		helper.succeed();
	}

	@GameTest(maxTicks = 20)
	public void configSyncPayloadMapsToAndFromData(GameTestHelper helper) {
		BoomConfig.Data original = new BoomConfig.Data();
		original.enabled = false;
		original.triggerDistance = 5.5D;
		original.cancelDistance = 11.5D;
		original.fuseTicks = 64;
		original.explosionPower = 4.75F;
		original.breakBlocks = false;
		original.triggerOnCreative = true;
		original.explodeDroppedItems = true;
		original.explodePlayers = true;

		BoomConfig.Data mapped = new ConfigSyncPayload(original).toData();
		helper.assertValueEqual(mapped.enabled, original.enabled, "payload 映射后 enabled 应保持一致");
		helper.assertValueEqual(mapped.triggerDistance, original.triggerDistance, "payload 映射后 triggerDistance 应保持一致");
		helper.assertValueEqual(mapped.cancelDistance, original.cancelDistance, "payload 映射后 cancelDistance 应保持一致");
		helper.assertValueEqual(mapped.fuseTicks, original.fuseTicks, "payload 映射后 fuseTicks 应保持一致");
		helper.assertValueEqual(mapped.explosionPower, original.explosionPower, "payload 映射后 explosionPower 应保持一致");
		helper.assertValueEqual(mapped.breakBlocks, original.breakBlocks, "payload 映射后 breakBlocks 应保持一致");
		helper.assertValueEqual(mapped.triggerOnCreative, original.triggerOnCreative, "payload 映射后 triggerOnCreative 应保持一致");
		helper.assertValueEqual(mapped.explodeDroppedItems, original.explodeDroppedItems, "payload 映射后 explodeDroppedItems 应保持一致");
		helper.assertValueEqual(mapped.explodePlayers, original.explodePlayers, "payload 映射后 explodePlayers 应保持一致");
		helper.succeed();
	}

	@GameTest(maxTicks = 20)
	public void broadcastSkipsPlayersWithoutSyncChannel(GameTestHelper helper) {
		BoomSync.broadcast(null);

		MockPlayerConnection mock = spawnSurvivalMockPlayerWithChannel(helper, new Vec3(2.5D, 390.0D, 2.5D));
		mock.player().setNoGravity(true);
		helper.assertFalse(ServerPlayNetworking.canSend(mock.player(), ConfigSyncPayload.TYPE),
				"未注册 boom:config_sync 频道的模拟玩家不应被判定为可发送");
		helper.assertFalse(mock.channel().outboundMessages().isEmpty(),
				"放置模拟玩家后应已产生初始出站数据包");

		mock.channel().outboundMessages().clear();
		BoomSync.broadcast(helper.getLevel().getServer());
		helper.assertTrue(mock.channel().outboundMessages().isEmpty(),
				"未注册 boom:config_sync 频道时广播不应向该玩家发送任何数据包");
		helper.succeed();
	}

	@GameTest(maxTicks = 20)
	public void updatePublishesNewSnapshot(GameTestHelper helper) {
		BoomConfig.Data previous = BoomConfig.get();
		try {
			BoomConfig.update(d -> d.fuseTicks = 60);
			BoomConfig.Data current = BoomConfig.get();
			helper.assertTrue(current != previous, "update 应发布新的配置快照对象");
			helper.assertValueEqual(current.fuseTicks, 60, "update 应应用 mutator 设置的引信时长");
			helper.assertTrue(current.enabled == previous.enabled, "update 不应改动 enabled");
			helper.assertTrue(current.triggerDistance == previous.triggerDistance, "update 不应改动 triggerDistance");
			helper.assertTrue(current.cancelDistance == previous.cancelDistance, "update 不应改动 cancelDistance");
			helper.assertTrue(current.explosionPower == previous.explosionPower, "update 不应改动 explosionPower");
			helper.assertTrue(current.breakBlocks == previous.breakBlocks, "update 不应改动 breakBlocks");
			helper.assertTrue(current.triggerOnCreative == previous.triggerOnCreative, "update 不应改动 triggerOnCreative");
			helper.assertTrue(current.explodeDroppedItems == previous.explodeDroppedItems, "update 不应改动 explodeDroppedItems");
			helper.assertTrue(current.explodePlayers == previous.explodePlayers, "update 不应改动 explodePlayers");
		} finally {
			BoomConfig.update(d -> d.fuseTicks = 30);
		}
		helper.succeed();
	}

	/**
	 * Lets the given entity be detonated by boom next to a mock player and
	 * asserts that the death message of that explosion names the entity, while
	 * an explosion boom did not trigger keeps its vanilla message.
	 * Every call uses its own height so concurrent tests cannot interfere.
	 */
	private static void assertBoomDeathMessage(GameTestHelper helper, Entity killer) {
		ServerLevel level = helper.getLevel();
		ServerPlayer victim = spawnSurvivalMockPlayer(helper, killer.position().add(1.5D, 0.0D, 0.0D));
		victim.setNoGravity(true);

		helper.succeedWhen(() -> {
			helper.assertTrue(killer.isRemoved(), "实体应已被 boom 引爆并移除");
			assertBoomDeathMessageContents(helper, level, victim, killer);
		});
	}

	private static void assertBoomDeathMessageContents(GameTestHelper helper, ServerLevel level,
			ServerPlayer victim, Entity killer) {
		// Exactly the damage source the boom explosion builds for itself.
		DamageSource source = Explosion.getDefaultDamageSource(level, killer);
		assertNamesKiller(helper, source.getLocalizedDeathMessage(victim), killer);

		DamageSource vanilla = level.damageSources().explosion(null, null);
		ComponentContents vanillaContents = vanilla.getLocalizedDeathMessage(victim).getContents();
		helper.assertTrue(vanillaContents instanceof TranslatableContents translatable
						&& !translatable.getKey().equals(DEATH_KEY),
				"非 boom 触发的爆炸应保留原版死亡提示");
	}

	private static void assertNamesKiller(GameTestHelper helper, Component message, Entity killer) {
		ComponentContents contents = message.getContents();
		helper.assertTrue(contents instanceof TranslatableContents, "死亡提示应为可翻译组件，实际为 " + contents);

		TranslatableContents translatable = (TranslatableContents) contents;
		helper.assertValueEqual(translatable.getKey(), DEATH_KEY, "死亡提示应使用带伤害来源的原版键");
		helper.assertValueEqual(translatable.getArgs().length, 2, "死亡提示应包含受害者与凶手两个参数");
		helper.assertValueEqual(
				((Component) translatable.getArgs()[1]).getString(),
				killer.getDisplayName().getString(),
				"死亡提示应点名实际爆炸的实体");
	}

	private static boolean isExplosionDamaged(ServerPlayer player, float initialHealth) {
		return player.isDeadOrDying() || player.isRemoved() || player.getHealth() < initialHealth;
	}

	/** Releases one enabled {@code explodePlayers} test and restores the flag after the last one. */
	private static void releaseExplodePlayers() {
		explodePlayersTestsRunning--;
		if (explodePlayersTestsRunning <= 0) {
			explodePlayersTestsRunning = 0;
			BoomConfig.update(d -> d.explodePlayers = false);
		}
	}

	private static ServerPlayer spawnSurvivalMockPlayer(GameTestHelper helper, Vec3 pos) {
		return spawnSurvivalMockPlayerWithChannel(helper, pos).player();
	}

	private static MockPlayerConnection spawnSurvivalMockPlayerWithChannel(GameTestHelper helper, Vec3 pos) {
		ServerLevel level = helper.getLevel();
		MinecraftServer server = level.getServer();
		GameProfile profile = new GameProfile(UUID.randomUUID(), "boom-test-player");
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
		ServerPlayer player = new ServerPlayer(server, level, profile, cookie.clientInformation()) {
			@Override
			public GameType gameMode() {
				return GameType.SURVIVAL;
			}
		};
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		EmbeddedChannel channel = new EmbeddedChannel(connection);
		server.getPlayerList().placeNewPlayer(connection, player, cookie);
		// The test server's default game mode is creative, so the placed player
		// inherits invulnerable abilities; a survival mock must take damage.
		player.getAbilities().invulnerable = false;
		player.snapTo(pos.x, pos.y, pos.z, 0.0F, 0.0F);
		return new MockPlayerConnection(player, channel);
	}

	private record MockPlayerConnection(ServerPlayer player, EmbeddedChannel channel) {
	}
}
