package me.stormgrizli.stormcoreplugin.dialog;

/** Who sees a {@link DialogMessage} when it plays. */
public enum Visibility {
    /** Only the interacting player. Ignores displayDuration — see {@link AdvanceMode}. */
    SELF,
    /** Every player within the message's radius. */
    RADIUS,
    /** Every online player. */
    GLOBAL
}