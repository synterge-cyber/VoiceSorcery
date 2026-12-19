package dev.voicesorcery.program.compile;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.validate.ProgramValidator;
import org.jetbrains.annotations.Nullable;

public record CompileContext(
		BalanceDefaults balance,
		ServerConfig config,
		@Nullable ProgramValidator.ValidationContext validationContext
) {
	public CompileContext {
		if (balance == null) {
			balance = BalanceDefaults.defaults();
		}
		if (config == null) {
			config = new ServerConfig();
		}
	}

	public CompileContext() {
		this(null, null, null);
	}

	public static CompileContext defaults() {
		return new CompileContext();
	}

	public static CompileContext of(ServerConfig config) {
		return new CompileContext(config == null ? BalanceDefaults.defaults() : config.toBalanceDefaults(), config, null);
	}
}
