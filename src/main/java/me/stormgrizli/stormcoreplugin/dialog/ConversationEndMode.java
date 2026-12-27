package me.stormgrizli.stormcoreplugin.dialog;

/** Governs what happens once a player finishes the NPC's last configured DialogSequence. */
public enum ConversationEndMode {
    /** Next interaction restarts from the first sequence — a click is still required. */
    RESET,
    /** The first sequence restarts immediately with no click required. */
    LOOP,
    /** Every future interaction replays the last sequence again. */
    STAY_LAST
}