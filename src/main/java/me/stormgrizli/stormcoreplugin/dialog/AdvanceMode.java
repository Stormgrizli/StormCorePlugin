package me.stormgrizli.stormcoreplugin.dialog;

/** How a conversation moves past a completed message. */
public enum AdvanceMode {
    /** Advances automatically after displayDuration. */
    AUTO,
    /** Waits for the interacting player to right-click the NPC again. */
    CLICK,
    /** Reserved for future quest-condition gating. Never auto-advances. */
    CONDITION
}