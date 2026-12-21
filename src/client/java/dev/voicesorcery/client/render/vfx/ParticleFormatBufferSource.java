package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.jetbrains.annotations.Nullable;

/**
 * Wraps a {@link MultiBufferSource} so Iris particle-format spell render types
 * receive a {@link ParticleFormatVertexConsumer}. All other render types keep
 * their original consumer untouched.
 */
final class ParticleFormatBufferSource implements MultiBufferSource {
	private final MultiBufferSource delegate;

	ParticleFormatBufferSource(@Nullable MultiBufferSource delegate) {
		this.delegate = delegate;
	}

	@Override
	public @Nullable VertexConsumer getBuffer(RenderType type) {
		if (delegate == null || type == null) {
			return null;
		}
		VertexConsumer raw = delegate.getBuffer(type);
		return SpellRenderPipelines.adaptConsumerFor(type, raw);
	}
}
