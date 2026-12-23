package dev.laffey.boom.client.mixin;

import dev.laffey.boom.client.BoomClient;
import net.minecraft.client.renderer.entity.CreeperRenderer;
import net.minecraft.client.renderer.entity.state.CreeperRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla {@code CreeperRenderer} overrides {@code getWhiteOverlayProgress}, so
 * the base-class mixin would not run for creepers; inject into the override too
 * so armed creepers flash white as well.
 */
@Mixin(CreeperRenderer.class)
public abstract class CreeperRendererMixin {
	@Inject(method = "getWhiteOverlayProgress(Lnet/minecraft/client/renderer/entity/state/CreeperRenderState;)F", at = @At("HEAD"), cancellable = true)
	private void boom$getWhiteOverlayProgress(CreeperRenderState state, CallbackInfoReturnable<Float> cir) {
		float flash = BoomClient.flashForState(state);
		if (flash > 0.0F) {
			cir.setReturnValue(flash);
		}
	}
}
