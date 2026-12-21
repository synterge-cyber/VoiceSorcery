package dev.voicesorcery.client.render.vfx;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Minimal {@link SubmitNodeCollector} adapter that executes GeckoLib 5.4.7
 * {@code submitCustomGeometry} calls immediately against a
 * {@link MultiBufferSource}. This lets {@link SpellGeckoRenderer} draw through
 * the vanilla world buffer source or through {@link SpellBloomRenderer}'s
 * offscreen capture buffer source while still using the real GeoRenderer API.
 */
final class ImmediateSubmitCollector implements SubmitNodeCollector {
	private final MultiBufferSource buffers;

	ImmediateSubmitCollector(MultiBufferSource buffers) {
		this.buffers = buffers;
	}

	@Override
	public OrderedSubmitNodeCollector order(int order) {
		return this;
	}

	@Override
	public void submitCustomGeometry(PoseStack poseStack, RenderType renderType,
			SubmitNodeCollector.CustomGeometryRenderer renderer) {
		if (poseStack == null || renderType == null || renderer == null || buffers == null) {
			return;
		}
		VertexConsumer consumer = buffers.getBuffer(renderType);
		if (consumer == null) {
			return;
		}
		renderer.render(poseStack.last().copy(), consumer);
	}

	@Override
	public void submitShadow(PoseStack poseStack, float radius, List<EntityRenderState.ShadowPiece> pieces) {
	}

	@Override
	public void submitNameTag(PoseStack poseStack, Vec3 position, int backgroundColor, Component text,
			boolean transparent, int light, double distance, CameraRenderState cameraState) {
	}

	@Override
	public void submitText(PoseStack poseStack, float x, float y, FormattedCharSequence text, boolean shadow,
			Font.DisplayMode displayMode, int light, int color, int backgroundColor, int alpha) {
	}

	@Override
	public void submitFlame(PoseStack poseStack, EntityRenderState renderState, Quaternionf rotation) {
	}

	@Override
	public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState leashState) {
	}

	@Override
	public <S> void submitModel(Model<? super S> model, S state, PoseStack poseStack, RenderType renderType,
			int light, int overlay, int color, TextureAtlasSprite sprite, int outlineColor,
			ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
	}

	@Override
	public void submitModelPart(ModelPart part, PoseStack poseStack, RenderType renderType,
			int light, int overlay, TextureAtlasSprite sprite, boolean skipCulling, boolean skipLighting,
			int outlineColor, ModelFeatureRenderer.CrumblingOverlay crumblingOverlay, int sortedIndex) {
	}

	@Override
	public void submitBlock(PoseStack poseStack, BlockState state, int light, int overlay, int color) {
	}

	@Override
	public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState state) {
	}

	@Override
	public void submitBlockModel(PoseStack poseStack, RenderType renderType, BlockStateModel model,
			float x, float y, float z, int light, int overlay, int color) {
	}

	@Override
	public void submitItem(PoseStack poseStack, ItemDisplayContext displayContext, int light, int overlay,
			int color, int[] seed, List<BakedQuad> quads, RenderType renderType,
			ItemStackRenderState.FoilType foilType) {
	}

	@Override
	public void submitParticleGroup(SubmitNodeCollector.ParticleGroupRenderer particleGroupRenderer) {
	}
}
