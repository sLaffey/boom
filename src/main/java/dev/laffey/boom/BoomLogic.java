package dev.laffey.boom;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Server-side creeper fuse logic shared by every non-player entity.
 *
 * <p>The logic never touches velocity, position, AI goals or collision boxes:
 * it only watches the distance to the nearest triggering player, plays the
 * creeper "primed" sound once, counts a fuse and finally creates an explosion
 * and discards the entity.</p>
 */
public final class BoomLogic {
	private static final Map<Entity, Integer> FUSE = new WeakHashMap<>();
	private static final Map<Entity, Boolean> EXPLODED = new WeakHashMap<>();

	private BoomLogic() {
	}

	/** Called once per server tick for every ticking entity. */
	public static void tick(Entity entity) {
		BoomConfig.Data config = BoomConfig.get();
		if (!config.enabled || entity instanceof Player || entity.isRemoved()) {
			return;
		}

		Level level = entity.level();
		if (!(level instanceof ServerLevel serverLevel)) {
			return;
		}

		float nearest = Float.MAX_VALUE;
		boolean found = false;
		for (ServerPlayer player : serverLevel.players()) {
			if (!canTrigger(player, config)) {
				continue;
			}

			float distance = entity.distanceTo(player);
			if (distance <= config.cancelDistance && distance < nearest) {
				nearest = distance;
				found = true;
			}
		}

		int fuse = FUSE.getOrDefault(entity, 0);
		if (found && nearest <= config.triggerDistance) {
			if (fuse == 0) {
				serverLevel.playSound(null, entity.getX(), entity.getY(), entity.getZ(),
						SoundEvents.CREEPER_PRIMED, SoundSource.HOSTILE, 1.0F, 0.5F);
			}

			fuse++;
			if (fuse >= config.fuseTicks) {
				FUSE.remove(entity);
				explode(entity, serverLevel, config);
				return;
			}
		} else if (fuse > 0) {
			// Like a vanilla creeper: the fuse deflates while nobody is close.
			fuse--;
		}

		if (fuse <= 0) {
			FUSE.remove(entity);
		} else {
			FUSE.put(entity, fuse);
		}
	}

	private static boolean explode(Entity entity, ServerLevel level, BoomConfig.Data config) {
		// Remember the culprit so the death message can name it.
		EXPLODED.put(entity, Boolean.TRUE);
		Level.ExplosionInteraction interaction = config.breakBlocks
				? Level.ExplosionInteraction.MOB
				: Level.ExplosionInteraction.NONE;
		level.explode(entity, entity.getX(), entity.getY(), entity.getZ(), config.explosionPower, interaction);
		entity.discard();
		return true;
	}

	public static boolean canTrigger(Player player, BoomConfig.Data config) {
		if (player.isSpectator() || !player.isAlive()) {
			return false;
		}

		return config.triggerOnCreative || !player.isCreative();
	}

	/** Current fuse of an entity, or 0 when it is not primed. */
	public static int fuse(Entity entity) {
		return FUSE.getOrDefault(entity, 0);
	}

	/** Whether boom itself triggered the explosion of the given entity. */
	public static boolean isBoomExplosion(Entity entity) {
		return entity != null && EXPLODED.containsKey(entity);
	}

	/** Drops all priming state, e.g. when the mod is switched off. */
	public static void clear() {
		FUSE.clear();
		EXPLODED.clear();
	}
}
