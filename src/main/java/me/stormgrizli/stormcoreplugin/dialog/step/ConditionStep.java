package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Branches on a check against the interacting player. A blank
 * then/else sequence id means "just continue with the next step".
 */
public record ConditionStep(Type conditionType, String value, int amount, String thenSequenceId,
                            String elseSequenceId) implements SequenceStep {

    public enum Type {
        /** Player has the permission node in {@code value}. */
        PERMISSION,
        /** Player carries at least {@code amount} of material {@code value}. */
        ITEM,
        /** Player has story flag {@code value} set (see /storm › Players › Story Flags). */
        FLAG
    }

    public ConditionStep {
        Objects.requireNonNull(conditionType, "conditionType must not be null");
        Objects.requireNonNull(value, "value must not be null");
        amount = Math.max(1, amount);
        thenSequenceId = thenSequenceId == null ? "" : thenSequenceId.trim().toLowerCase();
        elseSequenceId = elseSequenceId == null ? "" : elseSequenceId.trim().toLowerCase();
    }

    @Override
    public String type() {
        return "condition";
    }

    @Override
    public String summary() {
        final String check = switch (conditionType) {
            case PERMISSION -> "perm " + value;
            case ITEM -> amount + "x " + value;
            case FLAG -> "flag " + value;
        };
        return "If " + check + " -> " + (thenSequenceId.isEmpty() ? "next" : thenSequenceId)
                + " / " + (elseSequenceId.isEmpty() ? "next" : elseSequenceId);
    }

    @Override
    public Map<String, Object> serializeParams() {
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("condition", conditionType.name());
        params.put("value", value);
        params.put("amount", amount);
        params.put("then", thenSequenceId);
        params.put("else", elseSequenceId);
        return params;
    }
}
