package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.Map;
import java.util.Objects;

public record RunConsoleCommandStep(String command) implements SequenceStep {
    public RunConsoleCommandStep { Objects.requireNonNull(command, "command must not be null"); }
    @Override public String type() { return "run_console_command"; }
    @Override public String summary() { return "Console: " + command; }
    @Override public Map<String, Object> serializeParams() { return Map.of("command", command); }
}