package me.stormgrizli.stormcoreplugin.oculus;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * What the rest of StormCore sees of the Oculus plugin. Contains no Oculus classes, so it is
 * safe to use without Oculus installed; {@link OculusBridge} is the only implementation.
 */
public interface OculusHook {

    /** An entry of one of Oculus' lists: the id is stored, the (Russian) name is shown. */
    record Option(String id, String name) {
    }

    /** @param place where it stands, null while its world isn't loaded */
    record Npc(String id, String name, Location place) {
    }

    List<Npc> npcs();

    List<Option> gestures();

    List<Option> shots();

    List<Option> actions();

    List<Option> tags();

    /** Shows a gesture; false if the NPC is busy or nobody is near it. */
    boolean preview(Player player, String npcId, String gestureId);

    OculusBindings bindings();

    boolean isTalking(Player player);

    /** Ends the player's talk with an Oculus NPC, if there is one. */
    void stop(Player player);

    void stopAll();
}
