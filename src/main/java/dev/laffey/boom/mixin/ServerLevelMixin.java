package dev.laffey.boom.mixin;

import dev.laffey.boom.BoomLogic;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks the server entity tick instead of {@code Entity#tick()} so entities
 * whose own tick does not call {@code super.tick()} are covered as well.
 * The injection runs after the entity finished its own tick, so an entity
 * that is removed by the explosion is never ticked again; entities that
 * survive the self-damage keep ticking and may be primed again after the fuse
 * resets.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
	@Inject(method = "tickNonPassenger", at = @At("TAIL"))
	private void boom$tickNonPassenger(Entity entity, CallbackInfo ci) {
		BoomLogic.tick(entity);
	}

	@Inject(method = "tickPassenger", at = @At("TAIL"))
	private void boom$tickPassenger(Entity vehicle, Entity passenger, CallbackInfo ci) {
		BoomLogic.tick(passenger);
	}
}
