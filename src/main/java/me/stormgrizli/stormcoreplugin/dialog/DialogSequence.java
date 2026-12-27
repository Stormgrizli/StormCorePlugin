package me.stormgrizli.stormcoreplugin.dialog;

import me.stormgrizli.stormcoreplugin.dialog.step.SequenceStep;

import java.util.List;
import java.util.Objects;

public record DialogSequence(String id, String displayName, List<SequenceStep> steps) {
    public DialogSequence {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(displayName, "displayName must not be null");
        steps = List.copyOf(Objects.requireNonNull(steps, "steps must not be null"));
    }

    /**
     * The steps as they run: Walk steps with lines are unrolled (see WalkStep#expand).
     * Conversations index into this list; editors use {@link #steps()}.
     */
    public List<SequenceStep> runtimeSteps() {
        if (steps.stream().noneMatch(s -> s instanceof me.stormgrizli.stormcoreplugin.dialog.step.WalkStep w && !w.lines().isEmpty())) {
            return steps;
        }
        final java.util.ArrayList<SequenceStep> out = new java.util.ArrayList<>();
        for (final SequenceStep step : steps) {
            if (step instanceof me.stormgrizli.stormcoreplugin.dialog.step.WalkStep walk) {
                out.addAll(walk.expand());
            } else {
                out.add(step);
            }
        }
        return out;
    }
}