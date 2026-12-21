package dev.voicesorcery.client.render.vfx;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Registers the {@code spell_energy} render pipelines (additive and standard
 * translucent alpha) with 1.21.11's static pipeline registry, binds
 * {@code Sampler0} (primary mask), {@code Sampler1} (secondary mask) and
 * {@code Sampler2} (64x1 color ramp LUT) directly in {@link RenderSetup}, and
 * provides vanilla-shader additive/translucent fallbacks for Iris.
 *
 * <p>Additive Effects use true additive blending ({@code SRC_ALPHA, ONE} for
 * color, {@code ONE, ONE} for alpha), never depth-write and never cull. Their
 * Iris fallback pipelines deliberately use vanilla {@code core/entity} with
 * {@code EMISSIVE}, {@code NO_CARDINAL_LIGHTING} and {@code NO_OVERLAY}, plus
 * the same true additive blend/depth/blob state, so L-mode grayscale mask
 * valleys (RGB 0, alpha 1) contribute exactly zero instead of becoming dark
 * translucent cut-outs.
 *
 * <p>1.21.11 exposes {@code RenderPipelines.register} and
 * {@code RenderType.create} as package-private internals. They are widened by
 * {@code voicesorcery.accesswidener} and called directly so Fabric remaps them
 * correctly to the runtime namespace in production jars (reflection by Mojang
 * name works only in the named dev environment).
 */
public final class SpellRenderPipelines {
	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery-vfx");

	private static final Identifier SHADER_ID = Identifier.fromNamespaceAndPath("voicesorcery", "core/spell_energy");
	private static final Identifier VANILLA_ENTITY_SHADER =
			Identifier.fromNamespaceAndPath("minecraft", "core/entity");
	private static final Identifier ADDITIVE_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_energy_additive");
	private static final Identifier TRANSLUCENT_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_energy_translucent");
	private static final Identifier FALLBACK_ADDITIVE_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_energy_fallback_additive");
	private static final Identifier FALLBACK_TRANSLUCENT_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_energy_fallback_translucent");
	private static final Identifier SOLID_VOXEL_OPAQUE_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_voxel_opaque");
	private static final Identifier SOLID_VOXEL_ADDITIVE_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_voxel_additive");

	// Offscreen bloom post-processing pipelines. All three are zero-UBO:
	// spell_bloom_quad.vsh emits NDC positions from POSITION_TEX vertices and
	// the fragment shaders read only Sampler0 (plus textureSize(Sampler0, 0)).
	public static final Identifier SPELL_BLOOM_BLUR_H_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_bloom_blur_h");
	public static final Identifier SPELL_BLOOM_BLUR_V_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_bloom_blur_v");
	public static final Identifier SPELL_BLOOM_COMPOSITE_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_bloom_composite");
	public static final Identifier SPELL_BLOOM_WIDE_BLUR_H_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_bloom_wide_blur_h");
	public static final Identifier SPELL_BLOOM_WIDE_BLUR_V_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_bloom_wide_blur_v");
	public static final Identifier SPELL_BLOOM_WIDE_COMPOSITE_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_bloom_wide_composite");
	private static final Identifier BLOOM_QUAD_SHADERS =
			Identifier.fromNamespaceAndPath("voicesorcery", "core/spell_bloom_quad");
	private static final Identifier BLOOM_BLUR_H_SHADER =
			Identifier.fromNamespaceAndPath("voicesorcery", "core/spell_bloom_blur_h");
	private static final Identifier BLOOM_BLUR_V_SHADER =
			Identifier.fromNamespaceAndPath("voicesorcery", "core/spell_bloom_blur_v");
	private static final Identifier BLOOM_COMPOSITE_SHADER =
			Identifier.fromNamespaceAndPath("voicesorcery", "core/spell_bloom_composite");

	public static final String SPELL_ADDITIVE_DEFINE = "SPELL_ADDITIVE";
	public static final Identifier BEAM_GRADIENT_TEXTURE =
			Identifier.fromNamespaceAndPath("voicesorcery", "textures/spells/masks/beam_gradient.png");
	public static final Identifier RING_MASK_TEXTURE =
			Identifier.fromNamespaceAndPath("voicesorcery", "textures/spells/masks/ring_mask.png");
	/** Pixel-art atlas locations for the Phase R1 flipbook / shockwave assets. */
	public static final Identifier VFX_BURST_SHEET_TEXTURE =
			Identifier.fromNamespaceAndPath("voicesorcery", "textures/spells/masks/vfx_burst_sheet.png");
	public static final Identifier VFX_SLASH_SHEET_TEXTURE =
			Identifier.fromNamespaceAndPath("voicesorcery", "textures/spells/masks/vfx_slash_sheet.png");
	public static final Identifier VFX_SPARK_SHEET_TEXTURE =
			Identifier.fromNamespaceAndPath("voicesorcery", "textures/spells/masks/vfx_spark_sheet.png");
	public static final Identifier VFX_RING_PIXEL_TEXTURE =
			Identifier.fromNamespaceAndPath("voicesorcery", "textures/spells/masks/vfx_ring_pixel.png");
	public static final int FLIPBOOK_COLUMNS = 4;
	public static final int FLIPBOOK_ROWS = 2;
	public static final int FLIPBOOK_FRAMES = FLIPBOOK_COLUMNS * FLIPBOOK_ROWS;
	/** Soft radial sprite used by the floor bounce decal in Iris fallback mode. */
	public static final Identifier SOFT_GLOW_TEXTURE =
			Identifier.fromNamespaceAndPath("voicesorcery", "textures/vfx/glow.png");
	/**
	 * 1x1 opaque white texture bound to untextured voxel-cube pipelines so
	 * vertex colors drive every face cleanly in vanilla and under Iris.
	 */
	public static final Identifier WHITE_TEXTURE =
			Identifier.fromNamespaceAndPath("voicesorcery", "textures/vfx/white.png");

	/** Ordered 4x4 Bayer thresholds normalized to [0, 1) (matches spell_energy.fsh). */
	private static final float[] BAYER_4X4 = {
			0.0f / 16.0f, 8.0f / 16.0f, 2.0f / 16.0f, 10.0f / 16.0f,
			12.0f / 16.0f, 4.0f / 16.0f, 14.0f / 16.0f, 6.0f / 16.0f,
			3.0f / 16.0f, 11.0f / 16.0f, 1.0f / 16.0f, 9.0f / 16.0f,
			15.0f / 16.0f, 7.0f / 16.0f, 13.0f / 16.0f, 5.0f / 16.0f
	};

	// Iris shaderpacks can replace the entity shader and ignore vertex alpha
	// (for example Bliss sets color alpha to 1.0). The bundled grayscale L-mode
	// masks therefore get RGBA copies under masks/alpha/ whose RGB is white and
	// whose alpha is the mask luminance, so transparency survives the pack.
	private static final String MASK_DIR_PREFIX = "textures/spells/masks/";
	private static final String IRIS_ALPHA_MASK_PREFIX = MASK_DIR_PREFIX + "alpha/";

	/**
	 * Explicit true-additive blend: color is added as {@code src.rgb * src.a}
	 * (so black mask valleys and zero-alpha fades add nothing), destination
	 * alpha is left untouched ({@code ONE, ONE} on the alpha channel).
	 */
	private static final BlendFunction TRUE_ADDITIVE = new BlendFunction(
			SourceFactor.SRC_ALPHA, DestFactor.ONE,
			SourceFactor.ONE, DestFactor.ONE);
	private static final BlendFunction TRANSLUCENT = BlendFunction.TRANSLUCENT;

	private static final Map<String, RenderType> RENDER_TYPE_CACHE = new ConcurrentHashMap<>();

	private static volatile boolean initialized;
	private static volatile boolean pipelinesRegistered;
	private static volatile boolean fallbackPipelinesRegistered;
	private static volatile boolean solidVoxelPipelinesRegistered;
	private static volatile boolean bloomPipelinesRegistered;
	private static @Nullable RenderPipeline additivePipeline;
	private static @Nullable RenderPipeline translucentPipeline;
	private static @Nullable RenderPipeline fallbackAdditivePipeline;
	private static @Nullable RenderPipeline fallbackTranslucentPipeline;
	private static @Nullable RenderPipeline solidVoxelOpaquePipeline;
	private static @Nullable RenderPipeline solidVoxelAdditivePipeline;
	private static @Nullable RenderPipeline bloomBlurHPipeline;
	private static @Nullable RenderPipeline bloomBlurVPipeline;
	private static @Nullable RenderPipeline bloomCompositePipeline;
	private static @Nullable RenderPipeline bloomWideBlurHPipeline;
	private static @Nullable RenderPipeline bloomWideBlurVPipeline;
	private static @Nullable RenderPipeline bloomWideCompositePipeline;

	private SpellRenderPipelines() {
	}

	/** Builds and registers all pipelines once during client initialization. */
	public static synchronized void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		additivePipeline = buildPipeline(ADDITIVE_LOCATION, TRUE_ADDITIVE, true);
		translucentPipeline = buildPipeline(TRANSLUCENT_LOCATION, TRANSLUCENT, false);
		boolean additiveOk = registerPipeline(additivePipeline);
		boolean translucentOk = registerPipeline(translucentPipeline);
		pipelinesRegistered = additiveOk && translucentOk;
		if (pipelinesRegistered) {
			LOGGER.info("Registered VoiceSorcery spell_energy render pipelines (true additive blend)");
		} else {
			LOGGER.warn("Could not register VoiceSorcery spell_energy pipelines; using vanilla fallback render type");
		}

		fallbackAdditivePipeline = buildFallbackPipeline(FALLBACK_ADDITIVE_LOCATION, TRUE_ADDITIVE);
		fallbackTranslucentPipeline = buildFallbackPipeline(FALLBACK_TRANSLUCENT_LOCATION, TRANSLUCENT);
		boolean fallbackAdditiveOk = registerPipeline(fallbackAdditivePipeline);
		boolean fallbackTranslucentOk = registerPipeline(fallbackTranslucentPipeline);
		fallbackPipelinesRegistered = fallbackAdditiveOk && fallbackTranslucentOk;
		if (!fallbackPipelinesRegistered) {
			LOGGER.warn("Could not register VoiceSorcery fallback spell_energy pipelines; using vanilla RenderTypes");
		}

		// Dedicated voxel-cube pipelines: opaque depth-writing + backface culling
		// for MID/EDGE/DARK_CORE cubes, and culled true-additive for CORE cubes.
		// Separate from solidSurfaceRenderType so Beam rings/crystal keep their
		// two-sided cull-free solid surface.
		solidVoxelOpaquePipeline = buildSolidVoxelPipeline(SOLID_VOXEL_OPAQUE_LOCATION, false);
		solidVoxelAdditivePipeline = buildSolidVoxelPipeline(SOLID_VOXEL_ADDITIVE_LOCATION, true);
		boolean opaqueOk = registerPipeline(solidVoxelOpaquePipeline);
		boolean voxelAdditiveOk = registerPipeline(solidVoxelAdditivePipeline);
		solidVoxelPipelinesRegistered = opaqueOk && voxelAdditiveOk;
		if (!solidVoxelPipelinesRegistered) {
			LOGGER.warn("Could not register VoiceSorcery voxel cube pipelines; using entitySolid fallback");
		}

		bloomBlurHPipeline = buildBloomPipeline(SPELL_BLOOM_BLUR_H_LOCATION, BLOOM_BLUR_H_SHADER,
				BLOOM_QUAD_SHADERS, null, null, 0.0f);
		bloomBlurVPipeline = buildBloomPipeline(SPELL_BLOOM_BLUR_V_LOCATION, BLOOM_BLUR_V_SHADER,
				BLOOM_QUAD_SHADERS, null, null, 0.0f);
		bloomCompositePipeline = buildBloomPipeline(SPELL_BLOOM_COMPOSITE_LOCATION, BLOOM_COMPOSITE_SHADER,
				BLOOM_QUAD_SHADERS, BlendFunction.ADDITIVE, "BLOOM_GAIN",
				SpellBloomRenderer.TIGHT_HALF_GAIN);
		bloomWideBlurHPipeline = buildBloomPipeline(SPELL_BLOOM_WIDE_BLUR_H_LOCATION, BLOOM_BLUR_H_SHADER,
				BLOOM_QUAD_SHADERS, null, "BLOOM_SPREAD", SpellBloomRenderer.WIDE_BLUR_SPREAD);
		bloomWideBlurVPipeline = buildBloomPipeline(SPELL_BLOOM_WIDE_BLUR_V_LOCATION, BLOOM_BLUR_V_SHADER,
				BLOOM_QUAD_SHADERS, null, "BLOOM_SPREAD", SpellBloomRenderer.WIDE_BLUR_SPREAD);
		bloomWideCompositePipeline = buildBloomPipeline(SPELL_BLOOM_WIDE_COMPOSITE_LOCATION,
				BLOOM_COMPOSITE_SHADER, BLOOM_QUAD_SHADERS, BlendFunction.ADDITIVE, "BLOOM_GAIN",
				SpellBloomRenderer.WIDE_QUARTER_GAIN);
		boolean bloomHOk = registerPipeline(bloomBlurHPipeline);
		boolean bloomVOk = registerPipeline(bloomBlurVPipeline);
		boolean bloomCompositeOk = registerPipeline(bloomCompositePipeline);
		boolean wideHOk = registerPipeline(bloomWideBlurHPipeline);
		boolean wideVOk = registerPipeline(bloomWideBlurVPipeline);
		boolean wideCompositeOk = registerPipeline(bloomWideCompositePipeline);
		bloomPipelinesRegistered = bloomHOk && bloomVOk && bloomCompositeOk
				&& wideHOk && wideVOk && wideCompositeOk;
		if (bloomPipelinesRegistered) {
			LOGGER.info("Registered VoiceSorcery spell bloom post-processing pipelines (dual-radius half + quarter)");
		} else {
			LOGGER.warn("Could not register VoiceSorcery spell bloom pipelines; offscreen bloom disabled");
		}
	}

	/**
	 * Builds a zero-UBO fullscreen post-processing pipeline: POSITION_TEX quad
	 * vertices, no depth test/write, only Sampler0 bound. Blur passes overwrite
	 * the target ({@code blend == null}); the composite pass adds onto the main
	 * color target with {@link BlendFunction#ADDITIVE} ({@code ONE, ONE}).
	 */
	private static RenderPipeline buildBloomPipeline(Identifier location, Identifier fragmentShader,
			Identifier vertexShader, @Nullable BlendFunction blend,
			@Nullable String defineName, float defineValue) {
		RenderPipeline.Builder builder = RenderPipeline.builder()
				.withLocation(location)
				.withVertexShader(vertexShader)
				.withFragmentShader(fragmentShader)
				.withSampler("Sampler0")
				.withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.QUADS)
				.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
				.withDepthWrite(false)
				.withCull(false);
		if (defineName != null) {
			builder.withShaderDefine(defineName, defineValue);
		}
		if (blend == null) {
			builder.withoutBlend();
		} else {
			builder.withBlend(blend);
		}
		return builder.build();
	}

	private static RenderPipeline buildPipeline(Identifier location, BlendFunction blend, boolean additive) {
		RenderPipeline.Builder builder = RenderPipeline.builder()
				.withLocation(location)
				.withVertexShader(SHADER_ID)
				.withFragmentShader(SHADER_ID)
				.withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
				.withUniform("Projection", UniformType.UNIFORM_BUFFER)
				.withUniform("Globals", UniformType.UNIFORM_BUFFER)
				.withSampler("Sampler0")
				.withSampler("Sampler1")
				.withSampler("Sampler2")
				.withVertexFormat(DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS)
				.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
				.withCull(false)
				.withDepthWrite(false)
				.withBlend(blend);
		if (additive) {
			builder.withShaderDefine(SPELL_ADDITIVE_DEFINE);
		}
		return builder.build();
	}

	/**
	 * Builds the Iris-compatible fallback pipelines using vanilla's
	 * {@code core/entity} shader. Emissive + no-cardinal-lighting remove all
	 * lightmap and directional-normal darkening; depth write and culling stay
	 * off, and the additive variant uses {@link #TRUE_ADDITIVE}.
	 */
	private static RenderPipeline buildFallbackPipeline(Identifier location, BlendFunction blend) {
		return RenderPipeline.builder()
				.withLocation(location)
				.withVertexShader(VANILLA_ENTITY_SHADER)
				.withFragmentShader(VANILLA_ENTITY_SHADER)
				.withShaderDefine("EMISSIVE")
				.withShaderDefine("NO_CARDINAL_LIGHTING")
				.withShaderDefine("NO_OVERLAY")
				.withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
				.withUniform("Projection", UniformType.UNIFORM_BUFFER)
				.withUniform("Fog", UniformType.UNIFORM_BUFFER)
				.withUniform("Lighting", UniformType.UNIFORM_BUFFER)
				.withSampler("Sampler0")
				.withVertexFormat(DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS)
				.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
				.withCull(false)
				.withDepthWrite(false)
				.withBlend(blend)
				.build();
	}

	/**
	 * Builds the dedicated voxel-cube pipeline from vanilla's {@code core/entity}
	 * shader with EMISSIVE + NO_CARDINAL_LIGHTING + NO_OVERLAY so cube vertex
	 * colors stay unlit and unbleached. Opaque cubes (MID/EDGE/DARK_CORE, alpha
	 * 255) cull backfaces and write depth with blending disabled; CORE cubes use
	 * true additive blending with culling enabled (no double-brightened inside
	 * faces) and depth write disabled.
	 */
	private static RenderPipeline buildSolidVoxelPipeline(Identifier location, boolean additive) {
		RenderPipeline.Builder builder = RenderPipeline.builder()
				.withLocation(location)
				.withVertexShader(VANILLA_ENTITY_SHADER)
				.withFragmentShader(VANILLA_ENTITY_SHADER)
				.withShaderDefine("EMISSIVE")
				.withShaderDefine("NO_CARDINAL_LIGHTING")
				.withShaderDefine("NO_OVERLAY")
				.withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
				.withUniform("Projection", UniformType.UNIFORM_BUFFER)
				.withUniform("Fog", UniformType.UNIFORM_BUFFER)
				.withUniform("Lighting", UniformType.UNIFORM_BUFFER)
				.withSampler("Sampler0")
				.withVertexFormat(DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS)
				.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
				.withCull(true)
				.withDepthWrite(!additive);
		if (additive) {
			builder.withBlend(TRUE_ADDITIVE);
		} else {
			builder.withoutBlend();
		}
		return builder.build();
	}

	private static boolean registerPipeline(@Nullable RenderPipeline pipeline) {
		if (pipeline == null) {
			return false;
		}
		try {
			RenderPipelines.register(pipeline);
			return true;
		} catch (Throwable failure) {
			LOGGER.debug("Could not register pipeline '{}': {}", pipeline.getLocation(), failure.toString());
			return false;
		}
	}

	public static boolean customPipelineReady() {
		if (!initialized) {
			init();
		}
		return pipelinesRegistered && additivePipeline != null && translucentPipeline != null;
	}

	public static boolean fallbackPipelineReady() {
		if (!initialized) {
			init();
		}
		return fallbackPipelinesRegistered
				&& fallbackAdditivePipeline != null && fallbackTranslucentPipeline != null;
	}

	static BlendFunction additiveBlendFunction() {
		return TRUE_ADDITIVE;
	}

	static BlendFunction translucentBlendFunction() {
		return TRANSLUCENT;
	}

	public static boolean bloomPipelinesReady() {
		if (!initialized) {
			init();
		}
		return bloomPipelinesRegistered
				&& bloomBlurHPipeline != null
				&& bloomBlurVPipeline != null
				&& bloomCompositePipeline != null
				&& bloomWideBlurHPipeline != null
				&& bloomWideBlurVPipeline != null
				&& bloomWideCompositePipeline != null;
	}

	static @Nullable RenderPipeline bloomBlurHPipeline() {
		if (!initialized) {
			init();
		}
		return bloomPipelinesRegistered ? bloomBlurHPipeline : null;
	}

	static @Nullable RenderPipeline bloomBlurVPipeline() {
		if (!initialized) {
			init();
		}
		return bloomPipelinesRegistered ? bloomBlurVPipeline : null;
	}

	static @Nullable RenderPipeline bloomCompositePipeline() {
		if (!initialized) {
			init();
		}
		return bloomPipelinesRegistered ? bloomCompositePipeline : null;
	}

	static @Nullable RenderPipeline bloomWideBlurHPipeline() {
		if (!initialized) {
			init();
		}
		return bloomPipelinesRegistered ? bloomWideBlurHPipeline : null;
	}

	static @Nullable RenderPipeline bloomWideBlurVPipeline() {
		if (!initialized) {
			init();
		}
		return bloomPipelinesRegistered ? bloomWideBlurVPipeline : null;
	}

	static @Nullable RenderPipeline bloomWideCompositePipeline() {
		if (!initialized) {
			init();
		}
		return bloomPipelinesRegistered ? bloomWideCompositePipeline : null;
	}

	public static boolean isIrisShaderPackActive() {
		return IrisCompat.isShaderPackActive();
	}

	/**
	 * Returns the custom render type for an Effect, binding all three texture
	 * samplers directly (Sampler0 primary mask, Sampler1 secondary mask,
	 * Sampler2 64x1 LUT). Returns {@code null} if custom pipelines are
	 * unavailable or the LUT has not been built yet.
	 */
	public static @Nullable RenderType customRenderType(@Nullable EffectVfxProfile profile) {
		if (profile == null || !customPipelineReady()) {
			return null;
		}
		RenderPipeline pipeline = profile.additive() ? additivePipeline : translucentPipeline;
		if (pipeline == null) {
			return null;
		}
		String key = "custom|" + profile.id() + "|" + profile.additive() + "|"
				+ profile.primaryMask() + "|" + profile.secondaryMask();
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		try {
			Identifier lut = EffectRampLutManager.lutIdentifier(profile.id());
			RenderSetup setup = RenderSetup.builder(pipeline)
					.withTexture("Sampler0", profile.primaryMask(), SpellRenderPipelines::repeatNearestSampler)
					.withTexture("Sampler1", profile.secondaryMask(), SpellRenderPipelines::repeatNearestSampler)
					.withTexture("Sampler2", lut, SpellRenderPipelines::clampNearestSampler)
					.createRenderSetup();
			RenderType type = createRenderType("voicesorcery_spell_" + profile.id()
					+ (profile.additive() ? "_additive" : "_translucent"), setup);
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build custom spell render type for '{}': {}",
					profile.id(), failure.toString());
			return null;
		}
	}

	/**
	 * Returns an always-additive custom render type for an Effect, even when
	 * the Effect itself is translucent (vortex/rend). Used for the Fresnel
	 * glass sleeve, helix ribbons and glowing hoops so they add light over the
	 * separate standard-blended dark core.
	 */
	public static @Nullable RenderType customAdditiveRenderType(@Nullable EffectVfxProfile profile) {
		if (profile == null || !customPipelineReady() || additivePipeline == null) {
			return null;
		}
		if (profile.additive()) {
			return customRenderType(profile);
		}
		String key = "custom_additive|" + profile.id() + "|" + profile.primaryMask()
				+ "|" + profile.secondaryMask();
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		try {
			Identifier lut = EffectRampLutManager.lutIdentifier(profile.id());
			RenderSetup setup = RenderSetup.builder(additivePipeline)
					.withTexture("Sampler0", profile.primaryMask(), SpellRenderPipelines::repeatNearestSampler)
					.withTexture("Sampler1", profile.secondaryMask(), SpellRenderPipelines::repeatNearestSampler)
					.withTexture("Sampler2", lut, SpellRenderPipelines::clampNearestSampler)
					.createRenderSetup();
			RenderType type = createRenderType("voicesorcery_spell_" + profile.id() + "_additive_shell", setup);
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build custom additive shell render type for '{}': {}",
					profile.id(), failure.toString());
			return null;
		}
	}

	/**
	 * Builds an always-additive overlay render type for a single shared shape
	 * mask (bloom gradient / ring mask) using the Effect's LUT. Used by the
	 * subtle atmospheric bloom ribbon and one-shot impact glow.
	 */
	public static @Nullable RenderType customOverlayRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier texture) {
		if (profile == null || texture == null || !customPipelineReady() || additivePipeline == null) {
			return null;
		}
		String key = "custom_overlay|" + profile.id() + "|" + texture;
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		try {
			Identifier lut = EffectRampLutManager.lutIdentifier(profile.id());
			RenderSetup setup = RenderSetup.builder(additivePipeline)
					.withTexture("Sampler0", texture, () -> overlaySampler(texture))
					.withTexture("Sampler1", texture, () -> overlaySampler(texture))
					.withTexture("Sampler2", lut, SpellRenderPipelines::clampNearestSampler)
					.createRenderSetup();
			String safeTexture = texture.getPath().replace('/', '_').replace(".png", "");
			RenderType type = createRenderType("voicesorcery_spell_glow_" + profile.id() + "_" + safeTexture, setup);
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build custom spell overlay render type for '{}': {}",
					profile.id(), failure.toString());
			return null;
		}
	}

	/**
	 * Builds an always-translucent overlay render type for a single shared
	 * shape texture (such as the soft radial glow used by the dark Sigil abyss
	 * disc). Vertex color carries direct tint RGBA in fallback/Iris mode and
	 * procedural radial glow parameters in custom shader mode.
	 */
	public static @Nullable RenderType customTranslucentOverlayRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier texture) {
		if (profile == null || texture == null || !customPipelineReady()
				|| translucentPipeline == null) {
			return null;
		}
		String key = "custom_translucent_overlay|" + profile.id() + "|" + texture;
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		try {
			Identifier lut = EffectRampLutManager.lutIdentifier(profile.id());
			RenderSetup setup = RenderSetup.builder(translucentPipeline)
					.withTexture("Sampler0", texture, () -> overlaySampler(texture))
					.withTexture("Sampler1", texture, () -> overlaySampler(texture))
					.withTexture("Sampler2", lut, SpellRenderPipelines::clampNearestSampler)
					.createRenderSetup();
			String safeTexture = texture.getPath().replace('/', '_').replace(".png", "");
			RenderType type = createRenderType(
					"voicesorcery_spell_dark_" + profile.id() + "_" + safeTexture, setup);
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build custom dark overlay render type for '{}': {}",
					profile.id(), failure.toString());
			return null;
		}
	}

	/**
	 * Iris-compatible core render type. Iris 1.21.11 maps overrides by the
	 * identity of vanilla {@code RenderPipelines} constants. All translucent
	 * spell layers use vanilla's {@code TRANSLUCENT_PARTICLE} pipeline: Photon
	 * v1.4 on 1.21.11 disables separate entity draws (and filters
	 * {@code gbuffers_entities_translucent}), so entity pipelines such as
	 * {@code EYES}/{@code ENTITY_TRANSLUCENT_EMISSIVE} fall back to the opaque
	 * solid gbuffer. Iris maps {@code TRANSLUCENT_PARTICLE} to
	 * {@code PARTICLES_TRANS}; when Photon disables the particle programs Iris
	 * falls back to {@code gbuffers_textured} -> {@code gbuffers_all_translucent}
	 * (blended colortex13), giving correct alpha over terrain, sky and clouds.
	 * All layers use RGBA mask textures because shaderpacks may ignore vertex
	 * alpha.
	 */
	public static @Nullable RenderType irisRenderType(@Nullable EffectVfxProfile profile) {
		if (profile == null) {
			return null;
		}
		if (profile.additive()) {
			return irisEmissiveType(profile.primaryMask(),
					"iris_emissive_core|" + profile.id() + "|" + profile.primaryMask());
		}
		return irisTranslucentType(profile.primaryMask(),
				"iris_core|" + profile.id() + "|" + profile.primaryMask());
	}

	/**
	 * Iris-compatible glowing sleeve type for translucent Effects. Uses the
	 * same recognizable translucent-particle route so glowing layers blend in
	 * the shaderpack's translucent gbuffer layer while the dark core stays
	 * separate.
	 */
	public static @Nullable RenderType irisAdditiveRenderType(@Nullable EffectVfxProfile profile) {
		if (profile == null) {
			return null;
		}
		if (profile.additive()) {
			return irisRenderType(profile);
		}
		return irisEmissiveType(profile.primaryMask(),
				"iris_emissive_shell|" + profile.id() + "|" + profile.primaryMask());
	}

	/**
	 * Iris-compatible emissive overlay type for bloom/gradient masks.
	 */
	public static @Nullable RenderType irisOverlayRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier texture) {
		if (texture == null) {
			return null;
		}
		return irisEmissiveType(texture, "iris_emissive_overlay|" + texture);
	}

	/**
	 * Iris-compatible translucent overlay type for the dark abyss disc. Uses
	 * the blended translucent-particle route so soft radial darkness blends
	 * over terrain, sky and clouds instead of landing in the solid gbuffer.
	 */
	public static @Nullable RenderType irisTranslucentOverlayRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier texture) {
		if (texture == null) {
			return null;
		}
		return irisTranslucentType(texture, "iris_translucent_overlay|" + texture);
	}

	/**
	 * Guaranteed, zero-black-box soft RGBA halo type used only under Iris for
	 * the beam shaft/muzzle/impact glow and CORE voxel cube halos. Binds the
	 * radial pure-white-RGB {@code glow.png} through the translucent-particle
	 * route with linear filtering so the halo blends softly over terrain, sky
	 * and clouds without dark rectangles.
	 */
	public static @Nullable RenderType irisSoftHaloRenderType() {
		return irisParticleType("iris_soft_halo|" + SOFT_GLOW_TEXTURE,
				"iris_soft_halo_" + safeName(SOFT_GLOW_TEXTURE),
				SOFT_GLOW_TEXTURE, SpellRenderPipelines::clampLinearSampler);
	}

	/**
	 * Maps a bundled grayscale mask to its RGBA white-RGB/alpha-luminance copy.
	 * Textures outside the bundled mask set (such as the already-RGBA
	 * {@code glow.png}) are returned unchanged.
	 */
	static @Nullable Identifier irisMaskTexture(@Nullable Identifier texture) {
		return IrisMaskTextureCache.resolve(texture);
	}

	/**
	 * True when a render type uses the particle-format translucent pipeline
	 * selected for Iris spell VFX, whose consumers need
	 * {@link ParticleFormatVertexConsumer} adaptation.
	 */
	public static boolean isIrisParticleRenderType(@Nullable RenderType type) {
		return type != null && type.pipeline() == RenderPipelines.TRANSLUCENT_PARTICLE;
	}

	/**
	 * Wraps a vertex consumer in the particle-format adapter when {@code type}
	 * routes through {@link #isIrisParticleRenderType(RenderType)}. Safe to call
	 * for any render type; non-particle consumers pass through unchanged.
	 */
	public static @Nullable VertexConsumer adaptConsumerFor(@Nullable RenderType type,
			@Nullable VertexConsumer consumer) {
		if (consumer == null || !isIrisParticleRenderType(type)
				|| consumer instanceof ParticleFormatVertexConsumer) {
			return consumer;
		}
		return new ParticleFormatVertexConsumer(consumer);
	}

	private static @Nullable RenderType irisParticleType(String key, String name, Identifier texture,
			Supplier<GpuSampler> sampler) {
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		Identifier resolved = irisMaskTexture(texture);
		if (resolved == null) {
			return null;
		}
		try {
			RenderSetup setup = RenderSetup.builder(RenderPipelines.TRANSLUCENT_PARTICLE)
					.withTexture("Sampler0", resolved, sampler)
					.withTexture("Sampler2", WHITE_TEXTURE, SpellRenderPipelines::clampNearestSampler)
					.sortOnUpload()
					.createRenderSetup();
			RenderType type = createRenderType(name, setup);
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build Iris translucent particle render type '{}' for '{}': {}",
					name, resolved, failure.toString());
			return null;
		}
	}

	private static @Nullable RenderType irisEmissiveType(Identifier originalTexture, String key) {
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		Identifier texture = irisMaskTexture(originalTexture);
		if (texture == null) {
			return null;
		}
		Supplier<GpuSampler> sampler = IrisMaskTextureCache.requiresNearestSampler(originalTexture)
				? SpellRenderPipelines::repeatNearestSampler
				: SpellRenderPipelines::clampNearestSampler;
		return irisParticleType(key, "iris_particle_" + safeName(texture), texture, sampler);
	}

	private static @Nullable RenderType irisTranslucentType(Identifier originalTexture, String key) {
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		Identifier texture = irisMaskTexture(originalTexture);
		if (texture == null) {
			return null;
		}
		Supplier<GpuSampler> sampler = IrisMaskTextureCache.requiresNearestSampler(originalTexture)
				? SpellRenderPipelines::clampNearestSampler
				: SpellRenderPipelines::clampLinearSampler;
		return irisParticleType(key, "iris_translucent_" + safeName(texture), texture, sampler);
	}

	/**
	 * Fallback render type (no Iris): additive Effects always use the emissive,
	 * unshaded, depth-write-free, cull-free true-additive pipeline; non-additive
	 * Effects use the matching translucent emissive pipeline.
	 */
	public static @Nullable RenderType fallbackRenderType(@Nullable EffectVfxProfile profile) {
		if (profile == null) {
			return null;
		}
		boolean additive = profile.additive();
		if (fallbackPipelineReady()) {
			RenderPipeline pipeline = additive ? fallbackAdditivePipeline : fallbackTranslucentPipeline;
			String key = "fallback|" + profile.id() + "|" + additive + "|" + profile.primaryMask();
			RenderType cached = RENDER_TYPE_CACHE.get(key);
			if (cached != null) {
				return cached;
			}
			try {
				RenderSetup setup = RenderSetup.builder(pipeline)
						.withTexture("Sampler0", profile.primaryMask(), SpellRenderPipelines::repeatNearestSampler)
						.createRenderSetup();
				RenderType type = createRenderType("voicesorcery_spell_fallback_" + profile.id()
						+ (additive ? "_additive" : "_translucent"), setup);
				if (type != null) {
					RENDER_TYPE_CACHE.put(key, type);
					return type;
				}
			} catch (Throwable failure) {
				LOGGER.warn("Could not build fallback spell render type for '{}': {}",
						profile.id(), failure.toString());
			}
		}
		// Last-resort vanilla render types. energySwirl is the vanilla additive
		// emissive entity pipeline; entityTranslucentEmissive is depth-write-free
		// translucent for the two non-additive effects.
		return additive
				? RenderTypes.energySwirl(profile.primaryMask(), 0.0f, 0.0f)
				: RenderTypes.entityTranslucentEmissive(profile.primaryMask());
	}

	/**
	 * Fallback always-additive render type for translucent Effects' glowing
	 * sleeve/ribbons/hoops, keeping the core on the translucent pipeline.
	 */
	public static @Nullable RenderType fallbackAdditiveRenderType(@Nullable EffectVfxProfile profile) {
		if (profile == null) {
			return null;
		}
		if (profile.additive()) {
			return fallbackRenderType(profile);
		}
		if (fallbackPipelineReady() && fallbackAdditivePipeline != null) {
			String key = "fallback_additive|" + profile.id() + "|" + profile.primaryMask();
			RenderType cached = RENDER_TYPE_CACHE.get(key);
			if (cached != null) {
				return cached;
			}
			try {
				RenderSetup setup = RenderSetup.builder(fallbackAdditivePipeline)
						.withTexture("Sampler0", profile.primaryMask(), SpellRenderPipelines::repeatNearestSampler)
						.createRenderSetup();
				RenderType type = createRenderType(
						"voicesorcery_spell_fallback_" + profile.id() + "_additive_shell", setup);
				if (type != null) {
					RENDER_TYPE_CACHE.put(key, type);
					return type;
				}
			} catch (Throwable failure) {
				LOGGER.warn("Could not build fallback additive shell render type for '{}': {}",
						profile.id(), failure.toString());
			}
		}
		return RenderTypes.energySwirl(profile.primaryMask(), 0.0f, 0.0f);
	}

	/**
	 * Fallback overlay render type for bloom/gradient masks. Always additive
	 * and emissive so grayscale shape masks add light instead of occluding.
	 */
	public static @Nullable RenderType fallbackOverlayRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier texture) {
		if (texture == null) {
			return null;
		}
		if (fallbackPipelineReady() && fallbackAdditivePipeline != null) {
			String key = "fallback_overlay|" + texture;
			RenderType cached = RENDER_TYPE_CACHE.get(key);
			if (cached != null) {
				return cached;
			}
			try {
				RenderSetup setup = RenderSetup.builder(fallbackAdditivePipeline)
						.withTexture("Sampler0", texture, () -> overlaySampler(texture))
						.createRenderSetup();
				RenderType type = createRenderType("voicesorcery_spell_fallback_glow_" + safeName(texture), setup);
				if (type != null) {
					RENDER_TYPE_CACHE.put(key, type);
					return type;
				}
			} catch (Throwable failure) {
				LOGGER.warn("Could not build fallback spell overlay render type: {}", failure.toString());
			}
		}
		return RenderTypes.energySwirl(texture, 0.0f, 0.0f);
	}

	/**
	 * Fallback translucent overlay render type for the dark abyss disc. Keeps
	 * standard alpha blending and samples the soft radial glow texture with
	 * nearest filtering only for pixel-art decals.
	 */
	public static @Nullable RenderType fallbackTranslucentOverlayRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier texture) {
		if (texture == null) {
			return null;
		}
		if (fallbackPipelineReady() && fallbackTranslucentPipeline != null) {
			String key = "fallback_dark_overlay|" + texture;
			RenderType cached = RENDER_TYPE_CACHE.get(key);
			if (cached != null) {
				return cached;
			}
			try {
				RenderSetup setup = RenderSetup.builder(fallbackTranslucentPipeline)
						.withTexture("Sampler0", texture, () -> overlaySampler(texture))
						.createRenderSetup();
				RenderType type = createRenderType(
						"voicesorcery_spell_fallback_dark_" + safeName(texture), setup);
				if (type != null) {
					RENDER_TYPE_CACHE.put(key, type);
					return type;
				}
			} catch (Throwable failure) {
				LOGGER.warn("Could not build fallback dark overlay render type: {}", failure.toString());
			}
		}
		return RenderTypes.entityTranslucentEmissive(texture);
	}

	/** Chooses a custom overlay when available, otherwise the additive fallback. */
	public static @Nullable RenderType overlayRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier texture, boolean customRequested) {
		if (customRequested) {
			RenderType custom = customOverlayRenderType(profile, texture);
			if (custom != null) {
				return custom;
			}
		}
		return fallbackOverlayRenderType(profile, texture);
	}

	/** Iris-aware additive overlay selection (pixel-art decals stay NEAREST). */
	public static @Nullable RenderType overlayRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier texture, boolean customRequested, boolean irisActive) {
		if (irisActive) {
			return irisOverlayRenderType(profile, texture);
		}
		return overlayRenderType(profile, texture, customRequested);
	}

	/** Iris-aware translucent overlay selection for the dark abyss disc. */
	public static @Nullable RenderType translucentOverlayRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier texture, boolean customRequested, boolean irisActive) {
		if (profile == null || texture == null) {
			return null;
		}
		if (irisActive) {
			return irisTranslucentOverlayRenderType(profile, texture);
		}
		if (customRequested) {
			RenderType custom = customTranslucentOverlayRenderType(profile, texture);
			if (custom != null) {
				return custom;
			}
		}
		return fallbackTranslucentOverlayRenderType(profile, texture);
	}

	/**
	 * Base GeckoLib model render type: standard depth-tested translucent
	 * rendering with the Effect-remapped DynamicTexture. Structural faces stay
	 * crisp and do not feed the additive bloom capture. Under Iris it routes
	 * through the translucent-particle layer so frames blend correctly over
	 * terrain, sky and clouds instead of falling into Photon's solid gbuffer.
	 */
	public static @Nullable RenderType geckoBaseRenderType(@Nullable Identifier texture, boolean irisActive) {
		if (texture == null) {
			return null;
		}
		String key = "gecko_base|" + texture + "|iris=" + irisActive;
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		if (irisActive) {
			return irisParticleType(key, "iris_gecko_base_" + safeName(texture), texture,
					SpellRenderPipelines::clampNearestSampler);
		}
		try {
			RenderType type = RenderTypes.entityTranslucent(texture);
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build GeckoLib base render type for '{}': {}",
					texture, failure.toString());
			return null;
		}
	}

	/**
	 * Clean 1x1-white emissive surface render type used when geometry carries
	 * its own vertex color (voxel cubes, and Beam core/ring/flare geometry in
	 * Iris/fallback mode so sparse effect masks never punch holes in it).
	 * Additive uses the true-additive pipeline and vanilla bloom capture;
	 * non-additive uses standard translucent blending. Under Iris, additive
	 * uses the true emissive, depth-write-free {@code EYES} pipeline and
	 * non-additive uses cull-free entity cutout, both bound to the 1x1 white
	 * texture so deferred shaderpack gbuffers keep spells visible against the
	 * night sky without overlapping additive planes occluding each other.
	 */
	public static @Nullable RenderType solidSurfaceRenderType(boolean additive, boolean irisActive) {
		String key = "solid_surface|" + additive + "|iris=" + irisActive;
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		try {
			RenderType type;
			if (irisActive) {
				if (additive) {
					type = irisEmissiveType(WHITE_TEXTURE, "iris_solid_surface_additive|" + WHITE_TEXTURE);
				} else {
					// Non-additive dark cores/rings must still write depth for
					// shaderpack deferred gbuffers; a cull-free cutout entity
					// surface stays visible against sky without additive light.
					type = RenderTypes.entityCutoutNoCull(WHITE_TEXTURE);
				}
			} else if (fallbackPipelineReady()) {
				RenderPipeline pipeline = additive ? fallbackAdditivePipeline : fallbackTranslucentPipeline;
				if (pipeline == null) {
					return null;
				}
				RenderSetup setup = RenderSetup.builder(pipeline)
						.withTexture("Sampler0", WHITE_TEXTURE, SpellRenderPipelines::clampNearestSampler)
						.createRenderSetup();
				type = createRenderType("voicesorcery_solid_surface_"
						+ (additive ? "additive" : "translucent"), setup);
			} else {
				type = RenderTypes.entityTranslucentEmissive(WHITE_TEXTURE);
			}
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build solid surface render type (additive={}, iris={}): {}",
					additive, irisActive, failure.toString());
			return null;
		}
	}

	/**
	 * Dedicated opaque depth-writing, backface-culled voxel-cube render type for
	 * MID/EDGE/DARK_CORE cubes (alpha 255). Vanilla uses the registered
	 * solidVoxelOpaquePipeline (core/entity EMISSIVE/NO_CARDINAL_LIGHTING/
	 * NO_OVERLAY, withCull(true), withDepthWrite(true), withoutBlend()) bound to
	 * the 1x1 white texture; Iris uses vanilla {@code entitySolid} so the
	 * shaderpack recognizes the pipeline and opaque cubes occlude bloom bleed.
	 */
	public static @Nullable RenderType solidVoxelOpaqueRenderType(boolean irisActive) {
		String key = "voxel_opaque|iris=" + irisActive;
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		try {
			RenderType type;
			if (irisActive) {
				type = RenderTypes.entitySolid(WHITE_TEXTURE);
			} else if (solidVoxelPipelinesRegistered && solidVoxelOpaquePipeline != null) {
				RenderSetup setup = RenderSetup.builder(solidVoxelOpaquePipeline)
						.withTexture("Sampler0", WHITE_TEXTURE, SpellRenderPipelines::clampNearestSampler)
						.createRenderSetup();
				type = createRenderType("voicesorcery_voxel_opaque", setup);
			} else {
				type = RenderTypes.entitySolid(WHITE_TEXTURE);
			}
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build opaque voxel cube render type (iris={}): {}",
					irisActive, failure.toString());
			return null;
		}
	}

	/**
	 * Dedicated backface-culled additive voxel-cube render type for CORE cubes
	 * (no double-brightened inside faces; still captured into the 0.50 bloom
	 * pass). Separate from the cull-free solidSurfaceRenderType used by Beam
	 * rings/crystal geometry.
	 */
	public static @Nullable RenderType solidVoxelAdditiveRenderType(boolean irisActive) {
		String key = "voxel_additive|iris=" + irisActive;
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		try {
			RenderType type;
			if (irisActive) {
				type = irisEmissiveType(WHITE_TEXTURE, "iris_voxel_additive|" + WHITE_TEXTURE);
			} else if (solidVoxelPipelinesRegistered && solidVoxelAdditivePipeline != null) {
				RenderSetup setup = RenderSetup.builder(solidVoxelAdditivePipeline)
						.withTexture("Sampler0", WHITE_TEXTURE, SpellRenderPipelines::clampNearestSampler)
						.createRenderSetup();
				type = createRenderType("voicesorcery_voxel_additive", setup);
			} else {
				type = RenderTypes.entityTranslucentEmissive(WHITE_TEXTURE);
			}
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build additive voxel cube render type (iris={}): {}",
					irisActive, failure.toString());
			return null;
		}
	}

	/**
	 * Routes CORE cubes through the culled additive pipeline and
	 * MID/EDGE/DARK_CORE cubes through the opaque depth-writing culled pipeline.
	 */
	public static @Nullable RenderType voxelCubeRenderType(boolean additive, boolean irisActive) {
		return additive
				? solidVoxelAdditiveRenderType(irisActive)
				: solidVoxelOpaqueRenderType(irisActive);
	}

	/**
	 * Always-additive pixel-energy plane render type for Iris and vanilla
	 * fallback paths. Binds the bundled thresholded/pre-tinted RGBA mask copy
	 * under {@code textures/spells/masks/alpha/} so sparse mid/core pixel
	 * dashes show through a hard alpha cutout rather than a full grayscale
	 * quad. In vanilla custom-shader mode the pixel planes stay on the
	 * profile's {@code spell_energy} additive shell type instead.
	 */
	public static @Nullable RenderType pixelPlaneMaskRenderType(@Nullable EffectVfxProfile profile,
			boolean irisActive) {
		if (profile == null) {
			return null;
		}
		String key = "pixel_plane_mask|" + profile.id() + "|" + profile.primaryMask() + "|iris=" + irisActive;
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		Identifier mask = irisMaskTexture(profile.primaryMask());
		if (mask == null) {
			return null;
		}
		try {
			RenderType type;
			if (irisActive) {
				// u runs along the beam length (tiled > 1), so pixel planes must
				// repeat-tile the already-resolved thresholded pre-tinted alpha
				// mask in the Iris translucent-particle layer.
				type = irisParticleType("iris_pixel_plane_tiled|" + mask,
						"iris_pixel_plane_tiled_" + safeName(mask), mask,
						SpellRenderPipelines::repeatNearestSampler);
			} else if (fallbackPipelineReady() && fallbackAdditivePipeline != null) {
				RenderSetup setup = RenderSetup.builder(fallbackAdditivePipeline)
						.withTexture("Sampler0", mask, SpellRenderPipelines::repeatNearestSampler)
						.createRenderSetup();
				type = createRenderType("voicesorcery_pixel_plane_mask_" + profile.id(), setup);
			} else {
				type = RenderTypes.energySwirl(mask, 0.0f, 0.0f);
			}
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build pixel-plane mask render type for '{}' (iris={}): {}",
					profile.id(), irisActive, failure.toString());
			return null;
		}
	}

	/** True when a flipbook should use the custom {@code SURFACE_FLIPBOOK} shader. */
	public static boolean customFlipbookShaderReady(@Nullable EffectVfxProfile profile,
			boolean irisActive) {
		return !irisActive && profile != null && customPipelineReady()
				&& EffectRampLutManager.isBuilt(profile.id());
	}

	/**
	 * Vanilla custom-shader flipbook render type: binds the L-mode 4x2 sheet to
	 * Sampler0/Sampler1 with NEAREST sampling and the Effect LUT to Sampler2,
	 * rendering through {@code spell_energy.fsh} {@code SURFACE_FLIPBOOK}
	 * ({@code glowMode == 8}) in additive or translucent mode.
	 */
	public static @Nullable RenderType customFlipbookRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier sheet, boolean additive) {
		if (profile == null || sheet == null || !customPipelineReady()) {
			return null;
		}
		RenderPipeline pipeline = additive ? additivePipeline : translucentPipeline;
		if (pipeline == null) {
			return null;
		}
		String key = "custom_flipbook|" + profile.id() + "|" + sheet + "|" + additive;
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		try {
			Identifier lut = EffectRampLutManager.lutIdentifier(profile.id());
			RenderSetup setup = RenderSetup.builder(pipeline)
					.withTexture("Sampler0", sheet, SpellRenderPipelines::clampNearestSampler)
					.withTexture("Sampler1", sheet, SpellRenderPipelines::clampNearestSampler)
					.withTexture("Sampler2", lut, SpellRenderPipelines::clampNearestSampler)
					.createRenderSetup();
			RenderType type = createRenderType("voicesorcery_flipbook_" + profile.id()
					+ "_" + safeName(sheet) + (additive ? "_additive" : "_translucent"), setup);
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build custom flipbook render type for '{}'/'{}': {}",
					profile.id(), sheet, failure.toString());
			return null;
		}
	}

	/**
	 * Vanilla non-custom fallback flipbook type: binds the white-RGB+alpha
	 * sheet copy with NEAREST sampling so vertex tint + sheet alpha render
	 * crisply without black rectangles.
	 */
	public static @Nullable RenderType fallbackFlipbookRenderType(@Nullable EffectVfxProfile profile,
			@Nullable Identifier sheet, boolean additive) {
		if (sheet == null) {
			return null;
		}
		String key = "fallback_flipbook|" + sheet + "|" + additive;
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		Identifier texture = irisMaskTexture(sheet);
		if (texture == null) {
			return null;
		}
		try {
			RenderType type = null;
			if (fallbackPipelineReady()) {
				RenderPipeline pipeline = additive ? fallbackAdditivePipeline : fallbackTranslucentPipeline;
				if (pipeline != null) {
					RenderSetup setup = RenderSetup.builder(pipeline)
							.withTexture("Sampler0", texture, SpellRenderPipelines::clampNearestSampler)
							.createRenderSetup();
					type = createRenderType("voicesorcery_flipbook_fallback_"
							+ safeName(sheet) + (additive ? "_additive" : "_translucent"), setup);
				}
			}
			if (type == null) {
				type = RenderTypes.entityTranslucentEmissive(texture);
			}
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build fallback flipbook render type for '{}': {}",
					sheet, failure.toString());
			return null;
		}
	}

	/**
	 * Iris flipbook type: resolves the sheet to its bundled white-RGB+alpha
	 * copy via {@link IrisMaskTextureCache} with clamped NEAREST sampling in
	 * the blended translucent-particle layer so frames stay crisp and visible
	 * over sky and clouds.
	 */
	public static @Nullable RenderType irisFlipbookRenderType(@Nullable Identifier sheet,
			boolean additive) {
		if (sheet == null) {
			return null;
		}
		Identifier texture = irisMaskTexture(sheet);
		if (texture == null) {
			return null;
		}
		String key = "iris_flipbook|" + texture + "|" + additive;
		return irisParticleType(key, "iris_flipbook_" + safeName(texture)
				+ (additive ? "_additive" : "_translucent"), texture,
				SpellRenderPipelines::clampNearestSampler);
	}

	/**
	 * Emissive highlight layer render type: always additive/emissive translucent
	 * at full brightness. Vanilla uses the true-additive {@code core/entity}
	 * fallback pipeline (EMISSIVE, NO_CARDINAL_LIGHTING, NO_OVERLAY) so
	 * transparent structural pixels add nothing; Iris uses vanilla's emissive
	 * {@code EYES} pipeline for GeckoLib model glow.
	 */
	public static @Nullable RenderType geckoEmissiveRenderType(@Nullable Identifier texture, boolean irisActive) {
		if (texture == null) {
			return null;
		}
		String key = "gecko_emissive|" + texture + "|iris=" + irisActive;
		RenderType cached = RENDER_TYPE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}
		try {
			RenderType type;
			if (irisActive) {
				type = irisEmissiveType(texture, "gecko_emissive_iris|" + texture);
			} else if (fallbackPipelineReady() && fallbackAdditivePipeline != null) {
				RenderSetup setup = RenderSetup.builder(fallbackAdditivePipeline)
						.withTexture("Sampler0", texture, SpellRenderPipelines::clampNearestSampler)
						.createRenderSetup();
				type = createRenderType("voicesorcery_gecko_emissive_" + safeName(texture), setup);
			} else {
				type = RenderTypes.entityTranslucentEmissive(texture);
			}
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build GeckoLib emissive render type for '{}': {}",
					texture, failure.toString());
			return null;
		}
	}

	/**
	 * Maps frame index 0..7 onto a 4x2 flipbook atlas as
	 * {@code (u0, v0, u1, v1)} in the 0..1 UV range. Frame 0 is top-left,
	 * frames 0..3 fill the top row and 4..7 the bottom row.
	 */
	public static float[] flipbookUv(int frameIndex) {
		int frame = Math.floorMod(frameIndex, FLIPBOOK_FRAMES);
		int col = frame % FLIPBOOK_COLUMNS;
		int row = frame / FLIPBOOK_COLUMNS;
		float du = 1.0f / FLIPBOOK_COLUMNS;
		float dv = 1.0f / FLIPBOOK_ROWS;
		float u0 = col * du;
		float v0 = row * dv;
		return new float[] { u0, v0, u0 + du, v0 + dv };
	}

	/** 4-band cel quantization mirror of spell_energy.fsh's quantizeBand(). */
	public static float quantizeBand(float value) {
		if (!Float.isFinite(value)) {
			return 0.0f;
		}
		float clamped = value < 0.0f ? 0.0f : Math.min(value, 0.999f);
		return (float) (Math.floor(clamped * 4.0) / 3.0);
	}

	/** Ordered 4x4 Bayer threshold mirror of spell_energy.fsh's bayer4x4(). */
	public static float bayer4x4(int x, int y) {
		return BAYER_4X4[(y & 3) * 4 + (x & 3)];
	}

	private static com.mojang.blaze3d.textures.GpuSampler repeatNearestSampler() {
		return RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST);
	}

	private static com.mojang.blaze3d.textures.GpuSampler clampNearestSampler() {
		return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
	}

	private static com.mojang.blaze3d.textures.GpuSampler clampLinearSampler() {
		return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
	}

	/**
	 * Strict NEAREST sampling ({@code blur = false}) for every bundled spell
	 * mask, flipbook sheet and overlay so pixel art never blurs in vanilla or
	 * under Iris shaderpacks.
	 */
	private static com.mojang.blaze3d.textures.GpuSampler overlaySampler(Identifier texture) {
		if (IrisMaskTextureCache.requiresNearestSampler(texture)) {
			return clampNearestSampler();
		}
		return repeatNearestSampler();
	}

	private static String safeName(Identifier texture) {
		return texture.getPath().replace('/', '_').replace(".png", "");
	}

	private static @Nullable RenderType createRenderType(String name, RenderSetup setup) {
		return RenderType.create(name, setup);
	}

	public static void clearRenderTypeCache() {
		RENDER_TYPE_CACHE.clear();
	}
}
