package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.Map;
import java.util.Objects;

/**
 * Runtime only: a line that isn't a Message of its own, like a picked answer or the reply to it.
 *
 * @param playerName the player who says it, blank = the NPC
 */
public record SpokenStep(MessageStep line, String playerName) implements SequenceStep {

    public SpokenStep {
        Objects.requireNonNull(line, "line must not be null");
        Objects.requireNonNull(playerName, "playerName must not be null");
    }

    @Override
    public String type() {
        return "spoken";
    }

    @Override
    public String summary() {
        return line.summary();
    }

    @Override
    public Map<String, Object> serializeParams() {
        return Map.of();
    }
}
