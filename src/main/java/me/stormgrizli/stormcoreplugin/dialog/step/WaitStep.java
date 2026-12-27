package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.Map;

public record WaitStep(long millis) implements SequenceStep {
    @Override public String type() { return "wait"; }
    @Override public String summary() { return "Wait " + millis + "ms"; }
    @Override public Map<String, Object> serializeParams() { return Map.of("millis", millis); }
}