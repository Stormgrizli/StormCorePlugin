package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record TargetNpcSequenceStep(UUID npcId, String sequenceId) implements SequenceStep {
    public TargetNpcSequenceStep {
        Objects.requireNonNull(npcId, "npcId must not be null");
        Objects.requireNonNull(sequenceId, "sequenceId must not be null");
    }
    @Override public String type() { return "target_npc_sequence"; }
    @Override public String summary() { return "NPC " + npcId.toString().substring(0, 8) + " -> " + sequenceId; }
    @Override public Map<String, Object> serializeParams() { return Map.of("npcId", npcId.toString(), "sequenceId", sequenceId); }
}