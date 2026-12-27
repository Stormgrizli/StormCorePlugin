package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.Map;

/**
 * Runtime-only step produced by {@link WalkStep#expand()}: a line said while the NPC walks.
 * Always advances on its own after its display time, whatever its visibility or advance mode,
 * so the talk never waits for a click on a moving NPC. Never saved to disk.
 */
public record WalkLineStep(MessageStep line) implements SequenceStep {
    @Override public String type() { return "walk_line"; }
    @Override public String summary() { return line.summary(); }
    @Override public Map<String, Object> serializeParams() { return line.serializeParams(); }
}
