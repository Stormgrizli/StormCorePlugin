package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Shows the player a list of answers: in chat, or next to their face with an Oculus NPC.
 * The player says the one they picked, the NPC can reply to it, and then the answer either
 * diverts into another sequence or (blank sequence id) simply continues with the next step. Prompt and labels use MiniMessage / legacy {@code &}
 * formatting and support placeholders.
 */
public record ChoiceStep(String prompt, List<Option> options) implements SequenceStep {

    /**
     * @param sequenceId where the answer leads; with an action: where it leads on success
     * @param action     Oculus action done when this answer is picked, blank = none
     * @param failed     where to go if the action wasn't possible, blank = next step
     * @param cancelled  where to go if there was nothing to do, blank = next step
     * @param says       what the player says once it is picked, blank = the text of the answer
     * @param silent     the player says nothing
     * @param reply      what is said after that, before the answer leads anywhere
     * @param back       "next step" is this question again
     */
    public record Option(String label, String sequenceId, String action, String failed, String cancelled,
                         String says, boolean silent, List<OculusLineStep> reply, boolean back) {
        public Option(final String label, final String sequenceId) {
            this(label, sequenceId, "", "", "", "", false, List.of(), false);
        }

        public Option withLabel(final String newLabel) {
            return new Option(newLabel, sequenceId, action, failed, cancelled, says, silent, reply, back);
        }

        public Option withSequenceId(final String target) {
            return new Option(label, target, action, failed, cancelled, says, silent, reply, back);
        }

        public Option withSays(final String text) {
            return new Option(label, sequenceId, action, failed, cancelled, text, silent, reply, back);
        }

        public Option withSilent(final boolean nothing) {
            return new Option(label, sequenceId, action, failed, cancelled, says, nothing, reply, back);
        }

        public Option withReply(final List<OculusLineStep> lines) {
            return new Option(label, sequenceId, action, failed, cancelled, says, silent, lines, back);
        }

        public Option withBack(final boolean again) {
            return new Option(label, sequenceId, action, failed, cancelled, says, silent, reply, again);
        }

        public OculusActionStep toAction() {
            return new OculusActionStep(action, sequenceId, failed, cancelled);
        }

        public Option withAction(final OculusActionStep a) {
            return new Option(label, a.success(), a.action(), a.failed(), a.cancelled(), says, silent, reply, back);
        }

        public Option withoutAction() {
            return new Option(label, sequenceId, "", "", "", says, silent, reply, back);
        }

        public Option {
            action = action == null ? "" : action.trim();
            failed = failed == null ? "" : failed.trim().toLowerCase();
            cancelled = cancelled == null ? "" : cancelled.trim().toLowerCase();
            says = says == null ? "" : says.trim();
            reply = List.copyOf(reply == null ? List.of() : reply);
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
            if (!option.says().isEmpty()) {
                map.put("says", option.says());
            }
            if (option.silent()) {
                map.put("silent", true);
            }
            if (!option.reply().isEmpty()) {
                map.put("reply", option.reply().stream().map(OculusLineStep::serializeParams).toList());
            }
            if (option.back()) {
                map.put("back", true);
            }
            raw.add(map);
        }
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("prompt", prompt);
        params.put("options", raw);
        return params;
    }
}
