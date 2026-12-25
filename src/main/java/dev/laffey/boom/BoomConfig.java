package dev.laffey.boom;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;

public final class BoomConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("boom.json");
	private static final Path TEMP_PATH = PATH.resolveSibling("boom.json.tmp");
	private static final Path BROKEN_PATH = PATH.resolveSibling("boom.json.broken");
	private static final double DEFAULT_TRIGGER_DISTANCE = 3.0D;
	private static final double DEFAULT_CANCEL_DISTANCE = 7.0D;
	private static final float DEFAULT_EXPLOSION_POWER = 3.0F;
	private static volatile Data data = new Data();

	private BoomConfig() {
	}

	/**
	 * Loads the config file, keeping the current snapshot if the file is broken.
	 *
	 * @return {@code true} when the config was loaded (or created), {@code false}
	 *         when the file was unreadable and the current config was kept
	 */
	public static synchronized boolean load() {
		if (!Files.isRegularFile(PATH)) {
			data = new Data();
			save();
			return true;
		}

		Data loaded;
		try (Reader reader = Files.newBufferedReader(PATH)) {
			JsonElement tree = JsonParser.parseReader(reader);
			if (tree == null || !tree.isJsonObject() || !hasValidFieldTypes(tree.getAsJsonObject())) {
				backupBroken(null);
				return false;
			}
			loaded = GSON.fromJson(tree, Data.class);
		} catch (IOException | JsonParseException | IllegalArgumentException exception) {
			backupBroken(exception);
			return false;
		}

		if (loaded == null) {
			backupBroken(null);
			return false;
		}

		Data before = copy(loaded);
		sanitize(loaded);
		data = loaded;
		if (!sameValues(before, loaded)) {
			save();
		}
		return true;
	}

	/** Rejects JSON values whose type does not match the config field, e.g. {@code "enabled":"false"}. */
	private static boolean hasValidFieldTypes(JsonObject object) {
		for (String field : new String[]{"enabled", "breakBlocks", "triggerOnCreative", "explodeDroppedItems", "explodePlayers"}) {
			JsonElement element = object.get(field);
			if (element != null && !(element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean())) {
				return false;
			}
		}
		for (String field : new String[]{"triggerDistance", "cancelDistance", "explosionPower", "fuseTicks"}) {
			JsonElement element = object.get(field);
			if (element != null && !(element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber())) {
				return false;
			}
		}
		return true;
	}

	/** Moves a broken config aside without overwriting it and keeps the current snapshot. */
	private static void backupBroken(Throwable cause) {
		try {
			Files.move(PATH, BROKEN_PATH, StandardCopyOption.REPLACE_EXISTING);
			if (cause != null) {
				Boom.LOGGER.warn("Failed to read {}, keeping current config; backed up broken file to {}", PATH, BROKEN_PATH, cause);
			} else {
				Boom.LOGGER.warn("Failed to read {}, keeping current config; backed up broken file to {}", PATH, BROKEN_PATH);
			}
		} catch (IOException | RuntimeException exception) {
			Boom.LOGGER.warn("Failed to read {}, keeping current config; could not back up broken file to {}", PATH, BROKEN_PATH, exception);
		}
	}

	/** Clamps values into sane ranges; also used by {@code /boom set}. */
	public static void sanitize(Data config) {
		if (!Double.isFinite(config.triggerDistance)) {
			Boom.LOGGER.warn("boom.triggerDistance is not finite ({}), falling back to {}", config.triggerDistance, DEFAULT_TRIGGER_DISTANCE);
			config.triggerDistance = DEFAULT_TRIGGER_DISTANCE;
		}
		if (!Double.isFinite(config.cancelDistance)) {
			Boom.LOGGER.warn("boom.cancelDistance is not finite ({}), falling back to {}", config.cancelDistance, DEFAULT_CANCEL_DISTANCE);
			config.cancelDistance = DEFAULT_CANCEL_DISTANCE;
		}
		if (!Float.isFinite(config.explosionPower)) {
			Boom.LOGGER.warn("boom.explosionPower is not finite ({}), falling back to {}", config.explosionPower, DEFAULT_EXPLOSION_POWER);
			config.explosionPower = DEFAULT_EXPLOSION_POWER;
		}
		config.triggerDistance = Math.max(0.5D, config.triggerDistance);
		config.cancelDistance = Math.max(config.triggerDistance + 1.0D, config.cancelDistance);
		config.fuseTicks = Math.max(1, config.fuseTicks);
		config.explosionPower = Math.max(0.0F, config.explosionPower);
	}

	/** Writes the current snapshot atomically, never truncating the live file on failure. */
	public static synchronized void save() {
		try {
			Files.createDirectories(PATH.getParent());
			Data snapshot = data;
			try (Writer writer = Files.newBufferedWriter(TEMP_PATH)) {
				GSON.toJson(snapshot, writer);
			}
			try {
				Files.move(TEMP_PATH, PATH, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException exception) {
				Files.move(TEMP_PATH, PATH, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException | RuntimeException exception) {
			try {
				Files.deleteIfExists(TEMP_PATH);
			} catch (IOException deleteException) {
				exception.addSuppressed(deleteException);
			}
			Boom.LOGGER.warn("Failed to write {}", PATH, exception);
		}
	}

	/** Returns the current immutable snapshot; callers must not mutate it. */
	public static Data get() {
		return data;
	}

	/**
	 * Copies the current snapshot, applies the mutator, sanitizes the copy and
	 * publishes it before saving.
	 */
	public static synchronized void update(Consumer<Data> mutator) {
		Data next = copy(data);
		mutator.accept(next);
		sanitize(next);
		data = next;
		save();
	}

	/** Creates an independent copy of the given config snapshot. */
	public static Data copy(Data source) {
		Data copy = new Data();
		copy.enabled = source.enabled;
		copy.triggerDistance = source.triggerDistance;
		copy.cancelDistance = source.cancelDistance;
		copy.fuseTicks = source.fuseTicks;
		copy.explosionPower = source.explosionPower;
		copy.breakBlocks = source.breakBlocks;
		copy.triggerOnCreative = source.triggerOnCreative;
		copy.explodeDroppedItems = source.explodeDroppedItems;
		copy.explodePlayers = source.explodePlayers;
		return copy;
	}

	private static boolean sameValues(Data left, Data right) {
		return left.enabled == right.enabled
				&& Double.compare(left.triggerDistance, right.triggerDistance) == 0
				&& Double.compare(left.cancelDistance, right.cancelDistance) == 0
				&& left.fuseTicks == right.fuseTicks
				&& Float.compare(left.explosionPower, right.explosionPower) == 0
				&& left.breakBlocks == right.breakBlocks
				&& left.triggerOnCreative == right.triggerOnCreative
				&& left.explodeDroppedItems == right.explodeDroppedItems
				&& left.explodePlayers == right.explodePlayers;
	}

	public static final class Data {
		public boolean enabled = true;
		/** Distance (blocks) at which an entity starts priming. */
		public double triggerDistance = DEFAULT_TRIGGER_DISTANCE;
		/** Search radius (blocks) for triggering players; must be >= triggerDistance. */
		public double cancelDistance = DEFAULT_CANCEL_DISTANCE;
		/** Ticks between priming and the explosion, like the creeper fuse. */
		public int fuseTicks = 30;
		/** Explosion radius, like the vanilla creeper. */
		public float explosionPower = DEFAULT_EXPLOSION_POWER;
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
