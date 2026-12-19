package dev.voicesorcery.word;

import java.util.Objects;

import net.minecraft.resources.Identifier;

/**
 * A catalogued Word. Definitions live in code because each Word has behavior;
 * numeric weights are read from balance data by the cost model.
 */
public interface Word {
	Identifier id();

	WordCategory category();

	/** Initial numeric weight, used to populate {@code BalanceDefaults}. */
	int defaultWeight();

	Source source();

	enum Source {
		STARTER,
		RESEARCH
	}

	static void requireValidDefinition(Identifier id, int defaultWeight) {
		Objects.requireNonNull(id, "word id");
		if (defaultWeight < 0) {
			throw new IllegalArgumentException("Word weight must be non-negative: " + id);
		}
	}
}
