package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.Map;

/**
 * One executable unit inside a {@link me.stormgrizli.stormcoreplugin.dialog.DialogSequence}.
 * New step types only need an implementation + a {@link StepSerializer}
 * registration — the sequence model, editor GUI, and persistence never change.
 */
public interface SequenceStep {
    String type();
    String summary();
    Map<String, Object> serializeParams();
}