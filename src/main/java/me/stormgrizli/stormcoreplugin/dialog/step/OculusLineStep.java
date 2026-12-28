package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A line said by an Oculus NPC. Plain text (no colors) with Oculus tags like {@code [shrug]}.
 * NPCs of StormCore itself skip this step.
 *
 * @param shot    camera shot id, blank = the camera stays where it is
 * @param gesture gesture id, blank = he just talks
 */
public record OculusLineStep(String text, String shot, String gesture) implements SequenceStep {

    public OculusLineStep {
        Objects.requireNonNull(text, "text must not be null");
        shot = shot == null ? "" : shot.trim();
        gesture = gesture == null ? "" : gesture.trim();
    }

    public OculusLineStep withText(final String newText) {
        return new OculusLineStep(newText, shot, gesture);
    }

    public OculusLineStep withShot(final String newShot) {
        return new OculusLineStep(text, newShot, gesture);
    }

    public OculusLineStep withGesture(final String newGesture) {
        return new OculusLineStep(text, shot, newGesture);
    }

    @Override
    public String type() {
        return "oculus_line";
    }

    @Override
    public String summary() {
        return "Oculus Line: " + (text.length() <= 28 ? text : text.substring(0, 28) + "...");
    }

    @Override
    public Map<String, Object> serializeParams() {
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("text", text);
        params.put("shot", shot);
        params.put("gesture", gesture);
        return params;
    }
}
