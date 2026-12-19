package dev.voicesorcery.spell;

import java.util.UUID;

import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;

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
	private final CostModel.Preview preview;
	private final CastSource source;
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
			CostModel.Preview preview,
			CastSource source,
			long startGameTick,
			int startHotbarSlot,
			WandTier startWandTier
	) {
		this.sessionId = sessionId;
		this.caster = caster;
		this.pageId = pageId;
		this.blueprint = blueprint;
		this.preview = preview;
		this.source = source == null ? CastSource.KEYBOARD : source;
		this.startGameTick = startGameTick;
		this.baseEndGameTick = startGameTick + preview.channelTicks();
		this.endGameTick = baseEndGameTick;
		this.startHotbarSlot = startHotbarSlot;
		this.startWandTier = startWandTier;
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
