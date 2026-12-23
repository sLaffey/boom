package dev.laffey.boom.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.function.Function;

/**
 * Wraps a {@link SubmitNodeCollector} and forces the vanilla "white overlay"
 * coordinates onto every piece of geometry an entity renderer submits.
 *
 * <p>This is the same mechanism the primed creeper uses: the white overlay is
 * encoded in the overlay coordinates ({@link OverlayTexture#u(float)} carries
 * the white progress), so the flash follows the actual model, item quads and
 * custom geometry instead of the collision box.</p>
 */
public final class BoomOverlayCollector implements SubmitNodeCollector {
	private final OrderedSubmitNodeCollector delegate;
	private final SubmitNodeCollector source;
	private final int overlay;
	private boolean geometry;

	public BoomOverlayCollector(SubmitNodeCollector delegate, float flash) {
		this(delegate, delegate, OverlayTexture.pack(Math.max(0.0F, Math.min(1.0F, flash)), false));
	}

	private BoomOverlayCollector(OrderedSubmitNodeCollector delegate, SubmitNodeCollector source, int overlay) {
		this.delegate = delegate;
		this.source = source;
		this.overlay = overlay;
	}

	/** Whether the renderer submitted any geometry through this collector. */
	public boolean hasGeometry() {
		return geometry;
	}

	@Override
	public OrderedSubmitNodeCollector order(int order) {
		OrderedSubmitNodeCollector ordered = source != null ? source.order(order) : delegate;
		return new BoomOverlayCollector(ordered, null, overlay);
	}

	@Override
	public void submitShadow(PoseStack poseStack, float strength, List<EntityRenderState.ShadowPiece> pieces) {
		delegate.submitShadow(poseStack, strength, pieces);
	}

	@Override
	public void submitNameTag(PoseStack poseStack, Vec3 position, int light, Component name, boolean seeThrough,
			int backgroundColor, CameraRenderState camera) {
		delegate.submitNameTag(poseStack, position, light, name, seeThrough, backgroundColor, camera);
	}

	@Override
	public void submitText(PoseStack poseStack, float x, float y, FormattedCharSequence text, boolean seeThrough,
			Font.DisplayMode mode, int backgroundColor, int light, int a, int b) {
		delegate.submitText(poseStack, x, y, text, seeThrough, mode, backgroundColor, light, a, b);
	}

	@Override
	public void submitTextBackground(PoseStack poseStack, float x, float y, float width, float height, int color,
			Font.DisplayMode mode, int light) {
		delegate.submitTextBackground(poseStack, x, y, width, height, color, mode, light);
	}

	@Override
	public void submitFlame(PoseStack poseStack, EntityRenderState state, Quaternionf rotation) {
		delegate.submitFlame(poseStack, state, rotation);
	}

	@Override
	public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState state) {
		delegate.submitLeash(poseStack, state);
	}

	@Override
	public <S> void submitModel(Model<? super S> model, S state, PoseStack poseStack, RenderType renderType,
			int light, int overlay, int color, UvMapping uvMapping, int outlineColor) {
		geometry = true;
		delegate.submitModel(model, state, poseStack, renderType, light, this.overlay, color, uvMapping, outlineColor);
	}

	@Override
	public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack poseStack, RenderType renderType,
			int light, int overlay, int color, ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
		geometry = true;
		delegate.submitCrumblingOverlay(model, state, poseStack, renderType, light, this.overlay, color, crumblingOverlay);
	}

	@Override
	public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState state, int light) {
		geometry = true;
		delegate.submitMovingBlock(poseStack, state, light);
	}

	@Override
	public void submitBlockModel(PoseStack poseStack, RenderType renderType, List<BlockStateModelPart> parts,
			int[] lightmap, int light, int overlay, int outlineColor) {
		geometry = true;
		delegate.submitBlockModel(poseStack, renderType, parts, lightmap, light, this.overlay, outlineColor);
	}

	/**
	 * Fabric Renderer API overload used by {@code BlockModelRenderState} for
	 * Indigo meshes (e.g. item frames). Without this override the interface's
	 * default implementation drops the mesh and the geometry disappears.
	 */
	@Override
	public void submitBlockModel(PoseStack poseStack, Function<ChunkSectionLayer, RenderType> renderTypeFunction,
			boolean hasTranslucency, List<BlockStateModelPart> parts, Mesh mesh, int[] tintLayers, int light,
			int overlay, int outlineColor) {
		geometry = true;
		delegate.submitBlockModel(poseStack, renderTypeFunction, hasTranslucency, parts, mesh,
				tintLayers, light, this.overlay, outlineColor);
	}

	@Override
	public void submitBreakingBlockModel(PoseStack poseStack, List<BlockStateModelPart> parts, int light, boolean progress) {
		delegate.submitBreakingBlockModel(poseStack, parts, light, progress);
	}

	@Override
	public void submitBreakingBlockModel(PoseStack poseStack, List<BlockStateModelPart> parts, Mesh mesh,
			int light, boolean progress) {
		delegate.submitBreakingBlockModel(poseStack, parts, mesh, light, progress);
	}

	@Override
	public void submitShapeOutline(PoseStack poseStack, VoxelShape shape, RenderType renderType, int color, float width,
			boolean throughWalls) {
		delegate.submitShapeOutline(poseStack, shape, renderType, color, width, throughWalls);
	}

	@Override
	public void submitItem(PoseStack poseStack, ItemDisplayContext displayContext, int light, int overlay,
			int outlineColor, int[] tintColors, ItemQuads quads, ItemStackRenderState.FoilType foilType) {
		geometry = true;
		delegate.submitItem(poseStack, displayContext, light, this.overlay, outlineColor, tintColors, quads, foilType);
	}

	@Override
	public void submitItem(PoseStack poseStack, ItemDisplayContext displayContext, int light, int overlay,
			int outlineColor, int[] tintColors, ItemQuads quads, Mesh mesh,
			ItemStackRenderState.FoilType foilType) {
		geometry = true;
		delegate.submitItem(poseStack, displayContext, light, this.overlay, outlineColor, tintColors,
				quads, mesh, foilType);
	}

	@Override
	public void submitCustomGeometry(PoseStack poseStack, RenderType renderType, SubmitNodeCollector.CustomGeometryRenderer renderer) {
		geometry = true;
		delegate.submitCustomGeometry(poseStack, renderType, (pose, consumer) -> renderer.render(pose, wrap(consumer)));
	}

	@Override
	public void submitQuadParticleGroup(QuadParticleRenderState state) {
		delegate.submitQuadParticleGroup(state);
	}

	@Override
	public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState camera, boolean visible) {
		delegate.submitGizmoPrimitives(group, camera, visible);
	}

	/** Rewrites {@code setOverlay(int)} calls so custom geometry flashes as well. */
	private VertexConsumer wrap(VertexConsumer consumer) {
		return (VertexConsumer) Proxy.newProxyInstance(
				BoomOverlayCollector.class.getClassLoader(),
				new Class<?>[]{VertexConsumer.class},
				(proxy, method, args) -> {
					Object[] arguments = args;
					if ("setOverlay".equals(method.getName()) && arguments != null && arguments.length == 1
							&& arguments[0] instanceof Integer) {
						arguments = new Object[]{overlay};
					}

					try {
						Object result = method.invoke(consumer, arguments);
						return result == consumer ? proxy : result;
					} catch (InvocationTargetException exception) {
						throw exception.getCause();
					}
				});
	}
}
