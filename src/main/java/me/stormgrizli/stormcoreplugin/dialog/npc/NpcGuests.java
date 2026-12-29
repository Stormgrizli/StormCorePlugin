package me.stormgrizli.stormcoreplugin.dialog.npc;

import org.bukkit.Location;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * NPCs whose bodies belong to another plugin, but that walk like StormCore's own: they have routes,
 * a patrol and a speed, and Walk steps can use them. {@link NpcManager} asks here for every id it doesn't know.
 */
public interface NpcGuests {

    List<NpcData> all();

    Optional<NpcData> get(UUID id);

    /** Keeps routes, dialogs and settings; the rest belongs to the other plugin. */
    void save(NpcData npc);

    /** Where it stands right now, empty while it isn't in a loaded world. */
    Optional<Location> place(UUID id);

    /** One step of a walk. False while it is talking. */
    boolean move(UUID id, Location to);

    /** Makes a place its home. False while it is talking. */
    boolean settle(UUID id, Location home);

    boolean isTalking(UUID id);
}
