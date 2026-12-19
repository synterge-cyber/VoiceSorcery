package dev.voicesorcery.progression;

import java.util.Objects;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.SpellDocumentCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.program.SpellDocument;

import org.jetbrains.annotations.Nullable;

/**
 * One known spell document (schema-1 Blueprint or schema-2 SpellProgram) in a
 * player's Codex. The signature is the canonical SHA-256 of the stable
 * document JSON; display name never participates.
 */
public record CodexEntry(String signature, SpellDocument document, long firstForgedAt, int inscriptionCount) {
	public CodexEntry {
		Objects.requireNonNull(signature, "signature");
		Objects.requireNonNull(document, "document");
		document = canonicalize(document);
		if (inscriptionCount < 0) {
			throw new IllegalArgumentException("inscriptionCount must be non-negative");
		}
	}

	public CodexEntry(String signature, Blueprint blueprint, long firstForgedAt, int inscriptionCount) {
		this(signature, (SpellDocument) Objects.requireNonNull(blueprint, "blueprint").canonical(),
				firstForgedAt, inscriptionCount);
	}

	private static SpellDocument canonicalize(SpellDocument document) {
		if (document instanceof Blueprint blueprint) {
			return blueprint.canonical();
		}
		if (document instanceof dev.voicesorcery.program.SpellProgram program) {
			return dev.voicesorcery.program.ProgramCanonicalizer.canonicalize(program);
		}
		throw new IllegalArgumentException("Unknown spell document: " + document);
	}

	public static CodexEntry firstForged(Blueprint blueprint, long timestamp) {
		Blueprint canonical = Objects.requireNonNull(blueprint, "blueprint").canonical();
		return new CodexEntry(SpellSignature.of(canonical), canonical, timestamp, 1);
	}

	public static CodexEntry firstForged(SpellDocument document, long timestamp) {
		Objects.requireNonNull(document, "document");
		SpellDocument canonical = canonicalize(document);
		return new CodexEntry(SpellSignature.of(canonical), canonical, timestamp, 1);
	}

	public @Nullable Blueprint blueprint() {
		return document instanceof Blueprint blueprint ? blueprint : null;
	}

	/** Schema-1 compatibility alias; null for graph codex entries. */
	public @Nullable Blueprint source() {
		return blueprint();
	}

	public CodexEntry withInscription() {
		return new CodexEntry(signature, document, firstForgedAt, inscriptionCount + 1);
	}

	/** Stable JSON used by codecs and debug output. */
	public String canonicalJson() {
		return SpellDocumentCodec.encode(document);
	}
}
