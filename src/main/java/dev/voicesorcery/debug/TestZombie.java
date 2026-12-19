package dev.voicesorcery.debug;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.zombie.Zombie;

/**
 * Selftest mob with no AI goals but normal living-entity physics (gravity and
 * knockback). NoAI zombies were observed resetting knockback and never moving,
 * which would make Gale assertions vacuous.
 */
public final class TestZombie extends Zombie {
	public TestZombie(ServerLevel level) {
		super(EntityType.ZOMBIE, level);
	}

	public TestZombie disableAiGoals() {
		this.goalSelector.removeAllGoals(goal -> true);
		this.targetSelector.removeAllGoals(goal -> true);
		this.setNoAi(false);
		this.setPersistenceRequired();
		return this;
	}
}
