package me.stormgrizli.stormcoreplugin.dialog.npc;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.Locale;

/** One point of an NPC route, in the NPC's own world. */
public record NpcWaypoint(double x, double y, double z) {

    public static NpcWaypoint of(final Location location) {
        return new NpcWaypoint(round(location.getX()), round(location.getY()), round(location.getZ()));
    }

    public Location toLocation(final World world) {
        return new Location(world, x, y, z);
    }

    /** "x,y,z" — how routes are stored in npc/&lt;uuid&gt;.yml. */
    public String serialize() {
        return String.format(Locale.ROOT, "%.2f,%.2f,%.2f", x, y, z);
    }

    public static NpcWaypoint parse(final String raw) {
        final String[] parts = raw.split(",");
        if (parts.length != 3) {
            throw new IllegalArgumentException("Waypoint must be x,y,z: " + raw);
        }
        return new NpcWaypoint(Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim()), Double.parseDouble(parts[2].trim()));
    }

    private static double round(final double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
