package me.stormgrizli.stormcoreplugin.dialog.step;

import me.stormgrizli.stormcoreplugin.dialog.AdvanceMode;
import me.stormgrizli.stormcoreplugin.dialog.Visibility;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

public final class StepSerializer {

    private static final Map<String, Function<Map<String, Object>, SequenceStep>> FACTORIES = new LinkedHashMap<>();

    static {
        FACTORIES.put("message", StepSerializer::readMessage);
        FACTORIES.put("wait", m -> new WaitStep(Math.max(0L, number(m, "millis", 0).longValue())));
        FACTORIES.put("run_console_command", m -> new RunConsoleCommandStep(String.valueOf(m.get("command"))));
        FACTORIES.put("run_player_command", m -> new RunPlayerCommandStep(String.valueOf(m.get("command"))));
        FACTORIES.put("start_sequence", m -> new StartSequenceStep(String.valueOf(m.get("sequenceId"))));
        FACTORIES.put("target_npc_sequence", m -> new TargetNpcSequenceStep(
                UUID.fromString(String.valueOf(m.get("npcId"))), String.valueOf(m.get("sequenceId"))));
        FACTORIES.put("choice", StepSerializer::readChoice);
        FACTORIES.put("condition", m -> new ConditionStep(
                ConditionStep.Type.valueOf(String.valueOf(m.getOrDefault("condition", "PERMISSION")).toUpperCase()),
                String.valueOf(m.getOrDefault("value", "")),
                number(m, "amount", 1).intValue(),
                string(m, "then"),
                string(m, "else")));
        FACTORIES.put("walk", StepSerializer::readWalk);
        FACTORIES.put("oculus_line", StepSerializer::readLine);
        FACTORIES.put("oculus_action", m -> new OculusActionStep(string(m, "action"),
                string(m, "success"), string(m, "failed"), string(m, "cancelled")));
        FACTORIES.put("lock", m -> new LockStep(String.valueOf(m.getOrDefault("key", "lock")),
                "BLOCK".equalsIgnoreCase(String.valueOf(m.get("trigger"))) ? LockStep.Trigger.BLOCK : LockStep.Trigger.COMMAND,
                string(m, "world"), number(m, "x", 0).intValue(), number(m, "y", 0).intValue(), number(m, "z", 0).intValue(),
                string(m, "material"), string(m, "hint")));
        FACTORIES.put("set_flag", m -> new SetFlagStep(String.valueOf(m.get("flag")),
                !"false".equalsIgnoreCase(String.valueOf(m.getOrDefault("value", "true")))));
    }

    private StepSerializer() {
    }

    public static Map<String, Object> serialize(final SequenceStep step) {
        final Map<String, Object> map = new LinkedHashMap<>(step.serializeParams());
        map.put("type", step.type());
        return map;
    }

    public static SequenceStep deserialize(final Map<String, Object> map) {
        final String type = String.valueOf(map.get("type"));
        final Function<Map<String, Object>, SequenceStep> factory = FACTORIES.get(type);
        if (factory == null) {
            throw new IllegalArgumentException("Unknown step type: " + type);
        }
        return factory.apply(map);
    }

    public static List<String> knownTypes() {
        return List.copyOf(FACTORIES.keySet());
    }

    private static MessageStep readMessage(final Map<String, Object> m) {
        final Component component = GsonComponentSerializer.gson().deserialize(String.valueOf(m.get("component")));
        final String voiceId = String.valueOf(m.getOrDefault("voice", "none"));
        final long typingMillis = Math.max(0L, number(m, "typing", 1000).longValue());
        final long displayMillis = Math.max(0L, number(m, "display", 2000).longValue());
        final long delayMillis = Math.max(0L, number(m, "delay", 0).longValue());
        final Visibility visibility = Visibility.valueOf(String.valueOf(m.getOrDefault("visibility", "SELF")).toUpperCase());
        final double rawRadius = number(m, "radius", 10.0).doubleValue();
        final double radius = Double.isFinite(rawRadius) && rawRadius > 0 ? Math.min(rawRadius, MessageStep.MAX_RADIUS) : 10.0;
        final AdvanceMode advanceMode = AdvanceMode.valueOf(String.valueOf(m.getOrDefault("advanceMode", "CLICK")).toUpperCase());
        final ClickBehavior clickBehavior = parseClickBehavior(String.valueOf(m.getOrDefault("clickBehavior", "REVEAL")));
        return new MessageStep(component, voiceId, Duration.ofMillis(typingMillis), Duration.ofMillis(displayMillis),
                visibility, radius, advanceMode, Duration.ofMillis(delayMillis), clickBehavior, string(m, "gesture"));
    }

    private static OculusLineStep readLine(final Map<?, ?> m) {
        return new OculusLineStep(text(m, "text"), text(m, "shot"), text(m, "gesture"), "player".equalsIgnoreCase(text(m, "speaker")));
    }

    private static WalkStep readWalk(final Map<String, Object> m) {
        final List<MessageStep> lines = new ArrayList<>();
        if (m.get("lines") instanceof List<?> rawLines) {
            for (final Object raw : rawLines) {
                if (raw instanceof Map<?, ?> line) {
                    final Map<String, Object> copy = new LinkedHashMap<>();
                    line.forEach((k, v) -> copy.put(String.valueOf(k), v));
                    lines.add(readMessage(copy));
                }
            }
        }
        return new WalkStep(string(m, "npc"), String.valueOf(m.get("route")),
                !"false".equalsIgnoreCase(String.valueOf(m.getOrDefault("wait", "true"))),
                me.stormgrizli.stormcoreplugin.dialog.npc.NpcWalker.EndMode.parse(String.valueOf(m.getOrDefault("end", "STAY")).replace("_", "")),
                lines,
                !"false".equalsIgnoreCase(String.valueOf(m.getOrDefault("click-after", "true"))),
                !"false".equalsIgnoreCase(String.valueOf(m.getOrDefault("wait-for-player", "true"))));
    }

    private static ChoiceStep readChoice(final Map<String, Object> m) {
        final List<ChoiceStep.Option> options = new ArrayList<>();
        if (m.get("options") instanceof List<?> rawOptions) {
            for (final Object raw : rawOptions) {
                if (raw instanceof Map<?, ?> option) {
                    final List<OculusLineStep> reply = new ArrayList<>();
                    if (option.get("reply") instanceof List<?> lines) {
                        for (final Object line : lines) {
                            // A bare text is a line too.
                            reply.add(line instanceof Map<?, ?> map ? readLine(map) : new OculusLineStep(String.valueOf(line), "", ""));
                        }
                    }
                    options.add(new ChoiceStep.Option(String.valueOf(option.get("label")),
                            text(option, "sequenceId"),
                            text(option, "action"), text(option, "failed"), text(option, "cancelled"),
                            text(option, "says"), "true".equalsIgnoreCase(text(option, "silent")), reply,
                            "true".equalsIgnoreCase(text(option, "back"))));
                }
            }
        }
        return new ChoiceStep(String.valueOf(m.getOrDefault("prompt", "")), options);
    }

    private static Number number(final Map<String, Object> m, final String key, final Number fallback) {
        final Object raw = m.get(key);
        if (raw instanceof Number number) {
            return number;
        }
        if (raw != null) {
            try {
                return Double.parseDouble(String.valueOf(raw));
            } catch (final NumberFormatException ignored) {
                // fall through to default
            }
        }
        return fallback;
    }

    private static String string(final Map<String, Object> m, final String key) {
        return text(m, key);
    }

    private static String text(final Map<?, ?> m, final String key) {
        final Object raw = m.get(key);
        return raw == null ? "" : String.valueOf(raw);
    }

    private static ClickBehavior parseClickBehavior(final String raw) {
        try {
            return ClickBehavior.valueOf(raw.toUpperCase());
        } catch (final IllegalArgumentException e) {
            return ClickBehavior.REVEAL;
        }
    }
}
