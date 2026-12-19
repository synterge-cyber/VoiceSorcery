package dev.voicesorcery.debug;

import java.util.UUID;

import com.mojang.authlib.GameProfile;

import net.fabricmc.fabric.api.entity.FakePlayer;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.scores.PlayerTeam;
import org.jetbrains.annotations.Nullable;

/**
 * Selftest-only ServerPlayer. FakePlayer is invulnerable and always returns no
 * scoreboard team, so this subclass makes it damageable and exposes an optional
 * team for same-team friendly-fire checks without touching production rules.
 */
public final class TestDummyPlayer extends FakePlayer {
	private @Nullable PlayerTeam teamOverride;

	public TestDummyPlayer(ServerLevel level, UUID uuid, String name) {
		super(level, new GameProfile(uuid, name));
	}

	@Override
	public boolean isInvulnerableTo(ServerLevel world, DamageSource damageSource) {
		return false;
	}

	@Override
	public @Nullable PlayerTeam getTeam() {
		return teamOverride != null ? teamOverride : super.getTeam();
	}

	public void setTeamOverride(@Nullable PlayerTeam team) {
		this.teamOverride = team;
	}
}
