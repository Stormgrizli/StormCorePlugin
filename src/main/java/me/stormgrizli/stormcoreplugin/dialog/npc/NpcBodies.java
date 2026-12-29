package me.stormgrizli.stormcoreplugin.dialog.npc;

import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Animated bodies (idle animations, gestures, a walk with knees and elbows) that another plugin draws in place of
 * the mannequins of StormCore's NPCs. The mannequin stays: it is what walks, is clicked and is seen by players
 * who can't see the body.
 */
public interface NpcBodies {

    /** Draws a body, or replaces the old one, e.g. after the skin changed. */
    void dress(UUID npcId, Mannequin mannequin, NpcSkin skin);

    /** Only the mannequin is left. */
    void undress(UUID npcId);

    /** The player talks to the NPC: it looks at them and isn't bored. */
    void listen(UUID npcId, Player player);

    void dismiss(UUID npcId, Player player);

    /** Shows a gesture until the next one; "" = just stands. */
    void perform(UUID npcId, String gesture);
}
