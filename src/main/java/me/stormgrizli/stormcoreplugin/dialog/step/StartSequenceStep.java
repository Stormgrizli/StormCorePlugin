package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.Map;
import java.util.Objects;

public record StartSequenceStep(String sequenceId) implements SequenceStep {
    public StartSequenceStep { Objects.requireNonNull(sequenceId, "sequenceId must not be null"); }
    @Override public String type() { return "start_sequence"; }
    @Override public String summary() { return "Start sequence: " + sequenceId; }
    @Override public Map<String, Object> serializeParams() { return Map.of("sequenceId", sequenceId); }
}