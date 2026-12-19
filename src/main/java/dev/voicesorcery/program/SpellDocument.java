package dev.voicesorcery.program;

/**
 * Versioned canonical spell document. Schema 1 is the legacy simple-forge
 * {@code Blueprint}; schema 2 is a {@code SpellProgram} graph.
 */
public interface SpellDocument {
	int schema();

	/** Canonical source JSON for this document (no config/caps/tier). */
	String canonicalJson();
}
