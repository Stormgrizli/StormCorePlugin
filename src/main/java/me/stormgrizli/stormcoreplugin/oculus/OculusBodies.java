package me.stormgrizli.stormcoreplugin.oculus;

import derti.oculus.api.NpcBody;
import derti.oculus.api.OculusNpcApi;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcBodies;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcSkin;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Bodies of the kind Oculus' own NPCs have. */
final class OculusBodies implements NpcBodies {

    private final JavaPlugin plugin;
    private final Supplier<OculusNpcApi> api;
    private final Map<UUID, NpcBody> bodies = new HashMap<>();

    OculusBodies(final JavaPlugin plugin, final Supplier<OculusNpcApi> api) {
        this.plugin = plugin;
        this.api = api;
    }

    @Override
    public void dress(final UUID npcId, final Mannequin mannequin, final NpcSkin skin) {
        undress(npcId);
        final OculusNpcApi oculus = api.get();
        if (oculus != null) {
            bodies.put(npcId, oculus.dress(plugin, mannequin, skin(skin)));
        }
    }

    private static derti.oculus.api.NpcSkin skin(final NpcSkin skin) {
        if (skin == null) {
            return derti.oculus.api.NpcSkin.DEFAULT;
        }
        if (skin.kind() == NpcSkin.Kind.PACK) {
            return new derti.oculus.api.NpcSkin(null, skin.source(), skin.slim());
        }
        return skin.isResolved() ? new derti.oculus.api.NpcSkin(skin.value(), null, skin.slim() || isSlim(skin.value()))
                : derti.oculus.api.NpcSkin.DEFAULT;
    }

    /** A copied player skin says itself what arms it has. */
    private static boolean isSlim(final String texture) {
        try {
            return new String(Base64.getDecoder().decode(texture), StandardCharsets.UTF_8).replaceAll("\\s", "").contains("\"model\":\"slim\"");
        } catch (final IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public void undress(final UUID npcId) {
        final NpcBody body = bodies.remove(npcId);
        if (body != null) {
            body.remove();
        }
    }

    private void with(final UUID npcId, final Consumer<NpcBody> action) {
        final NpcBody body = bodies.get(npcId);
        if (body != null && body.isValid()) {
            action.accept(body);
        }
    }

    @Override
    public void listen(final UUID npcId, final Player player) {
        with(npcId, body -> body.listen(player));
    }

    @Override
    public void dismiss(final UUID npcId, final Player player) {
        with(npcId, body -> body.dismiss(player));
    }

    @Override
    public void perform(final UUID npcId, final String gesture) {
        with(npcId, body -> body.perform(gesture));
    }
}
