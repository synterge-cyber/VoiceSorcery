package dev.voicesorcery.program.compile;

import java.util.List;

import dev.voicesorcery.program.validate.ProgramValidationError;
import org.jetbrains.annotations.Nullable;

/** Immutable compiler result: either a compiled spell or validation errors. */
public final class CompileResult {
	private final @Nullable CompiledSpell compiled;
	private final List<ProgramValidationError> errors;

	private CompileResult(@Nullable CompiledSpell compiled, List<ProgramValidationError> errors) {
		this.compiled = compiled;
		this.errors = List.copyOf(errors);
	}

	public static CompileResult success(CompiledSpell compiled) {
		return new CompileResult(compiled, List.of());
	}

	public static CompileResult failure(List<ProgramValidationError> errors) {
		return new CompileResult(null, errors);
	}

	public boolean success() {
		return compiled != null && errors.isEmpty();
	}

	public boolean valid() {
		return success();
	}

	public boolean isSuccess() {
		return success();
	}

	public @Nullable CompiledSpell compiled() {
		return compiled;
	}

	public @Nullable CompiledSpell spell() {
		return compiled;
	}

	public List<ProgramValidationError> errors() {
		return errors;
	}

	public CompiledSpell orThrow() {
		if (compiled == null) {
			throw new IllegalArgumentException("Spell compilation failed: " + errors);
		}
		return compiled;
	}
}
