package me.stormgrizli.stormcoreplugin.dialog;

import me.stormgrizli.stormcoreplugin.dialog.step.MessageStep;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Renders one {@link MessageStep}'s typewriter animation. Pure rendering —
 * {@link ConversationManager} owns every decision about what happens next.
 * <p>
 * RADIUS visibility uses the message's own radius, centred on the speaker
 * ({@code origin}), not on the clicking player.
 * <p>
 * Once typing is done the full line is held on screen: the client fades the action bar
 * on its own after ~3 s, so the text is re-sent every {@value #HOLD_REFRESH_TICKS} ticks
 * until {@link #cancel()} hides it.
 */
public final class TypewriterTask {

    /** Below the client's ~60-tick action bar lifetime (it starts fading 20 ticks before the end). */
    private static final int HOLD_REFRESH_TICKS = 20;

    private final JavaPlugin plugin;
    private final Player initiator;
    private final MessageStep message;
    private final Component speakerName;
    private final Location origin;
    private final VoiceProfile voice;
    private final boolean selfOnly;
    private final Runnable onComplete;

    private Instant startTime;
    private int lastVoicedIndex;
    private Instant lastSoundTime;
    private BukkitTask task;
    private Collection<Player> recipients;
    private int plainLength;
    private boolean completed;
    private int holdTicks;

    /**
     * @param selfOnly force the message to be shown only to {@code initiator}, whatever its visibility (used by previews)
     */
    public TypewriterTask(final JavaPlugin plugin, final VoiceManager voiceManager, final Player initiator,
                          final MessageStep message, final Component speakerName, final Location origin,
                          final boolean selfOnly, final Runnable onComplete) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
        this.initiator = Objects.requireNonNull(initiator, "initiator must not be null");
        this.message = Objects.requireNonNull(message, "message must not be null");
        this.speakerName = Objects.requireNonNull(speakerName, "speakerName must not be null");
        this.origin = Objects.requireNonNull(origin, "origin must not be null");
        this.voice = voiceManager.getVoice(message.voiceId());
        this.selfOnly = selfOnly;
        this.onComplete = Objects.requireNonNull(onComplete, "onComplete must not be null");
    }

    public void start() {
        this.startTime = Instant.now();
        this.lastVoicedIndex = 0;
        this.lastSoundTime = null;
        this.completed = false;
        this.holdTicks = 0;
        this.recipients = resolveRecipients();
        this.plainLength = PlainTextComponentSerializer.plainText().serialize(message.component()).length();
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 0L, 1L);
    }

    /** Immediately completes typing and invokes {@code onComplete}. No-op if already completed or never started. */
    public void forceReveal() {
        if (completed || task == null) {
            return;
        }
        complete();
    }

    /** Stops the animation (or the hold of the finished line) without invoking onComplete; a held line is hidden. */
    public void cancel() {
        if (task == null) {
            return;
        }
        task.cancel();
        task = null;
        if (completed) {
            for (final Player recipient : recipients) {
                if (recipient.isOnline()) {
                    recipient.sendActionBar(Component.empty());
                }
            }
        }
    }

    private void complete() {
        sendFull();
        completed = true;
        holdTicks = 0;
        onComplete.run();
    }

    private Collection<Player> resolveRecipients() {
        if (selfOnly) {
            return List.of(initiator);
        }
        return switch (message.visibility()) {
            case SELF -> List.of(initiator);
            case GLOBAL -> List.copyOf(plugin.getServer().getOnlinePlayers());
            case RADIUS -> {
                final World world = origin.getWorld();
                if (world == null) {
                    yield List.of(initiator);
                }
                final double radiusSq = message.radius() * message.radius();
                final List<Player> nearby = world.getPlayers().stream()
                        .filter(p -> p.getLocation().distanceSquared(origin) <= radiusSq)
                        .toList();
                // The player who triggered the line always sees it, even standing at the edge.
                yield nearby.contains(initiator) ? nearby
                        : java.util.stream.Stream.concat(nearby.stream(), java.util.stream.Stream.of(initiator)).toList();
            }
        };
    }

    private void tick() {
        if (completed) {
            if (++holdTicks % HOLD_REFRESH_TICKS == 0) {
                sendFull();
            }
            return;
        }
        final long typingMillis = message.typingDuration().toMillis();
        final long elapsedMillis = Duration.between(startTime, Instant.now()).toMillis();
        final double progress = typingMillis <= 0 ? 1.0 : Math.max(0.0, Math.min(1.0, (double) elapsedMillis / typingMillis));
        final int visibleCharacters = (int) Math.floor(progress * plainLength);

        if (visibleCharacters > lastVoicedIndex) {
            tryPlayVoice();
        }
        lastVoicedIndex = visibleCharacters;

        if (progress >= 1.0) {
            complete();
            return;
        }

        final Component partial = speakerName.append(Component.text(": "))
                .append(ComponentTruncator.truncate(message.component(), visibleCharacters));
        for (final Player recipient : recipients) {
            if (recipient.isOnline()) {
                recipient.sendActionBar(partial);
            }
        }
    }

    private void sendFull() {
        final Component full = speakerName.append(Component.text(": ")).append(message.component());
        for (final Player recipient : recipients) {
            if (recipient.isOnline()) {
                recipient.sendActionBar(full);
            }
        }
    }

    private void tryPlayVoice() {
        if (voice.sound() == null) {
            return;
        }
        final Instant now = Instant.now();
        if (lastSoundTime != null && Duration.between(lastSoundTime, now).toMillis() < voice.minimumIntervalMillis()) {
            return;
        }
        for (final Player recipient : recipients) {
            if (recipient.isOnline() && recipient.getWorld().equals(origin.getWorld())) {
                recipient.playSound(origin, voice.sound(), voice.volume(), voice.pitch());
            }
        }
        lastSoundTime = now;
    }
}
