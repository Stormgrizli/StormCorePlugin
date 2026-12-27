package me.stormgrizli.stormcoreplugin.dialog.step;

import me.stormgrizli.stormcoreplugin.dialog.AdvanceMode;
import me.stormgrizli.stormcoreplugin.dialog.Visibility;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

public record MessageStep(Component component, String voiceId, Duration typingDuration, Duration displayDuration,
                          Visibility visibility, double radius, AdvanceMode advanceMode, Duration delayAfter,
                          ClickBehavior clickBehavior) implements SequenceStep {

    /** Upper bound for a message's RADIUS visibility, in blocks. */
    public static final double MAX_RADIUS = 256.0;

    public MessageStep {
        Objects.requireNonNull(component, "component must not be null");
        Objects.requireNonNull(voiceId, "voiceId must not be null");
        Objects.requireNonNull(typingDuration, "typingDuration must not be null");
        Objects.requireNonNull(displayDuration, "displayDuration must not be null");
        Objects.requireNonNull(visibility, "visibility must not be null");
        Objects.requireNonNull(advanceMode, "advanceMode must not be null");
        Objects.requireNonNull(delayAfter, "delayAfter must not be null");
        Objects.requireNonNull(clickBehavior, "clickBehavior must not be null");
    }

    public MessageStep withComponent(final Component newComponent) {
        return new MessageStep(newComponent, voiceId, typingDuration, displayDuration, visibility, radius, advanceMode, delayAfter, clickBehavior);
    }

    public static MessageStep createDefault(final Component component) {
        return new MessageStep(component, "none", Duration.ofSeconds(2), Duration.ofSeconds(3),
                Visibility.SELF, 10.0, AdvanceMode.CLICK, Duration.ZERO, ClickBehavior.REVEAL);
    }

    @Override
    public String type() {
        return "message";
    }

    @Override
    public String summary() {
        final String plain = PlainTextComponentSerializer.plainText().serialize(component);
        return "Message: " + (plain.length() <= 28 ? plain : plain.substring(0, 28) + "...");
    }

    @Override
    public Map<String, Object> serializeParams() {
        return Map.of(
                "component", GsonComponentSerializer.gson().serialize(component),
                "voice", voiceId,
                "typing", typingDuration.toMillis(),
                "display", displayDuration.toMillis(),
                "visibility", visibility.name(),
                "radius", radius,
                "advanceMode", advanceMode.name(),
                "delay", delayAfter.toMillis(),
                "clickBehavior", clickBehavior.name()
        );
    }
}