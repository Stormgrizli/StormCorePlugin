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

    public record Option(String label, String sequenceId) {
        public Option {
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
            raw.add(map);
        }
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("prompt", prompt);
        params.put("options", raw);
        return params;
    }
}
