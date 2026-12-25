package dev.laffey.boom;

import dev.laffey.boom.network.BoomSync;
import dev.laffey.boom.network.ConfigSyncPayload;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Boom implements ModInitializer {
	public static final String MOD_ID = "boom";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		BoomConfig.load();
		ConfigSyncPayload.register();
		BoomSync.register();
		BoomCommand.register();
		LOGGER.info("Boom initialized");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
