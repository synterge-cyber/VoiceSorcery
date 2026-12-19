package dev.voicesorcery.program.model;

public sealed interface ProgramNode permits EmitterNode, EffectNode, ShapeNode, TimingNode, TriggerNode, CostNode {
	String id();

	NodeCategory category();
}
