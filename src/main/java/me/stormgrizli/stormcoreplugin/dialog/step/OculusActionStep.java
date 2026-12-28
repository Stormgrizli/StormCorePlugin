package me.stormgrizli.stormcoreplugin.dialog.step;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * An Oculus NPC does something for the player (implant, cure...) and the dialog branches on
 * the result. A blank sequence id means "go on with the next step".
 *
 * @param success   done and paid for
 * @param failed    not possible: no money, no materials...
 * @param cancelled there was nothing to do
 */
public record OculusActionStep(String action, String success, String failed, String cancelled) implements SequenceStep {

    public OculusActionStep {
        action = Objects.requireNonNull(action, "action must not be null").trim();
        success = id(success);
        failed = id(failed);
        cancelled = id(cancelled);
    }

    private static String id(final String raw) {
        return raw == null ? "" : raw.trim().toLowerCase();
    }

    public OculusActionStep withAction(final String newAction) {
        return new OculusActionStep(newAction, success, failed, cancelled);
    }

    public OculusActionStep withSuccess(final String target) {
        return new OculusActionStep(action, target, failed, cancelled);
    }

    public OculusActionStep withFailed(final String target) {
        return new OculusActionStep(action, success, target, cancelled);
    }

    public OculusActionStep withCancelled(final String target) {
        return new OculusActionStep(action, success, failed, target);
    }

    @Override
    public String type() {
        return "oculus_action";
    }

    @Override
    public String summary() {
        return "Oculus Action: " + action;
    }

    @Override
    public Map<String, Object> serializeParams() {
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("action", action);
        params.put("success", success);
        params.put("failed", failed);
        params.put("cancelled", cancelled);
        return params;
    }
}
