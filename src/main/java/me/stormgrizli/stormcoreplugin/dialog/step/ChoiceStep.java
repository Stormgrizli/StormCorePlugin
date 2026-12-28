package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Shows the player a clickable list of answers in chat. Each answer either
 * diverts into another sequence or (blank sequence id) simply continues
 * with the next step. Prompt and labels use MiniMessage / legacy {@code &}
 * formatting and support placeholders.
 */
public record ChoiceStep(String prompt, List<Option> options) implements SequenceStep {

    /**
     * @param sequenceId where the answer leads; with an action: where it leads on success
     * @param action     Oculus action done when this answer is picked, blank = none
     * @param failed     where to go if the action wasn't possible, blank = next step
     * @param cancelled  where to go if there was nothing to do, blank = next step
     */
    public record Option(String label, String sequenceId, String action, String failed, String cancelled) {
        public Option(final String label, final String sequenceId) {
            this(label, sequenceId, "", "", "");
        }

        public Option withLabel(final String newLabel) {
            return new Option(newLabel, sequenceId, action, failed, cancelled);
        }

        public Option withSequenceId(final String target) {
            return new Option(label, target, action, failed, cancelled);
        }

        public OculusActionStep toAction() {
            return new OculusActionStep(action, sequenceId, failed, cancelled);
        }

        public Option withAction(final OculusActionStep a) {
            return new Option(label, a.success(), a.action(), a.failed(), a.cancelled());
        }

        public Option withoutAction() {
            return new Option(label, sequenceId);
        }

        public Option {
            action = action == null ? "" : action.trim();
            failed = failed == null ? "" : failed.trim().toLowerCase();
            cancelled = cancelled == null ? "" : cancelled.trim().toLowerCase();
            Objects.requireNonNull(label, "label must not be null");
            sequenceId = sequenceId == null ? "" : sequenceId.trim().toLowerCase();
        }

        public boolean continues() {
            return sequenceId.isEmpty();
        }
    }

    public ChoiceStep {
        Objects.requireNonNull(prompt, "prompt must not be null");
        options = List.copyOf(Objects.requireNonNull(options, "options must not be null"));
        if (options.isEmpty()) {
            throw new IllegalArgumentException("A choice needs at least one option");
        }
    }

    @Override
    public String type() {
        return "choice";
    }

    @Override
    public String summary() {
        return "Choice (" + options.size() + "): " + (prompt.length() <= 20 ? prompt : prompt.substring(0, 20) + "...");
    }

    @Override
    public Map<String, Object> serializeParams() {
        final List<Map<String, Object>> raw = new ArrayList<>();
        for (final Option option : options) {
            final Map<String, Object> map = new LinkedHashMap<>();
            map.put("label", option.label());
            map.put("sequenceId", option.sequenceId());
            if (!option.action().isEmpty()) {
                map.put("action", option.action());
                map.put("failed", option.failed());
                map.put("cancelled", option.cancelled());
            }
            raw.add(map);
        }
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("prompt", prompt);
        params.put("options", raw);
        return params;
    }
}
