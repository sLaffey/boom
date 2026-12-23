package dev.laffey.boom.gametest;

import com.mojang.authlib.GameProfile;
import dev.laffey.boom.BoomConfig;
import dev.laffey.boom.BoomLogic;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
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
		BoomConfig.Data config = BoomConfig.get();
		helper.assertFalse(config.explodeDroppedItems, "掉落物自爆开关应默认关闭");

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
					config.explodeDroppedItems = true;
					enabled[0] = true;
				}
				helper.assertTrue(enabled[0], "等待默认关闭观察阶段结束");
			}

			helper.assertTrue(item.isRemoved(), "开启掉落物自爆后物品应被引爆并移除");
			assertBoomDeathMessageContents(helper, level, victim, item);
			config.explodeDroppedItems = false;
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

	private static ServerPlayer spawnSurvivalMockPlayer(GameTestHelper helper, Vec3 pos) {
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
		new EmbeddedChannel(connection);
		server.getPlayerList().placeNewPlayer(connection, player, cookie);
		player.snapTo(pos.x, pos.y, pos.z, 0.0F, 0.0F);
		return player;
	}
}
