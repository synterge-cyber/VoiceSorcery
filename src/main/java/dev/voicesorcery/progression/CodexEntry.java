package dev.voicesorcery.progression;

import java.util.Objects;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintCodec;
import dev.voicesorcery.blueprint.SpellSignature;

/**
 * One known blueprint in a player's Codex. The signature is the canonical
 * SHA-256 of the stable blueprint JSON; display name never participates.
 */
public record CodexEntry(String signature, Blueprint blueprint, long firstForgedAt, int inscriptionCount) {
	public CodexEntry {
		Objects.requireNonNull(signature, "signature");
		Objects.requireNonNull(blueprint, "blueprint");
		blueprint = blueprint.canonical();
		if (inscriptionCount < 0) {
			throw new IllegalArgumentException("inscriptionCount must be non-negative");
		}
	}

	public static CodexEntry firstForged(Blueprint blueprint, long timestamp) {
		Blueprint canonical = Objects.requireNonNull(blueprint, "blueprint").canonical();
		return new CodexEntry(SpellSignature.of(canonical), canonical, timestamp, 1);
	}

	public CodexEntry withInscription() {
		return new CodexEntry(signature, blueprint, firstForgedAt, inscriptionCount + 1);
	}

	/** Stable JSON used by codecs and debug output. */
	public String canonicalJson() {
		return BlueprintCodec.encode(blueprint);
	}
}
