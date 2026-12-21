package dev.voicesorcery.client.render.vfx;

import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Lightweight per-active-visual GeckoLib animatable state wrapper keyed by the
 * visual id in {@link SpellGeckoRenderer}. Lifecycle phases map to the asset
 * contract clips: {@code spawn} on start (hold last), {@code idle} looping
 * while active, and {@code trigger} on PULSE/IMPACT (hold last).
 */
public final class SpellGeckoAnimatable implements GeoAnimatable {
	private static final RawAnimation SPAWN = RawAnimation.begin().thenPlayAndHold("spawn");
	private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
	private static final RawAnimation TRIGGER = RawAnimation.begin().thenPlayAndHold("trigger");

	private final String modelId;
	private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
	private volatile SpellGeckoRenderData data;

	public SpellGeckoAnimatable(String modelId) {
		this.modelId = modelId == null ? "" : modelId;
		this.data = SpellGeckoRenderData.empty(this.modelId);
	}

	public String modelId() {
		return modelId;
	}

	SpellGeckoRenderData data() {
		return data;
	}

	void update(SpellGeckoRenderData data) {
		this.data = data == null ? SpellGeckoRenderData.empty(modelId) : data;
	}

	GeckoAnimationState.Phase currentPhase() {
		SpellGeckoRenderData current = data;
		return GeckoAnimationState.phaseFor(modelId, current.ageSeconds(),
				current.triggerAgeSeconds(), current.ending());
	}

	@Override
	public void registerControllers(software.bernie.geckolib.animatable.manager.AnimatableManager.ControllerRegistrar controllers) {
		AnimationController<SpellGeckoAnimatable> lifecycle = new AnimationController<>(
				"lifecycle", 0, state -> switch (currentPhase()) {
					case SPAWN -> state.setAndContinue(SPAWN);
					case IDLE -> state.setAndContinue(IDLE);
					case TRIGGER -> state.setAndContinue(TRIGGER);
				});
		controllers.add(lifecycle);
	}

	@Override
	public AnimatableInstanceCache getAnimatableInstanceCache() {
		return cache;
	}
}
