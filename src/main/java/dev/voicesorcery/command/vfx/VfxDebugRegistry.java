package dev.voicesorcery.command.vfx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.spell.FormVisualEvents;

import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Registry-driven dispatch for the {@code /voicesorcery vfx} debug command.
 * Later VFX sessions can register additional forms/modifiers here without
 * changing command argument parsing. Handlers only build cosmetic
 * {@link FormVisualEvents} payloads; they never touch gameplay state.
 */
public final class VfxDebugRegistry {
	public static final String FORM_BEAM = "beam";
	public static final String MODIFIER_CHAIN = "chain";
	public static final int MAX_CHAIN_PREVIEW_JUMPS = 3;

	private static final Map<String, FormHandler> FORMS = new LinkedHashMap<>();
	private static final Map<String, ModifierHandler> MODIFIERS = new LinkedHashMap<>();

	static {
		registerForm(FORM_BEAM, new BeamHandler());
		registerModifier(MODIFIER_CHAIN, new ChainModifierHandler());
	}

	private VfxDebugRegistry() {
	}

	@FunctionalInterface
	public interface ChainTargetLocator {
		/** Returns nearby entity target centers around the beam endpoint, nearest first. */
		List<Vec3> targetsNear(Vec3 endpoint, double radius, int maxTargets);
	}

	public record DebugContext(
			Vec3 origin,
			Vec3 lookDirection,
			@Nullable ChainTargetLocator chainTargets
	) {
		public DebugContext {
			origin = origin == null ? Vec3.ZERO : origin;
			lookDirection = normalizeLook(lookDirection);
			if (chainTargets == null) {
				chainTargets = (endpoint, radius, maxTargets) -> List.of();
			}
		}
	}

	public record DebugEmission(
			FormVisualS2C payload,
			Vec3 from,
			@Nullable Vec3 to,
			double extent
	) {
		public DebugEmission {
			Objects.requireNonNull(payload, "payload");
			from = from == null ? Vec3.ZERO : from;
			extent = Double.isFinite(extent) ? Math.max(0.0, extent) : 0.0;
		}
	}

	public interface FormHandler {
		boolean supportsModifier(String modifier);

		List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context);
	}

	public interface ModifierHandler {
		boolean supportsForm(String form);

		List<DebugEmission> decorate(List<DebugEmission> base, VfxDebugSpec spec, DebugContext context);
	}

	public static synchronized void registerForm(String id, FormHandler handler) {
		String key = normalizeId(id);
		if (key.isEmpty() || handler == null) {
			throw new IllegalArgumentException("VFX debug form id and handler are required");
		}
		FORMS.put(key, handler);
	}

	public static synchronized void registerModifier(String id, ModifierHandler handler) {
		String key = normalizeId(id);
		if (key.isEmpty() || handler == null) {
			throw new IllegalArgumentException("VFX debug modifier id and handler are required");
		}
		MODIFIERS.put(key, handler);
	}

	public static synchronized @Nullable FormHandler form(@Nullable String id) {
		return FORMS.get(normalizeId(id));
	}

	public static synchronized @Nullable ModifierHandler modifier(@Nullable String id) {
		return MODIFIERS.get(normalizeId(id));
	}

	public static synchronized Set<String> formIds() {
		return Collections.unmodifiableSet(new LinkedHashSet<>(FORMS.keySet()));
	}

	public static synchronized Set<String> modifierIds() {
		return Collections.unmodifiableSet(new LinkedHashSet<>(MODIFIERS.keySet()));
	}

	public static String normalizeId(@Nullable String raw) {
		if (raw == null) {
			return "";
		}
		String value = raw.trim().toLowerCase(Locale.ROOT);
		int colon = value.indexOf(':');
		if (colon >= 0) {
			value = value.substring(colon + 1);
		}
		return value.trim();
	}

	/** Deterministic 3-target fallback preview used when no entities are near the beam endpoint. */
	public static List<Vec3> syntheticChainTargets(Vec3 endpoint, Vec3 lookDirection, double radius) {
		Vec3 safeEndpoint = endpoint == null ? Vec3.ZERO : endpoint;
		Vec3 forward = normalizeLook(lookDirection);
		Vec3 right = cross(forward, new Vec3(0.0, 1.0, 0.0));
		if (right.lengthSqr() < 1.0E-8) {
			right = cross(forward, new Vec3(1.0, 0.0, 0.0));
		}
		if (right.lengthSqr() < 1.0E-8) {
			right = new Vec3(1.0, 0.0, 0.0);
		}
		right = right.normalize();
		Vec3 up = cross(right, forward);
		if (up.lengthSqr() < 1.0E-8) {
			up = new Vec3(0.0, 1.0, 0.0);
		}
		up = up.normalize();
		double safeRadius = Double.isFinite(radius) ? Math.max(0.0, radius) : 0.0;
		double spread = Math.max(1.2, Math.min(3.0, safeRadius > 0.0 ? safeRadius * 0.75 : 1.5));
		return List.of(
				safeEndpoint.add(right.scale(spread * 0.90)).add(up.scale(spread * 0.25))
						.add(forward.scale(spread * 0.15)),
				safeEndpoint.add(right.scale(-spread * 0.55)).add(up.scale(spread * 0.80))
						.add(forward.scale(-spread * 0.10)),
				safeEndpoint.add(right.scale(-spread * 0.35)).add(up.scale(-spread * 0.65))
						.add(forward.scale(spread * 0.25)));
	}

	private static Vec3 normalizeLook(@Nullable Vec3 direction) {
		if (direction == null || direction.lengthSqr() < 1.0E-8) {
			return new Vec3(0.0, 0.0, 1.0);
		}
		return direction.normalize();
	}

	private static Vec3 cross(Vec3 first, Vec3 second) {
		return new Vec3(
				first.y * second.z - first.z * second.y,
				first.z * second.x - first.x * second.z,
				first.x * second.y - first.y * second.x);
	}

	private static Identifier effectId(VfxDebugSpec spec) {
		return VoiceSorcery.id(spec.effect());
	}

	private static final class BeamHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			return MODIFIER_CHAIN.equals(normalizeId(modifier));
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 endpoint = origin.add(context.lookDirection().scale(spec.range()));
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.beam(
					visualId, effectId(spec), null, origin, endpoint, 1,
					spec.weight(), spec.visualMagnitude());
			return List.of(new DebugEmission(payload, origin, endpoint, spec.range()));
		}
	}

	private static final class ChainModifierHandler implements ModifierHandler {
		@Override
		public boolean supportsForm(String form) {
			return FORM_BEAM.equals(normalizeId(form));
		}

		@Override
		public List<DebugEmission> decorate(List<DebugEmission> base, VfxDebugSpec spec, DebugContext context) {
			if (base == null || base.isEmpty()) {
				return List.of();
			}
			Vec3 anchor = null;
			for (DebugEmission emission : base) {
				if (emission == null) {
					continue;
				}
				if (FORM_BEAM.equals(normalizeId(emission.payload().form()))) {
					anchor = emission.to() != null ? emission.to() : emission.from();
					break;
				}
			}
			if (anchor == null) {
				return List.copyOf(base);
			}
			List<Vec3> targets = null;
			ChainTargetLocator locator = context.chainTargets();
			if (locator != null) {
				targets = locator.targetsNear(anchor, spec.radius(), MAX_CHAIN_PREVIEW_JUMPS);
			}
			if (targets == null || targets.isEmpty()) {
				targets = syntheticChainTargets(anchor, context.lookDirection(), spec.radius());
			}
			List<DebugEmission> emissions = new ArrayList<>(base);
			List<DebugEmission> jumps = buildChainJumps(emissions, anchor, targets, spec);
			if (jumps.isEmpty()) {
				Vec3 fallbackAnchor = anchor;
				List<Vec3> fallbackTargets = syntheticChainTargets(
						fallbackAnchor, context.lookDirection(), spec.radius());
				buildChainJumps(emissions, fallbackAnchor, fallbackTargets, spec);
			}
			return emissions;
		}

		private static List<DebugEmission> buildChainJumps(List<DebugEmission> out, Vec3 anchor,
				List<Vec3> targets, VfxDebugSpec spec) {
			List<DebugEmission> added = new ArrayList<>();
			Vec3 previous = anchor;
			int jumps = 0;
			for (Vec3 target : targets) {
				if (jumps >= MAX_CHAIN_PREVIEW_JUMPS) {
					break;
				}
				if (target == null) {
					continue;
				}
				double distance = previous.distanceTo(target);
				if (!Double.isFinite(distance) || distance < 0.05) {
					continue;
				}
				long visualId = FormVisualEvents.nextVisualId();
				FormVisualS2C payload = FormVisualEvents.chain(
						visualId, effectId(spec), null, previous, target, 1,
						spec.weight(), spec.visualMagnitude());
				DebugEmission emission = new DebugEmission(payload, previous, target, distance);
				added.add(emission);
				out.add(emission);
				previous = target;
				jumps++;
			}
			return added;
		}
	}
}
