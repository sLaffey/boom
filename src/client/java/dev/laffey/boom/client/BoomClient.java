package dev.laffey.boom.client;

import dev.laffey.boom.Boom;
import dev.laffey.boom.BoomConfig;
import dev.laffey.boom.BoomLogic;
import dev.laffey.boom.network.ConfigSyncPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Client-side mirror of the server fuse logic plus the per-render-state white
 * flash and swelling information used by the rendering mixins.
 *
 * <p>The server is authoritative for the configuration: it pushes a
 * {@link ConfigSyncPayload} on join and after every config change. The client
 * only renders with that synced snapshot and recomputes the fuse locally from
 * the entities and players of its own {@link ClientLevel}, following exactly
 * the same rules as {@link BoomLogic}. When no snapshot has been received (for
 * example a server without the mod) no visual effect is shown.</p>
 */
public final class BoomClient implements ClientModInitializer {
	private static final Map<Entity, Integer> FUSES = new WeakHashMap<>();
	private static final Map<Entity, Integer> PREV_FUSES = new WeakHashMap<>();
	private static final Map<EntityRenderState, Float> STATE_FLASH = new WeakHashMap<>();
	private static final Map<EntityRenderState, Float> STATE_SWELL = new WeakHashMap<>();
	private static ClientLevel trackedLevel;
	private static volatile BoomConfig.Data syncedConfig;

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_LEVEL_TICK.register(BoomClient::tickLevel);
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> clear());
		ClientPlayNetworking.registerGlobalReceiver(ConfigSyncPayload.TYPE, (payload, ctx) -> applySyncedConfig(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			syncedConfig = null;
			clear();
		});
		Boom.LOGGER.info("Boom client initialized");
	}

	private static void applySyncedConfig(ConfigSyncPayload payload) {
		BoomConfig.Data data = payload.toData();
		BoomConfig.sanitize(data);
		syncedConfig = data;
		clear();
	}

	private static void tickLevel(ClientLevel level) {
		if (level != trackedLevel) {
			clear();
			trackedLevel = level;
		}

		BoomConfig.Data config = syncedConfig;
		if (config == null || !config.enabled) {
			clear();
			return;
		}

		for (Entity entity : level.entitiesForRendering()) {
			if (entity.isRemoved() || !BoomLogic.canAffect(entity, config)) {
				removeFuse(entity);
				continue;
			}

			float nearest = Float.MAX_VALUE;
			boolean found = false;
			for (AbstractClientPlayer player : level.players()) {
				if (player == entity || !BoomLogic.canTrigger(player, config)) {
					continue;
				}

				float distance = entity.distanceTo(player);
				if (distance <= config.cancelDistance && distance < nearest) {
					nearest = distance;
					found = true;
				}
			}

			int fuse = FUSES.getOrDefault(entity, 0);
			int next = fuse;
			if (found && nearest <= config.triggerDistance) {
				next = fuse + 1;
				if (next >= config.fuseTicks) {
					// Mirrors the server: the fuse ends and resets on this tick.
					removeFuse(entity);
					continue;
				}
			} else if (next > 0) {
				next--;
			}

			if (next <= 0) {
				removeFuse(entity);
			} else {
				PREV_FUSES.put(entity, fuse);
				FUSES.put(entity, next);
			}
		}
	}

	private static void removeFuse(Entity entity) {
		FUSES.remove(entity);
		PREV_FUSES.remove(entity);
	}

	/** Drops all local fuse and render-state data, e.g. on world change. */
	public static void clear() {
		FUSES.clear();
		PREV_FUSES.clear();
		STATE_FLASH.clear();
		STATE_SWELL.clear();
	}

	public static int fuse(Entity entity) {
		return FUSES.getOrDefault(entity, 0);
	}

	/**
	 * Blinking white overlay for an armed entity. The blink phase toggles every
	 * three ticks and the overlay intensifies as the fuse runs out.
	 */
	public static float flashOverlay(int fuse, int ageTicks) {
		BoomConfig.Data config = syncedConfig;
		if (config == null || fuse <= 0 || config.fuseTicks <= 0) {
			return 0.0F;
		}

		float progress = clamp01(fuse / (float) config.fuseTicks);
		boolean blink = ((ageTicks / 3) & 1) == 0;
		return clamp01(progress * (blink ? 1.0F : 0.45F));
	}

	/** Smooth swelling progress in [0, 1] for an armed entity. */
	public static float swell(Entity entity, float partialTick) {
		BoomConfig.Data config = syncedConfig;
		if (config == null || config.fuseTicks <= 0) {
			return 0.0F;
		}

		int fuse = FUSES.getOrDefault(entity, 0);
		if (fuse <= 0) {
			return 0.0F;
		}

		int previous = PREV_FUSES.getOrDefault(entity, fuse);
		float interpolated = Mth.lerp(partialTick, (float) previous, (float) fuse);
		return clamp01(interpolated / config.fuseTicks);
	}

	/**
	 * Horizontal swelling scale using the vanilla creeper formula
	 * ({@code CreeperRenderer#scale}).
	 */
	public static float swellScaleXZ(float swelling) {
		float wobble = 1.0F + Mth.sin(swelling * 100.0F) * swelling * 0.01F;
		float eased = clamp01(swelling);
		eased *= eased;
		eased *= eased;
		return (1.0F + eased * 0.4F) * wobble;
	}

	/** Vertical swelling scale using the vanilla creeper formula. */
	public static float swellScaleY(float swelling) {
		float wobble = 1.0F + Mth.sin(swelling * 100.0F) * swelling * 0.01F;
		float eased = clamp01(swelling);
		eased *= eased;
		eased *= eased;
		return (1.0F + eased * 0.1F) / wobble;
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

	public static float swellForState(EntityRenderState state) {
		Float swell = STATE_SWELL.get(state);
		return swell == null ? 0.0F : swell;
	}

	public static void setSwell(EntityRenderState state, float swell) {
		if (swell > 0.0F) {
			STATE_SWELL.put(state, swell);
		} else {
			STATE_SWELL.remove(state);
		}
	}

	/**
	 * Flash for entities that render no geometry at all (particle-only entities
	 * such as the area effect cloud): white puffs inside the entity bounds.
	 * Particle-only entities keep the original flash-only effect without
	 * swelling.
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
