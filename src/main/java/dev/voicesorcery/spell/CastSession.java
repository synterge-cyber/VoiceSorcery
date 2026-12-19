package dev.voicesorcery.spell;

import java.util.UUID;

import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.ShoutProfile;

import net.minecraft.server.level.ServerPlayer;

/**
 * One active channel owned by a player. Created only on the server thread and
 * removed before execution so completion can never charge twice.
 */
public final class CastSession {
	public static final long NO_TICK = Long.MIN_VALUE / 4;

	private final UUID sessionId;
	private final ServerPlayer caster;
	private final UUID pageId;
	private final Blueprint blueprint;
	private final dev.voicesorcery.program.SpellProgram program;
	private final CompiledSpell compiledSpell;
	private CostModel.Preview preview;
	private final CastSource source;
	private CastMode castMode;
	private @org.jetbrains.annotations.Nullable ShoutProfile shoutProfile;
	private final long startGameTick;
	private final long baseEndGameTick;
	private final int startHotbarSlot;
	private final WandTier startWandTier;
	private long endGameTick;
	private int delayAddedTicks;
	private long lastDelayGameTick = NO_TICK;
	private CastState state = CastState.CHANNELING;

	public CastSession(
			UUID sessionId,
			ServerPlayer caster,
			UUID pageId,
			Blueprint blueprint,
			dev.voicesorcery.program.SpellProgram program,
			CompiledSpell compiledSpell,
			CostModel.Preview preview,
			CastSource source,
			CastMode castMode,
			@org.jetbrains.annotations.Nullable ShoutProfile shoutProfile,
			long startGameTick,
			int startHotbarSlot,
			WandTier startWandTier
	) {
		this.sessionId = sessionId;
		this.caster = caster;
		this.pageId = pageId;
		this.blueprint = blueprint;
		this.program = program;
		this.compiledSpell = compiledSpell;
		this.preview = preview;
		this.source = source == null ? CastSource.KEYBOARD : source;
		this.castMode = CastMode.fromNullable(castMode);
		this.shoutProfile = shoutProfile;
		this.startGameTick = startGameTick;
		this.baseEndGameTick = startGameTick + preview.channelTicks();
		this.endGameTick = baseEndGameTick;
		this.startHotbarSlot = startHotbarSlot;
		this.startWandTier = startWandTier;
	}

	public CompiledSpell compiledSpell() {
		return compiledSpell;
	}

	public CastMode mode() {
		return castMode;
	}

	public void setMode(CastMode mode) {
		this.castMode = CastMode.fromNullable(mode);
	}

	public @org.jetbrains.annotations.Nullable ShoutProfile shoutProfile() {
		return shoutProfile;
	}

	public void setShoutProfile(@org.jetbrains.annotations.Nullable ShoutProfile shoutProfile) {
		this.shoutProfile = shoutProfile;
	}

	public void setPreview(CostModel.Preview preview) {
		this.preview = preview == null ? this.preview : preview;
	}

	public int startHotbarSlot() {
		return startHotbarSlot;
	}

	public WandTier startWandTier() {
		return startWandTier;
	}

	public UUID sessionId() {
		return sessionId;
	}

	public ServerPlayer caster() {
		return caster;
	}

	public UUID playerId() {
		return caster.getUUID();
	}

	public UUID pageId() {
		return pageId;
	}

	public Blueprint blueprint() {
		return blueprint;
	}

	public dev.voicesorcery.program.SpellProgram program() {
		return program;
	}

	public CostModel.Preview preview() {
		return preview;
	}

	public CastSource source() {
		return source;
	}

	public long startGameTick() {
		return startGameTick;
	}

	public long baseEndGameTick() {
		return baseEndGameTick;
	}

	public long endGameTick() {
		return endGameTick;
	}

	public void extendEndTick(int extraTicks) {
		this.endGameTick += extraTicks;
	}

	public int delayAddedTicks() {
		return delayAddedTicks;
	}

	public void setDelayAddedTicks(int delayAddedTicks) {
		this.delayAddedTicks = delayAddedTicks;
	}

	public long lastDelayGameTick() {
		return lastDelayGameTick;
	}

	public void setLastDelayGameTick(long lastDelayGameTick) {
		this.lastDelayGameTick = lastDelayGameTick;
	}

	public CastState state() {
		return state;
	}

	public void setState(CastState state) {
		this.state = state;
	}
}
