package dev.voicesorcery.program.validate;

import java.util.Objects;

import org.jetbrains.annotations.Nullable;

public record ProgramValidationError(ProgramError code, String detail, @Nullable String nodeId) {
	public ProgramValidationError {
		Objects.requireNonNull(code, "code");
		detail = detail == null ? "" : detail;
	}

	public String codeName() {
		return code.code();
	}

	public String translationKey() {
		return code.translationKey();
	}
}
