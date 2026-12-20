package dev.voicesorcery.client.render.vfx;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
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

	// Offscreen bloom post-processing pipelines. All three are zero-UBO:
	// spell_bloom_quad.vsh emits NDC positions from POSITION_TEX vertices and
	// the fragment shaders read only Sampler0 (plus textureSize(Sampler0, 0)).
	public static final Identifier SPELL_BLOOM_BLUR_H_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_bloom_blur_h");
	public static final Identifier SPELL_BLOOM_BLUR_V_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_bloom_blur_v");
	public static final Identifier SPELL_BLOOM_COMPOSITE_LOCATION =
			Identifier.fromNamespaceAndPath("voicesorcery", "pipeline/spell_bloom_composite");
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
	/** Soft radial sprite used by the floor bounce decal in Iris fallback mode. */
	public static final Identifier SOFT_GLOW_TEXTURE =
			Identifier.fromNamespaceAndPath("voicesorcery", "textures/vfx/glow.png");

	// Iris shaderpacks can replace the entity shader and ignore vertex alpha
	// (for example Bliss sets color alpha to 1.0). The bundled grayscale L-mode
	// masks therefore get RGBA copies under masks/alpha/ whose RGB is white and
	// whose alpha is the mask luminance, so transparency survives the pack.
	private static final String MASK_DIR_PREFIX = "textures/spells/masks/";
	private static final String IRIS_ALPHA_MASK_PREFIX = MASK_DIR_PREFIX + "alpha/";
	private static final Set<String> IRIS_ALPHA_MASKS = Set.of(
			"ember_mask.png", "gale_mask.png", "rime_mask.png", "shock_mask.png",
			"rend_mask.png", "quake_mask.png", "vortex_mask.png",
			"ember_secondary.png", "gale_secondary.png", "rime_secondary.png",
			"shock_secondary.png", "rend_secondary.png", "quake_secondary.png",
			"vortex_secondary.png", "beam_gradient.png", "ring_mask.png", "slash_mask.png");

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
	private static volatile boolean bloomPipelinesRegistered;
	private static @Nullable RenderPipeline additivePipeline;
	private static @Nullable RenderPipeline translucentPipeline;
	private static @Nullable RenderPipeline fallbackAdditivePipeline;
	private static @Nullable RenderPipeline fallbackTranslucentPipeline;
	private static @Nullable RenderPipeline bloomBlurHPipeline;
	private static @Nullable RenderPipeline bloomBlurVPipeline;
	private static @Nullable RenderPipeline bloomCompositePipeline;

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

		bloomBlurHPipeline = buildBloomPipeline(SPELL_BLOOM_BLUR_H_LOCATION, BLOOM_BLUR_H_SHADER,
				BLOOM_QUAD_SHADERS, null);
		bloomBlurVPipeline = buildBloomPipeline(SPELL_BLOOM_BLUR_V_LOCATION, BLOOM_BLUR_V_SHADER,
				BLOOM_QUAD_SHADERS, null);
		bloomCompositePipeline = buildBloomPipeline(SPELL_BLOOM_COMPOSITE_LOCATION, BLOOM_COMPOSITE_SHADER,
				BLOOM_QUAD_SHADERS, BlendFunction.ADDITIVE);
		boolean bloomHOk = registerPipeline(bloomBlurHPipeline);
		boolean bloomVOk = registerPipeline(bloomBlurVPipeline);
		boolean bloomCompositeOk = registerPipeline(bloomCompositePipeline);
		bloomPipelinesRegistered = bloomHOk && bloomVOk && bloomCompositeOk;
		if (bloomPipelinesRegistered) {
			LOGGER.info("Registered VoiceSorcery spell bloom post-processing pipelines");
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
			Identifier vertexShader, @Nullable BlendFunction blend) {
		RenderPipeline.Builder builder = RenderPipeline.builder()
				.withLocation(location)
				.withVertexShader(vertexShader)
				.withFragmentShader(fragmentShader)
				.withSampler("Sampler0")
				.withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.QUADS)
				.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
				.withDepthWrite(false)
				.withCull(false);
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
				&& bloomCompositePipeline != null;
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
					.withTexture("Sampler0", profile.primaryMask(), SpellRenderPipelines::repeatLinearSampler)
					.withTexture("Sampler1", profile.secondaryMask(), SpellRenderPipelines::repeatLinearSampler)
					.withTexture("Sampler2", lut, SpellRenderPipelines::clampLinearSampler)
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
					.withTexture("Sampler0", profile.primaryMask(), SpellRenderPipelines::repeatLinearSampler)
					.withTexture("Sampler1", profile.secondaryMask(), SpellRenderPipelines::repeatLinearSampler)
					.withTexture("Sampler2", lut, SpellRenderPipelines::clampLinearSampler)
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
					.withTexture("Sampler0", texture, SpellRenderPipelines::repeatLinearSampler)
					.withTexture("Sampler1", texture, SpellRenderPipelines::repeatLinearSampler)
					.withTexture("Sampler2", lut, SpellRenderPipelines::clampLinearSampler)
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
	 * Iris-compatible core render type. Iris 1.21.11 maps overrides by the
	 * identity of vanilla {@code RenderPipelines} constants. Additive Effects
	 * use vanilla {@code EYES}, which Iris maps to the shaderpack's emissive
	 * entity program so their glow reaches the pack's bloom pass. Non-additive
	 * dark cores (vortex/rend) stay on {@code ENTITY_TRANSLUCENT_EMISSIVE} so
	 * they never feed bloom. Both use RGBA mask textures because shaderpacks
	 * may ignore vertex alpha.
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
	 * vanilla {@code EYES} emissive pipeline so glowing layers feed the
	 * shaderpack's own bloom while the dark core stays translucent.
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
	 * Maps a bundled grayscale mask to its RGBA white-RGB/alpha-luminance copy.
	 * Textures outside the bundled mask set (such as the already-RGBA
	 * {@code glow.png}) are returned unchanged.
	 */
	static @Nullable Identifier irisMaskTexture(@Nullable Identifier texture) {
		if (texture == null || !"voicesorcery".equals(texture.getNamespace())) {
			return texture;
		}
		String path = texture.getPath();
		if (!path.startsWith(MASK_DIR_PREFIX)) {
			return texture;
		}
		String name = path.substring(MASK_DIR_PREFIX.length());
		if (!IRIS_ALPHA_MASKS.contains(name)) {
			return texture;
		}
		return Identifier.fromNamespaceAndPath(texture.getNamespace(), IRIS_ALPHA_MASK_PREFIX + name);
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
		try {
			// Backed by the exact RenderPipelines.EYES instance, which Iris maps
			// to its emissive entity program (e.g. shaderpack gbuffers_spidereyes
			// writing to the pack's emissive buffer consumed by bloom).
			RenderType type = RenderTypes.eyes(texture);
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build Iris emissive render type for '{}': {}",
					texture, failure.toString());
			return null;
		}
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
		try {
			// Backed by the exact RenderPipelines.ENTITY_TRANSLUCENT_EMISSIVE
			// instance that IrisPipelines.coreShaderMap recognizes.
			RenderType type = RenderTypes.entityTranslucentEmissive(texture, false);
			if (type != null) {
				RENDER_TYPE_CACHE.put(key, type);
			}
			return type;
		} catch (Throwable failure) {
			LOGGER.warn("Could not build Iris translucent render type for '{}': {}",
					texture, failure.toString());
			return null;
		}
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
						.withTexture("Sampler0", profile.primaryMask(), SpellRenderPipelines::repeatLinearSampler)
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
						.withTexture("Sampler0", profile.primaryMask(), SpellRenderPipelines::repeatLinearSampler)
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
						.withTexture("Sampler0", texture, SpellRenderPipelines::repeatLinearSampler)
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

	private static com.mojang.blaze3d.textures.GpuSampler repeatLinearSampler() {
		return RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
	}

	private static com.mojang.blaze3d.textures.GpuSampler clampLinearSampler() {
		return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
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
