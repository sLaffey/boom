package dev.laffey.boom.mixin;

import dev.laffey.boom.BoomDeathMessage;
import dev.laffey.boom.BoomLogic;
import net.minecraft.network.chat.Component;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Names the exploding entity in the death message of players killed by an
 * explosion boom triggered.
 *
 * <p>Vanilla only names the source for living entities (PLAYER_EXPLOSION) and
 * prints a bare "blew up" for everything else, so boom overrides the message
 * for its own explosions only. Vanilla explosions (TNT, creepers) keep their
 * own messages.</p>
 */
@Mixin(DamageSource.class)
public abstract class DamageSourceMixin {
	@Inject(method = "getLocalizedDeathMessage", at = @At("HEAD"), cancellable = true)
	private void boom$deathMessage(LivingEntity victim, CallbackInfoReturnable<Component> cir) {
		if (!(victim instanceof Player player)) {
			return;
		}

		DamageSource source = (DamageSource) (Object) this;
		if (!source.is(DamageTypes.EXPLOSION) && !source.is(DamageTypes.PLAYER_EXPLOSION)) {
			return;
		}

		Entity killer = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
		if (killer == null || killer instanceof Player || !BoomLogic.isBoomExplosion(killer)) {
			return;
		}

		cir.setReturnValue(BoomDeathMessage.build(player, killer));
	}
}
