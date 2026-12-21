package dev.voicesorcery.client.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.ResourceHandle;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;

import dev.voicesorcery.client.render.vfx.ActiveSpellVfxClient;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;

import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs the VoiceSorcery world VFX draw (and vanilla offscreen bloom composite)
 * at the end of the late-debug framegraph pass, after clouds and weather. In
 * 1.21.11 clouds are a separate framegraph pass executed after the main pass;
 * translucent spell geometry drawn in the main pass (AFTER_ENTITIES) was
 * blended over by clouds even though the spell was in front of them.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererLatePassMixin {
	@Unique
	private static final Logger VOICESORCERY$LOGGER =
			LoggerFactory.getLogger("voicesorcery-vfx");
	@Unique
	private static boolean voicesorcery$latePassWarned;

	@Inject(
			method = "method_75413(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"
					+ "Lcom/mojang/blaze3d/resource/ResourceHandle;"
					+ "Lnet/minecraft/client/renderer/state/CameraRenderState;"
					+ "Lorg/joml/Matrix4f;)V",
			at = @At("TAIL"))
	private void voicesorcery$renderSpellVfxLate(GpuBufferSlice fog, ResourceHandle<?> targetHandle,
			CameraRenderState cameraState, Matrix4f projection, CallbackInfo ci) {
		if (targetHandle == null) {
			return;
		}
		RenderTarget target;
		try {
			Object resource = targetHandle.get();
			if (!(resource instanceof RenderTarget renderTarget)) {
				return;
			}
			target = renderTarget;
		} catch (RuntimeException failure) {
			return;
		}
		GpuTextureView previousColor = RenderSystem.outputColorTextureOverride;
		GpuTextureView previousDepth = RenderSystem.outputDepthTextureOverride;
		try {
			RenderSystem.outputColorTextureOverride = target.getColorTextureView();
			RenderSystem.outputDepthTextureOverride = target.getDepthTextureView();
			ActiveSpellVfxClient.renderLatePass();
		} catch (Throwable failure) {
			if (!voicesorcery$latePassWarned) {
				voicesorcery$latePassWarned = true;
				VOICESORCERY$LOGGER.warn("VoiceSorcery late VFX pass failed; skipping late pass: {}",
						failure.toString(), failure);
			}
		} finally {
			RenderSystem.outputColorTextureOverride = previousColor;
			RenderSystem.outputDepthTextureOverride = previousDepth;
		}
	}
}
