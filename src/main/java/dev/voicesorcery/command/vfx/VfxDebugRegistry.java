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
	public static final String FORM_FLICK = "flick";
	public static final String FORM_CONE = "cone";
	public static final String FORM_SPLIT = "split";
	public static final String FORM_PIERCE = "pierce";
	public static final String FORM_ZONE = "zone";
	public static final String FORM_BLINK = "blink";
	public static final String FORM_DETONATE = "detonate";
	public static final String FORM_SIGIL = "sigil";
	public static final String FORM_SKYFALL = "skyfall";
	public static final String FORM_WARD = "ward";
	public static final String FORM_AURA = "aura";
	public static final String MODIFIER_CHAIN = "chain";
	public static final String MODIFIER_SPLIT = "split";
	public static final String MODIFIER_PIERCE = "pierce";
	public static final String MODIFIER_DETONATE = "detonate";
	public static final int MAX_CHAIN_PREVIEW_JUMPS = 3;
	public static final int MAX_SPLIT_PREVIEW_CHILDREN = 2;
	public static final int FLICK_PREVIEW_LIFETIME_TICKS = 16;
	public static final int SPLIT_PREVIEW_DURATION_TICKS = 14;
	public static final int ZONE_PREVIEW_DURATION_TICKS = 100;
	public static final int ZONE_PREVIEW_INTERVAL_TICKS = 20;
	public static final int SIGIL_PREVIEW_DURATION_TICKS = 200;
	public static final int SIGIL_PREVIEW_ARM_TICKS = 10;
	public static final int SIGIL_PREVIEW_INTERVAL_TICKS = 20;
	public static final int SKYFALL_PREVIEW_COUNT = 4;
	public static final int SKYFALL_PREVIEW_DELAY_TICKS = 8;
	public static final int SKYFALL_PREVIEW_INTERVAL_TICKS = 10;
	public static final int WARD_PREVIEW_DURATION_TICKS = 100;
	public static final int AURA_PREVIEW_DURATION_TICKS = 100;
	public static final int AURA_PREVIEW_INTERVAL_TICKS = 20;
	public static final double AURA_PREVIEW_Y_OFFSET = -0.8;
	public static final double DEFAULT_CONE_HALF_ANGLE_DEGREES = 30.0;
	public static final double DEFAULT_SPLIT_SPREAD_DEGREES = 25.0;
	private static final double[] PIERCE_PREVIEW_FRACTIONS = { 0.42, 0.66, 0.88 };

	private static final Map<String, FormHandler> FORMS = new LinkedHashMap<>();
	private static final Map<String, ModifierHandler> MODIFIERS = new LinkedHashMap<>();

	static {
		registerForm(FORM_BEAM, new BeamHandler());
		registerForm(FORM_FLICK, new FlickHandler());
		registerForm(FORM_CONE, new ConeHandler());
		registerForm(FORM_SPLIT, new SplitHandler());
		registerForm(FORM_PIERCE, new PierceHandler());
		registerForm(FORM_ZONE, new ZoneHandler());
		registerForm(FORM_BLINK, new BlinkHandler());
		registerForm(FORM_DETONATE, new DetonateHandler());
		registerForm(FORM_SIGIL, new SigilHandler());
		registerForm(FORM_SKYFALL, new SkyfallHandler());
		registerForm(FORM_WARD, new WardHandler());
		registerForm(FORM_AURA, new AuraHandler());
		registerModifier(MODIFIER_CHAIN, new ChainModifierHandler());
		registerModifier(MODIFIER_SPLIT, new SplitModifierHandler());
		registerModifier(MODIFIER_PIERCE, new PierceModifierHandler());
		registerModifier(MODIFIER_DETONATE, new DetonateModifierHandler());
	}

	private VfxDebugRegistry() {
	}

	@FunctionalInterface
	public interface ChainTargetLocator {
		/** Returns nearby entity target centers around the beam endpoint, nearest first. */
		List<Vec3> targetsNear(Vec3 endpoint, double radius, int maxTargets);
	}

	@FunctionalInterface
	public interface BlinkArrivalResolver {
		/**
		 * Resolves a safe cosmetic arrival point for the debug Blink preview along
		 * the look ray. The server implementation clips against loaded terrain so
		 * looking at the ground never places the arrival anchor underground.
		 */
		Vec3 resolve(Vec3 origin, Vec3 lookDirection, double requestedDistance);
	}

	public record DebugContext(
			Vec3 origin,
			Vec3 lookDirection,
			@Nullable ChainTargetLocator chainTargets,
			@Nullable BlinkArrivalResolver blinkArrival,
			@Nullable Vec3 blinkDeparture,
			int casterEntityId
	) {
		public DebugContext(Vec3 origin, Vec3 lookDirection, @Nullable ChainTargetLocator chainTargets) {
			this(origin, lookDirection, chainTargets, null, null, -1);
		}

		public DebugContext(Vec3 origin, Vec3 lookDirection, @Nullable ChainTargetLocator chainTargets,
				@Nullable BlinkArrivalResolver blinkArrival) {
			this(origin, lookDirection, chainTargets, blinkArrival, null, -1);
		}

		public DebugContext(Vec3 origin, Vec3 lookDirection, @Nullable ChainTargetLocator chainTargets,
				@Nullable BlinkArrivalResolver blinkArrival, @Nullable Vec3 blinkDeparture) {
			this(origin, lookDirection, chainTargets, blinkArrival, blinkDeparture, -1);
		}

		public DebugContext {
			origin = origin == null ? Vec3.ZERO : origin;
			lookDirection = normalizeLook(lookDirection);
			if (chainTargets == null) {
				chainTargets = (endpoint, radius, maxTargets) -> List.of();
			}
			casterEntityId = Math.max(-1, casterEntityId);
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
			String id = normalizeId(modifier);
			return MODIFIER_CHAIN.equals(id) || MODIFIER_PIERCE.equals(id)
					|| MODIFIER_DETONATE.equals(id);
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 endpoint = origin.add(context.lookDirection().scale(spec.range()));
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.beam(
					visualId, effectId(spec), null, origin, endpoint, 1,
					spec.weight(), spec.visualMagnitude(), context.casterEntityId());
			return List.of(new DebugEmission(payload, origin, endpoint, spec.range()));
		}
	}

	private static final class FlickHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			String id = normalizeId(modifier);
			return MODIFIER_CHAIN.equals(id) || MODIFIER_SPLIT.equals(id)
					|| MODIFIER_PIERCE.equals(id) || MODIFIER_DETONATE.equals(id);
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 direction = context.lookDirection();
			Vec3 endpoint = origin.add(direction.scale(spec.range()));
			int lifetime = FLICK_PREVIEW_LIFETIME_TICKS;
			Vec3 velocity = endpoint.subtract(origin).scale(1.0 / lifetime);
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.flick(
					visualId, effectId(spec), null, origin, velocity, lifetime,
					spec.radius(), 1, spec.weight(), spec.visualMagnitude());
			return List.of(new DebugEmission(payload, origin, endpoint,
					Math.max(spec.range(), spec.radius())));
		}
	}

	private static final class ConeHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			return MODIFIER_CHAIN.equals(normalizeId(modifier));
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 direction = context.lookDirection();
			Vec3 endpoint = origin.add(direction.scale(spec.range()));
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.cone(
					visualId, effectId(spec), null, origin, direction, spec.range(),
					DEFAULT_CONE_HALF_ANGLE_DEGREES, 0, spec.weight(), spec.visualMagnitude());
			return List.of(new DebugEmission(payload, origin, endpoint, spec.range()));
		}
	}

	private static final class SplitHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			return false;
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 direction = context.lookDirection();
			double ahead = Math.max(1.5, Math.min(4.0, spec.range()));
			Vec3 point = origin.add(direction.scale(ahead));
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.split(
					visualId, effectId(spec), null, point, direction, spec.radius(),
					DEFAULT_SPLIT_SPREAD_DEGREES, MAX_SPLIT_PREVIEW_CHILDREN,
					SPLIT_PREVIEW_DURATION_TICKS, spec.weight(), spec.visualMagnitude());
			Vec3 endpoint = point.add(direction.scale(Math.max(0.75, spec.radius())));
			return List.of(new DebugEmission(payload, point, endpoint,
					Math.max(spec.radius(), 1.0)));
		}
	}

	private static final class PierceHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			return false;
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 direction = context.lookDirection();
			double ahead = Math.max(1.5, Math.min(6.0, spec.range() * 0.5));
			Vec3 point = origin.add(direction.scale(ahead));
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.pierce(
					visualId, effectId(spec), null, point, direction, spec.radius(), 1,
					spec.weight(), spec.visualMagnitude());
			Vec3 endpoint = point.add(direction.scale(Math.max(0.75, spec.radius())));
			return List.of(new DebugEmission(payload, point, endpoint,
					Math.max(spec.radius(), 1.0)));
		}
	}

	private static final class ZoneHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			String id = normalizeId(modifier);
			return MODIFIER_CHAIN.equals(id) || MODIFIER_DETONATE.equals(id);
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 direction = context.lookDirection();
			double ahead = Math.max(1.5, Math.min(4.0, spec.range()));
			Vec3 point = origin.add(direction.scale(ahead));
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.anchorStart(
					visualId, FORM_ZONE, effectId(spec), null, point, spec.radius(),
					ZONE_PREVIEW_DURATION_TICKS, 0, ZONE_PREVIEW_INTERVAL_TICKS, 0,
					spec.weight(), spec.visualMagnitude());
			return List.of(new DebugEmission(payload, point, point, Math.max(spec.radius(), 1.0)));
		}
	}

	private static final class BlinkHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			String id = normalizeId(modifier);
			return MODIFIER_CHAIN.equals(id) || MODIFIER_DETONATE.equals(id);
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 eyeOrigin = context.origin();
			Vec3 direction = context.lookDirection();
			double requestedDistance = Math.max(1.0, spec.range());
			Vec3 departure = context.blinkDeparture() != null && isFiniteVec(context.blinkDeparture())
					? context.blinkDeparture() : eyeOrigin;
			Vec3 arrival = departure.add(direction.scale(requestedDistance));
			BlinkArrivalResolver resolver = context.blinkArrival();
			if (resolver != null) {
				Vec3 resolved = resolver.resolve(eyeOrigin, direction, requestedDistance);
				if (resolved != null && isFiniteVec(resolved)) {
					arrival = resolved;
				}
			}
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.blink(
					visualId, effectId(spec), null, departure, arrival, spec.radius(),
					FormVisualEvents.BLINK_VISUAL_TICKS, spec.weight(), spec.visualMagnitude());
			return List.of(new DebugEmission(payload, departure, arrival,
					Math.max(requestedDistance, spec.radius())));
		}
	}

	private static boolean isFiniteVec(Vec3 value) {
		return value != null && Double.isFinite(value.x) && Double.isFinite(value.y)
				&& Double.isFinite(value.z);
	}

	private static final class DetonateHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			return false;
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 direction = context.lookDirection();
			double ahead = Math.max(1.5, Math.min(6.0, spec.range() * 0.5));
			Vec3 point = origin.add(direction.scale(ahead));
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.detonateImpact(
					visualId, effectId(spec), null, point, spec.radius(),
					spec.weight(), spec.visualMagnitude());
			return List.of(new DebugEmission(payload, point, point, Math.max(spec.radius(), 1.0)));
		}
	}

	private static final class SigilHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			String id = normalizeId(modifier);
			return MODIFIER_CHAIN.equals(id) || MODIFIER_DETONATE.equals(id);
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 direction = context.lookDirection();
			double ahead = Math.max(1.5, Math.min(4.0, spec.range()));
			Vec3 point = origin.add(direction.scale(ahead));
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.anchorStart(
					visualId, FORM_SIGIL, effectId(spec), null, point, spec.radius(),
					SIGIL_PREVIEW_DURATION_TICKS, SIGIL_PREVIEW_ARM_TICKS,
					SIGIL_PREVIEW_INTERVAL_TICKS, 0, spec.weight(), spec.visualMagnitude());
			return List.of(new DebugEmission(payload, point, point, Math.max(spec.radius(), 1.0)));
		}
	}

	private static final class SkyfallHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			String id = normalizeId(modifier);
			return MODIFIER_CHAIN.equals(id) || MODIFIER_DETONATE.equals(id);
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 direction = context.lookDirection();
			double ahead = Math.max(1.5, Math.min(8.0, spec.range()));
			Vec3 point = origin.add(direction.scale(ahead));
			int count = SKYFALL_PREVIEW_COUNT;
			double spacing = Math.max(1.5, Math.min(8.0, spec.radius() * 0.35));
			int interval = SKYFALL_PREVIEW_INTERVAL_TICKS;
			int duration = SKYFALL_PREVIEW_DELAY_TICKS + (count - 1) * interval + 24;
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.skyfallStart(
					visualId, effectId(spec), null, point, spec.radius(), spacing,
					duration, SKYFALL_PREVIEW_DELAY_TICKS, interval, count,
					spec.weight(), spec.visualMagnitude());
			return List.of(new DebugEmission(payload, point, point,
					Math.max(spec.radius(), Math.max(1.0, spacing))));
		}
	}

	private static final class WardHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			String id = normalizeId(modifier);
			return MODIFIER_CHAIN.equals(id) || MODIFIER_DETONATE.equals(id);
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 origin = context.origin();
			Vec3 direction = context.lookDirection();
			double ahead = Math.max(1.5, Math.min(4.0, spec.range()));
			Vec3 point = origin.add(direction.scale(ahead));
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.wardStart(
					visualId, effectId(spec), null, point, direction, spec.radius(),
					WARD_PREVIEW_DURATION_TICKS, spec.weight(), spec.visualMagnitude());
			return List.of(new DebugEmission(payload, point, point, Math.max(spec.radius(), 1.0)));
		}
	}

	private static final class AuraHandler implements FormHandler {
		@Override
		public boolean supportsModifier(String modifier) {
			String id = normalizeId(modifier);
			return MODIFIER_CHAIN.equals(id) || MODIFIER_DETONATE.equals(id);
		}

		@Override
		public List<DebugEmission> emit(VfxDebugSpec spec, DebugContext context) {
			Vec3 point = context.origin().add(0.0, AURA_PREVIEW_Y_OFFSET, 0.0);
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.auraStart(
					visualId, effectId(spec), null, point, spec.radius(),
					AURA_PREVIEW_DURATION_TICKS, AURA_PREVIEW_INTERVAL_TICKS,
					spec.weight(), spec.visualMagnitude());
			return List.of(new DebugEmission(payload, point, point, Math.max(spec.radius(), 1.0)));
		}
	}

	/** Hybrid GeckoLib forms support the optional {@code trigger}/{@code pulse} preview flag. */
	public static boolean supportsTriggerPreview(@Nullable String form) {
		String id = normalizeId(form);
		return FORM_SIGIL.equals(id) || FORM_SKYFALL.equals(id)
				|| FORM_WARD.equals(id) || FORM_AURA.equals(id);
	}

	/**
	 * Appends a single trigger/pulse payload for each hybrid-form START emission
	 * so all three GeckoLib clips (spawn -> idle -> trigger) can be previewed.
	 */
	public static List<DebugEmission> appendTriggerPreview(List<DebugEmission> base) {
		if (base == null || base.isEmpty()) {
			return List.of();
		}
		List<DebugEmission> out = new ArrayList<>(base);
		for (DebugEmission emission : base) {
			if (emission == null || emission.payload() == null) {
				continue;
			}
			FormVisualS2C payload = emission.payload();
			if (payload.action() != FormVisualS2C.Action.START) {
				continue;
			}
			String form = normalizeId(payload.form());
			if (!supportsTriggerPreview(form)) {
				continue;
			}
			Vec3 point = new Vec3(payload.x(), payload.y(), payload.z());
			Identifier effect = payload.effect().isEmpty() ? null : VoiceSorcery.id(payload.effect());
			Identifier mutation = payload.mutation().isEmpty() ? null : VoiceSorcery.id(payload.mutation());
			FormVisualS2C trigger = switch (form) {
				case FORM_SIGIL -> FormVisualEvents.anchorImpact(payload.visualId(), FORM_SIGIL,
						effect, mutation, point, payload.radius(), payload.weight(),
						payload.visualMagnitude());
				case FORM_SKYFALL -> FormVisualEvents.skyfallImpact(payload.visualId(), effect, mutation,
						point, payload.radius(), Math.max(1, payload.count()), payload.weight(),
						payload.visualMagnitude());
				case FORM_WARD -> FormVisualEvents.wardImpact(payload.visualId(), effect, mutation,
						point, new Vec3(payload.dx(), payload.dy(), payload.dz()), payload.radius(),
						0, payload.weight(), payload.visualMagnitude());
				case FORM_AURA -> FormVisualEvents.auraImpact(payload.visualId(), effect, mutation,
						point, payload.radius(), 0, payload.weight(), payload.visualMagnitude());
				default -> null;
			};
			if (trigger != null) {
				out.add(new DebugEmission(trigger, point, emission.to(), emission.extent()));
			}
		}
		return out;
	}

	private static final class SplitModifierHandler implements ModifierHandler {
		@Override
		public boolean supportsForm(String form) {
			return FORM_FLICK.equals(normalizeId(form));
		}

		@Override
		public List<DebugEmission> decorate(List<DebugEmission> base, VfxDebugSpec spec,
				DebugContext context) {
			if (base == null || base.isEmpty()) {
				return List.of();
			}
			Vec3 anchor = null;
			Vec3 direction = context.lookDirection();
			for (DebugEmission emission : base) {
				if (emission == null) {
					continue;
				}
				if (FORM_FLICK.equals(normalizeId(emission.payload().form()))) {
					anchor = emission.to() != null ? emission.to() : emission.from();
					break;
				}
			}
			if (anchor == null) {
				anchor = base.get(0).to() != null ? base.get(0).to() : base.get(0).from();
			}
			long visualId = FormVisualEvents.nextVisualId();
			Vec3 point = anchor;
			FormVisualS2C payload = FormVisualEvents.split(
					visualId, effectId(spec), null, point, direction, spec.radius(),
					DEFAULT_SPLIT_SPREAD_DEGREES, MAX_SPLIT_PREVIEW_CHILDREN,
					SPLIT_PREVIEW_DURATION_TICKS, spec.weight(), spec.visualMagnitude());
			List<DebugEmission> emissions = new ArrayList<>(base);
			emissions.add(new DebugEmission(payload, point,
					point.add(direction.scale(Math.max(0.75, spec.radius()))),
					Math.max(spec.radius(), 1.0)));
			return emissions;
		}
	}

	private static final class PierceModifierHandler implements ModifierHandler {
		@Override
		public boolean supportsForm(String form) {
			String id = normalizeId(form);
			return FORM_FLICK.equals(id) || FORM_BEAM.equals(id);
		}

		@Override
		public List<DebugEmission> decorate(List<DebugEmission> base, VfxDebugSpec spec,
				DebugContext context) {
			if (base == null || base.isEmpty()) {
				return List.of();
			}
			DebugEmission baseEmission = null;
			for (DebugEmission emission : base) {
				if (emission == null) {
					continue;
				}
				String form = normalizeId(emission.payload().form());
				if (FORM_FLICK.equals(form) || FORM_BEAM.equals(form)) {
					baseEmission = emission;
					break;
				}
			}
			if (baseEmission == null) {
				return List.copyOf(base);
			}
			Vec3 start = baseEmission.from();
			Vec3 end = baseEmission.to() != null ? baseEmission.to() : start;
			Vec3 delta = end.subtract(start);
			if (delta.lengthSqr() < 1.0E-6) {
				delta = context.lookDirection().scale(Math.max(1.0, spec.range()));
				end = start.add(delta);
			}
			Vec3 direction = normalizeLook(delta);
			List<DebugEmission> emissions = new ArrayList<>(base);
			double extent = spec.radius();
			for (double fraction : PIERCE_PREVIEW_FRACTIONS) {
				Vec3 point = start.add(delta.scale(fraction));
				long visualId = FormVisualEvents.nextVisualId();
				FormVisualS2C payload = FormVisualEvents.pierce(
						visualId, effectId(spec), null, point, direction, extent, 1,
						spec.weight(), spec.visualMagnitude());
				emissions.add(new DebugEmission(payload, point,
						point.add(direction.scale(Math.max(0.5, extent))),
						Math.max(extent, 1.0)));
			}
			return emissions;
		}
	}

	private static final class DetonateModifierHandler implements ModifierHandler {
		@Override
		public boolean supportsForm(String form) {
			String id = normalizeId(form);
			return FORM_BEAM.equals(id) || FORM_FLICK.equals(id)
					|| FORM_BLINK.equals(id) || FORM_ZONE.equals(id)
					|| FORM_SIGIL.equals(id) || FORM_SKYFALL.equals(id)
					|| FORM_WARD.equals(id) || FORM_AURA.equals(id);
		}

		@Override
		public List<DebugEmission> decorate(List<DebugEmission> base, VfxDebugSpec spec,
				DebugContext context) {
			if (base == null || base.isEmpty()) {
				return List.of();
			}
			Vec3 anchor = null;
			for (DebugEmission emission : base) {
				if (emission == null) {
					continue;
				}
				String form = normalizeId(emission.payload().form());
				if (FORM_BEAM.equals(form) || FORM_FLICK.equals(form)
						|| FORM_BLINK.equals(form) || FORM_ZONE.equals(form)
						|| FORM_SIGIL.equals(form) || FORM_SKYFALL.equals(form)
						|| FORM_WARD.equals(form) || FORM_AURA.equals(form)) {
					anchor = emission.to() != null ? emission.to() : emission.from();
					break;
				}
			}
			if (anchor == null) {
				anchor = base.get(0).to() != null ? base.get(0).to() : base.get(0).from();
			}
			Vec3 point = anchor;
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualS2C payload = FormVisualEvents.detonateImpact(
					visualId, effectId(spec), null, point, spec.radius(),
					spec.weight(), spec.visualMagnitude());
			List<DebugEmission> emissions = new ArrayList<>(base);
			emissions.add(new DebugEmission(payload, point, point, Math.max(spec.radius(), 1.0)));
			return emissions;
		}
	}

	private static final class ChainModifierHandler implements ModifierHandler {
		@Override
		public boolean supportsForm(String form) {
			String id = normalizeId(form);
			return FORM_BEAM.equals(id) || FORM_FLICK.equals(id) || FORM_CONE.equals(id)
					|| FORM_ZONE.equals(id) || FORM_BLINK.equals(id)
					|| FORM_SIGIL.equals(id) || FORM_SKYFALL.equals(id)
					|| FORM_WARD.equals(id) || FORM_AURA.equals(id);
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
				String form = normalizeId(emission.payload().form());
				if (FORM_BEAM.equals(form) || FORM_FLICK.equals(form) || FORM_CONE.equals(form)
						|| FORM_ZONE.equals(form) || FORM_BLINK.equals(form)
						|| FORM_SIGIL.equals(form) || FORM_SKYFALL.equals(form)
						|| FORM_WARD.equals(form) || FORM_AURA.equals(form)) {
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
