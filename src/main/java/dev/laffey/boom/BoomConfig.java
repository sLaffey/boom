package dev.laffey.boom;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

public final class BoomConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("boom.json");
	private static Data data = new Data();

	private BoomConfig() {
	}

	public static void load() {
		if (Files.isRegularFile(PATH)) {
			try (Reader reader = Files.newBufferedReader(PATH)) {
				Data loaded = GSON.fromJson(reader, Data.class);
				if (loaded != null) {
					data = loaded;
				}
			} catch (IOException | JsonParseException exception) {
				Boom.LOGGER.warn("Failed to read {}, using defaults", PATH, exception);
				data = new Data();
			}
		}

		sanitize(data);
		save();
	}

	/** Clamps values into sane ranges; also used by {@code /boom set}. */
	public static void sanitize(Data config) {
		config.triggerDistance = Math.max(0.5D, config.triggerDistance);
		config.cancelDistance = Math.max(config.triggerDistance + 1.0D, config.cancelDistance);
		config.fuseTicks = Math.max(1, config.fuseTicks);
		config.explosionPower = Math.max(0.0F, config.explosionPower);
	}

	public static void save() {
		try {
			Files.createDirectories(PATH.getParent());
			try (Writer writer = Files.newBufferedWriter(PATH)) {
				GSON.toJson(data, writer);
			}
		} catch (IOException exception) {
			Boom.LOGGER.warn("Failed to write {}", PATH, exception);
		}
	}

	public static Data get() {
		return data;
	}

	public static final class Data {
		public boolean enabled = true;
		/** Distance (blocks) at which an entity starts priming. */
		public double triggerDistance = 3.0D;
		/** Search radius (blocks) for triggering players; must be >= triggerDistance. */
		public double cancelDistance = 7.0D;
		/** Ticks between priming and the explosion, like the creeper fuse. */
		public int fuseTicks = 30;
		/** Explosion radius, like the vanilla creeper. */
		public float explosionPower = 3.0F;
		/** Whether the explosion destroys blocks (gamerule mobGriefing still applies). */
		public boolean breakBlocks = true;
		/** Whether creative-mode players trigger entities as well. */
		public boolean triggerOnCreative = false;
		/** Whether dropped item entities also prime and explode. */
		public boolean explodeDroppedItems = false;
		/** Whether players prime and explode when they come close to each other. */
		public boolean explodePlayers = false;
	}
}
