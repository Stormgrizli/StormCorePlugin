package me.stormgrizli.stormcoreplugin.oculus;

import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcGuests;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The NPCs of Oculus as StormCore's walker and menus see them. Their id is the one their saved progress has
 * ({@link OculusBindings#progressId}); routes and settings are kept in {@code oculus.yml}.
 */
public final class OculusGuests implements NpcGuests {

    /** Slower than StormCore's mannequins: this is a calm step, and the legs are really seen. */
    private static final double SPEED = 2.2;
    private static final double RADIUS = 6.0;

    private final OculusHook oculus;
    private final Map<String, UUID> ids = new HashMap<>();

    public OculusGuests(final OculusHook oculus) {
        this.oculus = oculus;
    }

    private Optional<OculusHook.Npc> npc(final UUID id) {
        return oculus.npcs().stream().filter(npc -> id(npc).equals(id)).findFirst();
    }

    private UUID id(final OculusHook.Npc npc) {
        return ids.computeIfAbsent(npc.id(), OculusBindings::progressId);
    }

    private NpcData data(final OculusHook.Npc npc) {
        final Location home = npc.home();
        if (home == null) {
            return null; // its world isn't loaded
        }
        final OculusBindings.Binding binding = oculus.bindings().get(npc.id());
        final Map<String, Object> settings = new HashMap<>(binding.settings());
        settings.putIfAbsent(NpcData.META_WALK_SPEED, SPEED);
        return new NpcData(id(npc), null, npc.id(), Component.text(npc.name()), null, EntityType.MANNEQUIN,
                home.getWorld().getName(), home.getX(), home.getY(), home.getZ(), home.getYaw(), 0f,
                binding.dialogs(), RADIUS, settings, binding.endMode(), binding.routes());
    }

    @Override
    public List<NpcData> all() {
        return oculus.npcs().stream().map(this::data).filter(Objects::nonNull).toList();
    }

    @Override
    public Optional<NpcData> get(final UUID id) {
        return npc(id).map(this::data);
    }

    @Override
    public void save(final NpcData npc) {
        final Map<String, Object> settings = new HashMap<>(npc.metadata());
        settings.remove(NpcData.META_WALK_SPEED, SPEED);
        oculus.bindings().set(npc.internalId(), new OculusBindings.Binding(npc.dialogSequenceIds(), npc.conversationEndMode(),
                npc.routes(), settings));
    }

    @Override
    public Optional<Location> place(final UUID id) {
        return npc(id).map(OculusHook.Npc::place).map(Location::clone);
    }

    @Override
    public boolean move(final UUID id, final Location to) {
        return npc(id).map(npc -> oculus.move(npc.id(), to)).orElse(false);
    }

    @Override
    public boolean settle(final UUID id, final Location home) {
        return npc(id).map(npc -> oculus.settle(npc.id(), home)).orElse(false);
    }

    @Override
    public boolean isTalking(final UUID id) {
        return npc(id).map(npc -> oculus.isBusy(npc.id())).orElse(false);
    }
}
