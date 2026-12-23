package dev.laffey.boom.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.laffey.boom.client.BoomClient;
import dev.laffey.boom.client.BoomOverlayCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies the flash and swelling at the dispatcher level so it covers every
 * renderer, including ones that submit their geometry without calling
 * {@code EntityRenderer#submit}.
 *
 * <p>The flash is applied through the vanilla white-overlay coordinates on the
 * submitted geometry, so it follows the rendered model / item quads instead of
 * the collision box. The swelling scales the pose stack around the entity's
 * feet using the vanilla creeper formula. Entities that submit no geometry at
 * all (for example the area effect cloud, which is drawn purely with
 * particles) get white particles instead.</p>
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
	private static final String SUBMIT_DESC = "submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V";
	private static final String RENDERER_SUBMIT = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";
	private static final ThreadLocal<BoomOverlayCollector> BOOM_CURRENT = new ThreadLocal<>();

	@Inject(method = "extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
			at = @At("RETURN"))
	private void boom$extractEntity(Entity entity, float partialTick, CallbackInfoReturnable<EntityRenderState> cir) {
		EntityRenderState state = cir.getReturnValue();
		if (state == null) {
			return;
		}

		int fuse = BoomClient.fuse(entity);
		if (fuse > 0 && !(entity instanceof Player)) {
			float overlay = BoomClient.flashOverlay(fuse, entity.tickCount);
			BoomClient.setFlash(state, overlay);
			BoomClient.setSwell(state, BoomClient.swell(entity, partialTick));
			if (overlay > 0.0F) {
				// Pulsing white glow outline; appearsGlowing() is outlineColor != NO_OUTLINE.
				int channel = (int) (255.0F * (0.55F + 0.45F * overlay));
				channel = Math.max(0, Math.min(255, channel));
				state.outlineColor = 0xFF000000 | (channel << 16) | (channel << 8) | channel;
			}
		} else {
			BoomClient.setFlash(state, 0.0F);
			BoomClient.setSwell(state, 0.0F);
		}
	}

	@ModifyVariable(method = SUBMIT_DESC, at = @At("HEAD"), argsOnly = true)
	private SubmitNodeCollector boom$wrapCollector(SubmitNodeCollector collector, EntityRenderState state,
			CameraRenderState camera, double x, double y, double z, PoseStack poseStack, SubmitNodeCollector original) {
		float flash = BoomClient.flashForState(state);
		BoomOverlayCollector wrapper = flash > 0.0F ? new BoomOverlayCollector(collector, flash) : null;
		BOOM_CURRENT.set(wrapper);
		return wrapper != null ? wrapper : collector;
	}

	@Inject(method = SUBMIT_DESC, at = @At(value = "INVOKE", target = RENDERER_SUBMIT, shift = At.Shift.BEFORE))
	private void boom$beforeRendererSubmit(EntityRenderState state, CameraRenderState camera,
			double x, double y, double z, PoseStack poseStack, SubmitNodeCollector collector, CallbackInfo ci) {
		poseStack.pushPose();
		float swell = BoomClient.swellForState(state);
		if (swell > 0.0F) {
			// The dispatcher already translated the stack by renderOffset. Scale around
			// the actual entity origin instead, otherwise renderers that cancel a non-zero
			// render offset (item frames, paintings, ...) get pushed into their wall.
			Vec3 offset = boom$renderOffset(state);
			poseStack.translate(-offset.x, -offset.y, -offset.z);
			float xz = BoomClient.swellScaleXZ(swell);
			float yScale = BoomClient.swellScaleY(swell);
			poseStack.scale(xz, yScale, xz);
			poseStack.translate(offset.x, offset.y, offset.z);
		}
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private Vec3 boom$renderOffset(EntityRenderState state) {
		EntityRenderer renderer = ((EntityRenderDispatcher) (Object) this).getRenderer(state);
		return renderer.getRenderOffset(state);
	}

	@Inject(method = SUBMIT_DESC, at = @At(value = "INVOKE", target = RENDERER_SUBMIT, shift = At.Shift.AFTER))
	private void boom$afterRendererSubmit(EntityRenderState state, CameraRenderState camera,
			double x, double y, double z, PoseStack poseStack, SubmitNodeCollector collector, CallbackInfo ci) {
		poseStack.popPose();
	}

	@Inject(method = SUBMIT_DESC, at = @At("RETURN"))
	private void boom$afterSubmit(EntityRenderState state, CameraRenderState camera, double x, double y, double z,
			PoseStack poseStack, SubmitNodeCollector collector, CallbackInfo ci) {
		BoomOverlayCollector wrapper = BOOM_CURRENT.get();
		BOOM_CURRENT.remove();
		if (wrapper == null || wrapper.hasGeometry()) {
			return;
		}

		// Nothing was submitted (particle-only entities such as the area effect
		// cloud): flash with white particles inside the entity bounds instead.
		BoomClient.spawnFlashParticles(state);
	}
}
