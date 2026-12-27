package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.Map;
import java.util.Objects;

public record RunPlayerCommandStep(String command) implements SequenceStep {
    public RunPlayerCommandStep { Objects.requireNonNull(command, "command must not be null"); }
    @Override public String type() { return "run_player_command"; }
    @Override public String summary() { return "Player cmd: " + command; }
    @Override public Map<String, Object> serializeParams() { return Map.of("command", command); }
}
