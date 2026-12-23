package dev.laffey.boom;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Builds the death message for a player killed by an explosion that boom
 * triggered.
 *
 * <p>Vanilla only names the exploding entity when the damage type is
 * PLAYER_EXPLOSION, i.e. when the source is a living entity; for every other
 * entity the message falls back to "blew up" without any source. Boom always
 * names what exploded, reusing the vanilla wording of
 * {@code death.attack.explosion.player} so it reads exactly like being blown
 * up by a creeper and stays translated in every language.</p>
 */
public final class BoomDeathMessage {
	private static final String KEY = "death.attack.explosion.player";
	private static final String KEY_WITH_ITEM = "death.attack.explosion.player.item";

	private BoomDeathMessage() {
	}

	public static Component build(Player victim, Entity killer) {
		Component killerName = killer.getDisplayName();
		ItemStack weapon = killer instanceof LivingEntity living ? living.getMainHandItem() : ItemStack.EMPTY;

		if (!weapon.isEmpty() && weapon.has(DataComponents.CUSTOM_NAME)) {
			return Component.translatable(KEY_WITH_ITEM, victim.getDisplayName(), killerName, weapon.getDisplayName());
		}

		return Component.translatable(KEY, victim.getDisplayName(), killerName);
	}
}
