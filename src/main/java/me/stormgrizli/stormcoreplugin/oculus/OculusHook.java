package me.stormgrizli.stormcoreplugin.oculus;

import me.stormgrizli.stormcoreplugin.dialog.npc.NpcBodies;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/**
 * What the rest of StormCore sees of the Oculus plugin. Contains no Oculus classes, so it is
 * safe to use without Oculus installed; {@link OculusBridge} is the only implementation.
 */
public interface OculusHook {

    /** An entry of one of Oculus' lists: the id is stored, the (Russian) name is shown. */
    record Option(String id, String name) {
    }

    /**
     * @param place where it stands right now, null while its world isn't loaded
     * @param home  where it belongs, null while its world isn't loaded
     */
    record Npc(String id, String name, Location place, Location home) {
    }

    List<Npc> npcs();

    List<Option> gestures();

    List<Option> shots();

    List<Option> actions();

    List<Option> tags();

    /** Shows a gesture; false if the NPC is busy or nobody is near it. */
    boolean preview(Player player, String npcId, String gestureId);

    /** One step of a walk. False while it is talking. */
    boolean move(String npcId, Location to);

    /** Makes a place its home. False while it is talking. */
    boolean settle(String npcId, Location home);

    /** True while somebody talks to it. */
    boolean isBusy(String npcId);

    /** True while it walked somewhere in a talk and the player still has to come there: it doesn't patrol then. */
    boolean isExpected(UUID progressId);

    /** Animated bodies for StormCore's own mannequins. */
    NpcBodies bodies();

    OculusBindings bindings();

    boolean isTalking(Player player);

    /** Ends the player's talk with an Oculus NPC, if there is one. */
    void stop(Player player);

    void stopAll();
}
