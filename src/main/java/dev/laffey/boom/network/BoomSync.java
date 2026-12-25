package dev.laffey.boom.network;

import dev.laffey.boom.Boom;
import dev.laffey.boom.BoomConfig;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server-side entry points that push the authoritative configuration to
 * clients that registered the sync channel.
 *
 * <p>{@link #register()} sends the current snapshot when a player joins;
 * {@link #broadcast(MinecraftServer)} is called after every config change.</p>
 */
public final class BoomSync {
	private BoomSync() {
	}

	/** Sends the current config to every joining player that can receive it. */
	public static void register() {
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> sendIfPossible(handler.player));
	}

	/** Sends the current config snapshot to every online player that can receive it. */
	public static void broadcast(MinecraftServer server) {
		if (server == null) {
			return;
		}

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			sendIfPossible(player);
		}
	}

	private static void sendIfPossible(ServerPlayer player) {
		if (player == null) {
			return;
		}

		try {
			if (ServerPlayNetworking.canSend(player, ConfigSyncPayload.TYPE)) {
				ServerPlayNetworking.send(player, new ConfigSyncPayload(BoomConfig.get()));
			}
		} catch (RuntimeException exception) {
			// A player that is disconnecting can race with the broadcast; skip it.
			Boom.LOGGER.debug("Skipped boom config sync for {}", player.getName().getString(), exception);
		}
	}
}
