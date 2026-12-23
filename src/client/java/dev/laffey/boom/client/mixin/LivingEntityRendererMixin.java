package dev.laffey.boom.client.mixin;

import dev.laffey.boom.client.BoomClient;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Feeds the local blink/flash progress into the vanilla white overlay, the same
 * way the primed vanilla creeper turns white.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {
	@Inject(method = "getWhiteOverlayProgress(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)F", at = @At("HEAD"), cancellable = true)
	private void boom$getWhiteOverlayProgress(LivingEntityRenderState state, CallbackInfoReturnable<Float> cir) {
		float flash = BoomClient.flashForState(state);
		if (flash > 0.0F) {
			cir.setReturnValue(flash);
		}
	}
}
