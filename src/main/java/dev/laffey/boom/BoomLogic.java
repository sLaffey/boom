package dev.laffey.boom;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Server-side creeper fuse logic shared by every non-player entity.
 *
 * <p>The logic never touches velocity, position, AI goals or collision boxes:
 * it only watches the distance to the nearest triggering player, plays the
 * creeper "primed" sound once, counts a fuse and finally creates an explosion.
 * When the fuse ends, entities that can be destroyed by damage take the
 * explosion's center damage (so mobs drop loot and the ender dragon dies
 * normally); entities that ignore damage are discarded directly so they cannot
 * explode forever.</p>
 */
public final class BoomLogic {
	private static final Map<Entity, Integer> FUSE = new WeakHashMap<>();
	private static final Map<Entity, Boolean> EXPLODED = new WeakHashMap<>();

	private BoomLogic() {
	}

	/** Called once per server tick for every ticking entity. */
	public static void tick(Entity entity) {
		BoomConfig.Data config = BoomConfig.get();
		if (!config.enabled) {
			return;
		}

		if (entity.isRemoved() || !canAffect(entity, config)) {
			FUSE.remove(entity);
			return;
		}

		Level level = entity.level();
		if (!(level instanceof ServerLevel serverLevel)) {
			return;
		}

		float nearest = Float.MAX_VALUE;
		boolean found = false;
		for (ServerPlayer player : serverLevel.players()) {
			if (player == entity || !canTrigger(player, config)) {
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

	private static void explode(Entity entity, ServerLevel level, BoomConfig.Data config) {
		// Remember the culprit so the death message can name it.
		EXPLODED.put(entity, Boolean.TRUE);
		Level.ExplosionInteraction interaction = config.breakBlocks
				? Level.ExplosionInteraction.MOB
				: Level.ExplosionInteraction.NONE;
		level.explode(entity, entity.getX(), entity.getY(), entity.getZ(), config.explosionPower, interaction);

		if (entity.isRemoved() || isDying(entity)) {
			return;
		}

		DamageSource source = Explosion.getDefaultDamageSource(level, entity);
		LivingEntity living = entity instanceof LivingEntity livingEntity ? livingEntity : null;
		if (living != null && living.isInvulnerableTo(level, source)) {
			// Cannot be affected by damage at all: behave like a non-damageable entity.
			// Players are never discarded, they simply stay in the world.
			if (entity instanceof Player) {
				return;
			}
			entity.discard();
			return;
		}

		// Vanilla ExplosionDamageCalculator#getEntityDamageAmount at distance 0
		// with full exposure: ((1 + 1) / 2) * 7 * (2 * radius) + 1.
		float centerDamage = 14.0F * config.explosionPower + 1.0F;
		float healthBefore = living != null ? living.getHealth() : 0.0F;
		float absorptionBefore = living != null ? living.getAbsorptionAmount() : 0.0F;
		boolean wasInCooldown = living != null && living.damageCooldownTime > 10;
		boolean hurt = entity.hurtServer(level, source, centerDamage);

		if (entity.isRemoved() || isDying(entity)) {
			// Died or was removed by the damage: let vanilla handle death, loot and removal.
			return;
		}

		boolean progressed = living != null
				? hurt && (living.getHealth() != healthBefore || living.getAbsorptionAmount() != absorptionBefore)
				: hurt;
		if (!progressed && living != null && (wasInCooldown || living.damageCooldownTime > 10)) {
			// Rejected by the vanilla hurt cooldown rather than immune; keep it alive
			// so it can still be damaged by a later explosion.
			return;
		}

		if (!progressed) {
			// Ignores damage (arrows, projectiles, fully immune entities, ...):
			// discard directly to avoid an infinite self-explosion loop.
			// Players are never discarded either (e.g. their hurt cooldown rejected it).
			if (entity instanceof Player) {
				return;
			}
			entity.discard();
		}
	}

	public static boolean canTrigger(Player player, BoomConfig.Data config) {
		if (player.isSpectator() || !player.isAlive()) {
			return false;
		}

		return config.triggerOnCreative || !player.isCreative();
	}

	/** Whether boom is allowed to prime this entity under the given config. */
	public static boolean canAffect(Entity entity, BoomConfig.Data config) {
		if (entity instanceof Player player) {
			if (!config.explodePlayers || !canTrigger(player, config)) {
				return false;
			}
		} else if (entity instanceof EnderDragonPart) {
			return false;
		}

		if (entity instanceof ItemEntity && !config.explodeDroppedItems) {
			return false;
		}

		return !isDying(entity);
	}

	/** Whether the entity is already dead/dying and must not be primed again. */
	public static boolean isDying(Entity entity) {
		if (entity instanceof LivingEntity living && living.isDeadOrDying()) {
			return true;
		}

		if (entity instanceof EnderDragon dragon) {
			DragonPhaseInstance phase = dragon.getPhaseManager().getCurrentPhase();
			return phase != null && phase.getPhase().getId() == EnderDragonPhase.DYING.getId();
		}

		return false;
	}

	/** Removes fuse state that is no longer valid after the config changed. */
	public static void reconcileConfig() {
		BoomConfig.Data config = BoomConfig.get();
		if (!config.enabled) {
			clear();
			return;
		}

		FUSE.entrySet().removeIf(entry -> {
			Entity entity = entry.getKey();
			return entity == null || !canAffect(entity, config);
		});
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
