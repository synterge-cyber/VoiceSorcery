package dev.voicesorcery.program.model;

import java.util.Objects;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

public record EffectNode(
		String id,
		Identifier effect,
		@Nullable Identifier mutation,
		double potency,
		boolean primary
) implements ProgramNode {
	public EffectNode {
		Objects.requireNonNull(id, "id");
		if (potency == 0.0) {
			potency = 1.0;
		}
	}

	public static EffectNode of(String id, Identifier effect, @Nullable Identifier mutation, double potency, boolean primary) {
		return new EffectNode(id, effect, mutation, potency, primary);
	}

	public EffectNode withId(String newId) {
		return new EffectNode(newId, effect, mutation, potency, primary);
	}

	@Override
	public NodeCategory category() {
		return NodeCategory.EFFECT;
	}
}
