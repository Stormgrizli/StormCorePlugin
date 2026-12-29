package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A line with a gesture and a camera shot. Plain text (no colors) with Oculus tags like {@code [shrug]}.
 * NPCs of StormCore itself say it too, without the shot and the tags.
 *
 * @param shot    camera shot id, blank = the camera stays where it is
 * @param gesture gesture id of the NPC, blank = he just talks (or listens)
 * @param player  the player says it, not the NPC
 */
public record OculusLineStep(String text, String shot, String gesture, boolean player) implements SequenceStep {

    public OculusLineStep(final String text, final String shot, final String gesture) {
        this(text, shot, gesture, false);
    }

    public OculusLineStep {
        Objects.requireNonNull(text, "text must not be null");
        shot = shot == null ? "" : shot.trim();
        gesture = gesture == null ? "" : gesture.trim();
    }

    public OculusLineStep withText(final String newText) {
        return new OculusLineStep(newText, shot, gesture, player);
    }

    public OculusLineStep withShot(final String newShot) {
        return new OculusLineStep(text, newShot, gesture, player);
    }

    public OculusLineStep withGesture(final String newGesture) {
        return new OculusLineStep(text, shot, newGesture, player);
    }

    public OculusLineStep withPlayer(final boolean byPlayer) {
        return new OculusLineStep(text, shot, gesture, byPlayer);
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
        if (player) {
            params.put("speaker", "player");
        }
        return params;
    }
}
