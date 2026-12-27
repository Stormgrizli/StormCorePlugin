package me.stormgrizli.stormcoreplugin.dialog.step;

/**
 * Per-message override for how a right-click during typing behaves.
 * Replaces the server-wide default from {@code conversation.typing.click-behavior}
 * as the actual source of truth once a step exists — every MessageStep
 * carries its own value.
 */
public enum ClickBehavior {
    IGNORE, REVEAL, SKIP
}