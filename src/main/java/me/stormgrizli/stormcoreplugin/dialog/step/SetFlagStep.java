package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Sets or clears a persistent story flag on the interacting player. */
public record SetFlagStep(String flag, boolean value) implements SequenceStep {

    public SetFlagStep {
        Objects.requireNonNull(flag, "flag must not be null");
        flag = flag.trim().toLowerCase();
    }

    @Override
    public String type() {
        return "set_flag";
    }

    @Override
    public String summary() {
        return (value ? "Set flag: " : "Clear flag: ") + flag;
    }

    @Override
    public Map<String, Object> serializeParams() {
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("flag", flag);
        params.put("value", value);
        return params;
    }
}
