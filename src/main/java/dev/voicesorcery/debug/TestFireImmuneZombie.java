package dev.voicesorcery.debug;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.zombie.Zombie;

/** Selftest zombie that reports vanilla-style fire immunity without hard-coding a mob id in production. */
public final class TestFireImmuneZombie extends Zombie {
	public TestFireImmuneZombie(ServerLevel level) {
		super(EntityType.ZOMBIE, level);
	}

	public TestFireImmuneZombie disableAiGoals() {
		this.goalSelector.removeAllGoals(goal -> true);
		this.targetSelector.removeAllGoals(goal -> true);
		this.setNoAi(false);
		this.setPersistenceRequired();
		return this;
	}

	@Override
	public boolean fireImmune() {
		return true;
	}
}
