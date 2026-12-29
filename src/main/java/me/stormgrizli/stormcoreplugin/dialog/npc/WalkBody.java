package me.stormgrizli.stormcoreplugin.dialog.npc;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;

import java.util.UUID;

/** What {@link NpcWalker} moves: an entity of StormCore or an NPC of another plugin. */
interface WalkBody {

    Location place();

    void move(Location to);

    static WalkBody of(final Entity entity) {
        return new WalkBody() {
            @Override
            public Location place() {
                return entity.getLocation();
            }

            @Override
            public void move(final Location to) {
                entity.teleport(to);
                if (entity instanceof LivingEntity living) {
                    living.setBodyYaw(to.getYaw());
                }
            }
        };
    }

    static WalkBody of(final NpcGuests guests, final UUID id, final Location place) {
        return new WalkBody() {
            private Location now = place;

            @Override
            public Location place() {
                return now;
            }

            @Override
            public void move(final Location to) {
                if (guests.move(id, to)) {
                    now = to;
                }
            }
        };
    }
}
