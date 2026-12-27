package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.Map;

/**
 * Runtime-only step produced by {@link WalkStep#expand()}: pauses the dialog until
 * the NPC (blank = speaker) has finished its walk. Never saved to disk.
 */
public record WaitForWalkStep(String npc, boolean clickAfterArrival, boolean waitForPlayer) implements SequenceStep {
    @Override public String type() { return "wait_for_walk"; }
    @Override public String summary() { return "Wait until " + (npc.isEmpty() ? "speaker" : npc) + " arrives"; }
    @Override public Map<String, Object> serializeParams() { return Map.of("npc", npc); }
}
