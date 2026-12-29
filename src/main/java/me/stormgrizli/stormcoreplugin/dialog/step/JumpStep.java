package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.Map;
import java.util.Objects;

/** Runtime only: goes on at a step of a sequence, at the end of the lines after a picked answer. */
public record JumpStep(String sequenceId, int index, boolean diverts) implements SequenceStep {

    public JumpStep {
        Objects.requireNonNull(sequenceId, "sequenceId must not be null");
    }

    @Override
    public String type() {
        return "jump";
    }

    @Override
    public String summary() {
        return "→ " + sequenceId;
    }

    @Override
    public Map<String, Object> serializeParams() {
        return Map.of();
    }
}
