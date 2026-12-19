package dev.voicesorcery.program.model;

import java.util.Objects;

public record ProgramEdge(String from, ProgramPort port, String to) {
	public ProgramEdge {
		Objects.requireNonNull(from, "from");
		Objects.requireNonNull(port, "port");
		Objects.requireNonNull(to, "to");
	}
}
