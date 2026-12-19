package dev.voicesorcery.program.compile;

import java.util.List;
import java.util.Objects;

import dev.voicesorcery.program.model.CostNode;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerNode;

/** Immutable compiled operation DAG/tree with resolved typed node params. */
public sealed interface CompiledOp permits CompiledOp.EmitterOp, CompiledOp.EffectOp, CompiledOp.ShapeOp,
		CompiledOp.TimingOp, CompiledOp.TriggerOp, CompiledOp.CostOp {
	String nodeId();

	List<Child> children();

	record Child(ProgramPort port, CompiledOp op) {
		public Child {
			Objects.requireNonNull(port, "port");
			Objects.requireNonNull(op, "op");
		}
	}

	record EmitterOp(String nodeId, EmitterNode node, List<Child> children) implements CompiledOp {
		public EmitterOp {
			children = List.copyOf(children);
		}
	}

	record EffectOp(String nodeId, EffectNode node, List<Child> children) implements CompiledOp {
		public EffectOp {
			children = List.copyOf(children);
		}
	}

	record ShapeOp(String nodeId, ShapeNode node, List<Child> children) implements CompiledOp {
		public ShapeOp {
			children = List.copyOf(children);
		}
	}

	record TimingOp(String nodeId, TimingNode node, List<Child> children) implements CompiledOp {
		public TimingOp {
			children = List.copyOf(children);
		}
	}

	record TriggerOp(String nodeId, TriggerNode node, List<Child> children) implements CompiledOp {
		public TriggerOp {
			children = List.copyOf(children);
		}
	}

	record CostOp(String nodeId, CostNode node, List<Child> children) implements CompiledOp {
		public CostOp {
			children = List.copyOf(children);
		}
	}
}
