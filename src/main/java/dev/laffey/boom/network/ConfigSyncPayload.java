package dev.laffey.boom.network;

import dev.laffey.boom.Boom;
import dev.laffey.boom.BoomConfig;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Clientbound snapshot of {@link BoomConfig.Data} sent by the server so that
 * install clients render the authoritative server configuration.
 */
public record ConfigSyncPayload(
		boolean enabled,
		double triggerDistance,
		double cancelDistance,
		int fuseTicks,
		float explosionPower,
		boolean breakBlocks,
		boolean triggerOnCreative,
		boolean explodeDroppedItems,
		boolean explodePlayers) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<ConfigSyncPayload> TYPE =
			new CustomPacketPayload.Type<>(Boom.id("config_sync"));

	public static final StreamCodec<RegistryFriendlyByteBuf, ConfigSyncPayload> STREAM_CODEC =
			StreamCodec.composite(
					ByteBufCodecs.BOOL, ConfigSyncPayload::enabled,
					ByteBufCodecs.DOUBLE, ConfigSyncPayload::triggerDistance,
					ByteBufCodecs.DOUBLE, ConfigSyncPayload::cancelDistance,
					ByteBufCodecs.VAR_INT, ConfigSyncPayload::fuseTicks,
					ByteBufCodecs.FLOAT, ConfigSyncPayload::explosionPower,
					ByteBufCodecs.BOOL, ConfigSyncPayload::breakBlocks,
					ByteBufCodecs.BOOL, ConfigSyncPayload::triggerOnCreative,
					ByteBufCodecs.BOOL, ConfigSyncPayload::explodeDroppedItems,
					ByteBufCodecs.BOOL, ConfigSyncPayload::explodePlayers,
					ConfigSyncPayload::new);

	public ConfigSyncPayload(BoomConfig.Data data) {
		this(data.enabled, data.triggerDistance, data.cancelDistance, data.fuseTicks,
				data.explosionPower, data.breakBlocks, data.triggerOnCreative,
				data.explodeDroppedItems, data.explodePlayers);
	}

	/** Converts this payload into an independent config data object. */
	public BoomConfig.Data toData() {
		BoomConfig.Data data = new BoomConfig.Data();
		data.enabled = enabled;
		data.triggerDistance = triggerDistance;
		data.cancelDistance = cancelDistance;
		data.fuseTicks = fuseTicks;
		data.explosionPower = explosionPower;
		data.breakBlocks = breakBlocks;
		data.triggerOnCreative = triggerOnCreative;
		data.explodeDroppedItems = explodeDroppedItems;
		data.explodePlayers = explodePlayers;
		return data;
	}

	@Override
	public CustomPacketPayload.Type<ConfigSyncPayload> type() {
		return TYPE;
	}

	/** Registers the clientbound play payload type. Call from the common initializer. */
	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(TYPE, STREAM_CODEC);
	}
}
