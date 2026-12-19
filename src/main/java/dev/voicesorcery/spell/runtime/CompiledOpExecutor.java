package dev.voicesorcery.spell.runtime;

import dev.voicesorcery.program.compile.CompiledOp;

/** Runtime facade that executes immutable compiled ops against a bounded cast instance. */
public final class CompiledOpExecutor {
	private CompiledOpExecutor() {
	}

	public static void execute(CastInstanceService service, ProgramRuntimeContext context, CompiledOp op) {
		service.executeCompiled(context, op);
	}
}
