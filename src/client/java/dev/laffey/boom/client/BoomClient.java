package dev.laffey.boom.client;

import dev.laffey.boom.Boom;
import dev.laffey.boom.BoomConfig;
import dev.laffey.boom.BoomLogic;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.util.RandomSource;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Client-side mirror of the server fuse logic plus the per-render-state white
 * flash information used by the rendering mixins.
 *
 * <p>No custom packets are used: every client recomputes the fuse locally from
 * the entities and players of its own {@link ClientLevel}, following exactly
 * the same rules as {@link BoomLogic}.</p>
 */
public final class BoomClient implements ClientModInitializer {
	private static final Map<Entity, Integer> FUSES = new WeakHashMap<>();
	private static final Map<EntityRenderState, Float> STATE_FLASH = new WeakHashMap<>();
	private static ClientLevel trackedLevel;

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_LEVEL_TICK.register(BoomClient::tickLevel);
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> clear());
		Boom.LOGGER.info("Boom client initialized");
	}

	private static void tickLevel(ClientLevel level) {
		if (level != trackedLevel) {
			clear();
			trackedLevel = level;
		}

		BoomConfig.Data config = BoomConfig.get();
		if (!config.enabled) {
			if (!FUSES.isEmpty()) {
				FUSES.clear();
			}
			return;
		}

		for (Entity entity : level.entitiesForRendering()) {
			if (entity instanceof Player || entity.isRemoved()) {
				FUSES.remove(entity);
				continue;
			}

			float nearest = Float.MAX_VALUE;
			boolean found = false;
			for (AbstractClientPlayer player : level.players()) {
				if (!BoomLogic.canTrigger(player, config)) {
					continue;
				}

				float distance = entity.distanceTo(player);
				if (distance <= config.cancelDistance && distance < nearest) {
					nearest = distance;
					found = true;
				}
			}

			int fuse = FUSES.getOrDefault(entity, 0);
			if (found && nearest <= config.triggerDistance) {
				fuse++;
			} else if (fuse > 0) {
				fuse--;
			}

			if (fuse <= 0) {
				FUSES.remove(entity);
			} else {
				FUSES.put(entity, fuse);
			}
		}
	}

	/** Drops all local fuse and render-state data, e.g. on world change. */
	public static void clear() {
		FUSES.clear();
		STATE_FLASH.clear();
	}

	public static int fuse(Entity entity) {
		return FUSES.getOrDefault(entity, 0);
	}

	/**
	 * Blinking white overlay for an armed entity. The blink phase toggles every
	 * three ticks and the overlay intensifies as the fuse runs out.
	 */
	public static float flashOverlay(int fuse, int ageTicks) {
		BoomConfig.Data config = BoomConfig.get();
		if (fuse <= 0 || config.fuseTicks <= 0) {
			return 0.0F;
		}

		float progress = clamp01(fuse / (float) config.fuseTicks);
		boolean blink = ((ageTicks / 3) & 1) == 0;
		return clamp01(progress * (blink ? 1.0F : 0.45F));
	}

	public static float flashForState(EntityRenderState state) {
		Float flash = STATE_FLASH.get(state);
		return flash == null ? 0.0F : flash;
	}

	public static void setFlash(EntityRenderState state, float flash) {
		if (flash > 0.0F) {
			STATE_FLASH.put(state, flash);
		} else {
			STATE_FLASH.remove(state);
		}
	}

	/**
	 * Flash for entities that render no geometry at all (particle-only entities
	 * such as the area effect cloud): white puffs inside the entity bounds.
	 */
	public static void spawnFlashParticles(EntityRenderState state) {
		float flash = flashForState(state);
		if (flash <= 0.0F) {
			return;
		}

		ClientLevel level = Minecraft.getInstance().level;
		if (level == null) {
			return;
		}

		RandomSource random = level.getRandom();
		double halfWidth = Math.max(0.15D, state.boundingBoxWidth * 0.5D);
		double height = Math.max(0.15D, state.boundingBoxHeight);
		int count = 2 + Math.round(flash * 6.0F);
		for (int i = 0; i < count; i++) {
			double x = state.x + (random.nextDouble() - 0.5D) * 2.0D * halfWidth;
			double y = state.y + random.nextDouble() * height;
			double z = state.z + (random.nextDouble() - 0.5D) * 2.0D * halfWidth;
			level.addParticle(ParticleTypes.CLOUD, x, y, z, 0.0D, 0.01D, 0.0D);
		}
	}

	private static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}
}
