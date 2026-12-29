package me.stormgrizli.stormcoreplugin.dialog.npc;

import me.stormgrizli.stormcoreplugin.dialog.DialogSequence;
import me.stormgrizli.stormcoreplugin.dialog.step.ChoiceStep;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Objects;
import java.util.UUID;

/**
 * A player's progress through one NPC's dialog sequence list. Owned by the
 * player, not the NPC — multiple players can hold independent sessions
 * against the same NPC simultaneously.
 * <p>
 * {@code homeNpcId} is the NPC whose sequence list is being played (the one
 * the player clicked). {@code npcId} is whoever is currently speaking — it
 * differs from home only while a {@code TargetNpcSequenceStep} has handed the
 * line to another NPC.
 */
public final class ConversationSession {

    public enum ConversationState {
        /** Between steps, or a non-message step just ran. Not click-actionable. */
        IDLE,
        /** Typewriter animation running. Click behavior comes from the message step. */
        TYPING,
        /** Full text shown, waiting on a manager-owned timer before advancing itself. Not click-actionable. */
        AUTO_WAITING,
        /** Full text shown, advances only on the player's next right-click on this NPC. */
        WAITING_FOR_CLICK,
        /** A ChoiceStep is showing; waits for the player to click one of the answers in chat. */
        WAITING_FOR_CHOICE,
        /** A LockStep is closed; the talk continues once it is unlocked. */
        WAITING_FOR_UNLOCK,
        /** A DialogSequence just finished; the next interaction begins the next sequence. */
        SEQUENCE_COMPLETE
    }

    private UUID playerId;
    private final UUID homeNpcId;
    private UUID npcId;
    private String sequenceId;
    private int sequenceIndex;
    private int messageIndex;
    private final Instant startedAt;
    private Instant lastInteractionTime;
    private Instant typingStartedAt;
    private boolean paused;
    private boolean manualReveal;
    private boolean divertedFromTopLevelSequence;
    private ConversationState state = ConversationState.IDLE;
    private ChoiceStep pendingChoice;
    private String choiceToken;
    private DialogSequence aside;
    private boolean shared;
    private final Set<UUID> participants = new LinkedHashSet<>();
    private long lastClickMillis;
    private boolean holdForPlayer;
    private boolean continueWhenCaughtUp;

    public ConversationSession(final UUID playerId, final UUID homeNpcId, final String sequenceId, final int sequenceIndex) {
        this.playerId = Objects.requireNonNull(playerId, "playerId must not be null");
        this.homeNpcId = Objects.requireNonNull(homeNpcId, "homeNpcId must not be null");
        this.npcId = homeNpcId;
        this.sequenceId = Objects.requireNonNull(sequenceId, "sequenceId must not be null");
        this.sequenceIndex = sequenceIndex;
        this.messageIndex = 0;
        this.startedAt = Instant.now();
        this.lastInteractionTime = Instant.now();
    }

    public UUID getPlayerId() { return playerId; }

    /** Hands the conversation to another player (shared conversations only). */
    public void setPlayerId(final UUID playerId) {
        this.playerId = Objects.requireNonNull(playerId, "playerId must not be null");
        participants.add(playerId);
    }

    /**
     * True while the last line shown was public (RADIUS / GLOBAL): other players clicking
     * the NPC then continue this conversation instead of starting their own.
     */
    public boolean isShared() { return shared; }

    /** Turning sharing off forgets the other participants — the talk is private again. */
    public void setShared(final boolean shared) {
        this.shared = shared;
        if (!shared) {
            participants.clear();
        }
    }

    /** Players (besides the owner) who clicked the NPC during the shared part of the talk. */
    public Set<UUID> getParticipants() { return Set.copyOf(participants); }

    public void addParticipant(final UUID id) { participants.add(id); }

    public boolean hasParticipant(final UUID id) { return playerId.equals(id) || participants.contains(id); }

    /** True after a walk: the talk isn't ended because the player is far from the NPC. */
    public boolean isHoldForPlayer() { return holdForPlayer; }

    /** True if, besides holding, the talk goes on by itself once the player is back in range. */
    public boolean isContinueWhenCaughtUp() { return continueWhenCaughtUp; }

    public void holdForPlayer(final boolean continueWhenCaughtUp) {
        this.holdForPlayer = true;
        this.continueWhenCaughtUp = continueWhenCaughtUp;
    }

    public void clearHold() {
        this.holdForPlayer = false;
        this.continueWhenCaughtUp = false;
    }

    /** Per-conversation click cooldown, so two players clicking at once don't skip two lines. */
    public boolean passesClickCooldown(final long cooldownMillis) {
        final long now = System.currentTimeMillis();
        if (now - lastClickMillis < cooldownMillis) {
            return false;
        }
        lastClickMillis = now;
        return true;
    }

    public UUID getHomeNpcId() { return homeNpcId; }

    /** True if this NPC is either the conversation's home NPC or the one currently speaking. */
    public boolean involves(final UUID id) {
        return homeNpcId.equals(id) || npcId.equals(id);
    }

    public UUID getNpcId() { return npcId; }

    public void setNpcId(final UUID npcId) { this.npcId = npcId; }

    public String getSequenceId() { return sequenceId; }

    public void setSequenceId(final String sequenceId) { this.sequenceId = sequenceId; }

    public int getSequenceIndex() { return sequenceIndex; }

    public void setSequenceIndex(final int sequenceIndex) { this.sequenceIndex = sequenceIndex; }

    public int getMessageIndex() { return messageIndex; }

    public void setMessageIndex(final int messageIndex) { this.messageIndex = messageIndex; }

    public Instant getStartedAt() { return startedAt; }

    public Instant getLastInteractionTime() { return lastInteractionTime; }

    public void touch() { this.lastInteractionTime = Instant.now(); }

    public Instant getTypingStartedAt() { return typingStartedAt; }

    public void setTypingStartedAt(final Instant typingStartedAt) { this.typingStartedAt = typingStartedAt; }

    public boolean isPaused() { return paused; }

    public void setPaused(final boolean paused) { this.paused = paused; }

    /** True if the currently-typing message was force-revealed via a REVEAL click. */
    public boolean isManualReveal() { return manualReveal; }

    public void setManualReveal(final boolean manualReveal) { this.manualReveal = manualReveal; }

    /** True once a Start/TargetNpc/Choice/Condition step redirected this walk away from the NPC's own top-level sequence. */
    public boolean isDiverted() { return divertedFromTopLevelSequence; }

    public void setDiverted(final boolean diverted) { this.divertedFromTopLevelSequence = diverted; }

    public ConversationState getState() { return state; }

    public void setState(final ConversationState state) { this.state = state; }

    /** Lines after a picked answer. They belong to this talk only and aren't in the library. */
    public DialogSequence getAside() { return aside; }

    public void setAside(final DialogSequence aside) { this.aside = aside; }

    public ChoiceStep getPendingChoice() { return pendingChoice; }

    public String getChoiceToken() { return choiceToken; }

    public void setPendingChoice(final ChoiceStep choice, final String token) {
        this.pendingChoice = choice;
        this.choiceToken = token;
    }

    public void clearPendingChoice() {
        this.pendingChoice = null;
        this.choiceToken = null;
    }
}
