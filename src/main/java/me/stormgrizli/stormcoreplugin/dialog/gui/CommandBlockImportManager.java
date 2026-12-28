package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.CommandBlock;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Captures raw Adventure JSON (or a /tellraw command) via a temporary,
 * player-only Command Block instead of chat.
 * <p>
 * Safety rules:
 * <ul>
 *   <li>The temporary block is only ever placed into an <b>empty (air) block</b> near the player —
 *       never on top of chests, bedrock or anyone's build — so restoring it is just "set back to air"
 *       and no item can be lost or duplicated.</li>
 *   <li>Every placed block is recorded in {@code import-blocks.yml}; if the server crashes mid-import,
 *       leftovers are cleaned up on the next start.</li>
 *   <li>The block can't be broken, blown up or powered by redstone while the import is pending.</li>
 * </ul>
 */
public final class CommandBlockImportManager implements Listener {

    private record PendingImport(Location location, Consumer<Component> onSuccess, Runnable onCancel, String initial, boolean plain) {
    }

    private static final Pattern TELLRAW_PREFIX = Pattern.compile("^/?tellraw\\s+\\S+\\s+", Pattern.CASE_INSENSITIVE);

    private final JavaPlugin plugin;
    private final File recoveryFile;
    private final Map<UUID, PendingImport> pending = new ConcurrentHashMap<>();

    public CommandBlockImportManager(final JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
        this.recoveryFile = new File(plugin.getDataFolder(), "import-blocks.yml");
        recoverLeftovers();
    }

    public void startImport(final Player player, final Consumer<Component> onSuccess, final Runnable onCancel) {
        startImport(player, onSuccess, onCancel, "", false);
    }

    /**
     * Plain text instead of JSON.
     *
     * @param initial already in the field, to edit an existing text
     */
    public void startPlainImport(final Player player, final String initial, final Consumer<String> onSuccess, final Runnable onCancel) {
        startImport(player, component -> onSuccess.accept(PlainTextComponentSerializer.plainText().serialize(component)), onCancel, initial, true);
    }

    private void startImport(final Player player, final Consumer<Component> onSuccess, final Runnable onCancel,
                             final String initial, final boolean plain) {
        cancelImport(player, false);

        if (!player.isOp() && !player.hasPermission("minecraft.commandblock")) {
            player.sendMessage(Lang.text(
                            "Note: editing a command block requires the 'minecraft.commandblock' permission "
                                    + "(operators have this by default). If the edit screen doesn't open, ask an admin.")
                    .color(NamedTextColor.YELLOW));
        }

        final Block block = findFreeSpot(player);
        if (block == null) {
            player.sendMessage(Lang.text("No free space for the temporary command block — stand somewhere with "
                    + "an empty block in front of you and try again.").color(NamedTextColor.RED));
            if (onCancel != null) {
                onCancel.run();
            }
            return;
        }
        player.closeInventory();

        final Location blockLocation = block.getLocation();
        block.setType(Material.COMMAND_BLOCK, false);
        if (block.getState() instanceof CommandBlock commandBlock) {
            commandBlock.setCommand(initial);
            commandBlock.setName(plain ? "Dialog Text" : "Dialog JSON Import");
            commandBlock.update(true, false);
        }

        pending.put(player.getUniqueId(), new PendingImport(blockLocation, onSuccess, onCancel, initial, plain));
        saveRecovery();

        player.sendMessage(Lang.text(plain
                ? "Right-click the command block, type the text as it is (no JSON, no colors), "
                        + "click Done, then right-click it again."
                : "Right-click the command block, paste Adventure JSON or a /tellraw command into the field, "
                        + "click Done, then right-click it again.").color(NamedTextColor.YELLOW));
        player.sendMessage(Lang.text("Type 'cancel' in chat or Shift+Right-Click the block to abort.").color(NamedTextColor.GRAY));
    }

    /** Looks for an air block in front of the player (eye level first, then feet level, then 1-3 blocks out). */
    private Block findFreeSpot(final Player player) {
        final Vector direction = player.getLocation().getDirection().setY(0);
        if (direction.lengthSquared() < 1.0E-4) {
            direction.setX(0).setZ(1);
        }
        direction.normalize();
        final World world = player.getWorld();
        for (final double distance : new double[]{2.0, 1.5, 3.0}) {
            for (final double height : new double[]{1.0, 0.0, 2.0}) {
                final Location candidate = player.getLocation().add(direction.clone().multiply(distance)).add(0, height, 0);
                if (candidate.getBlockY() < world.getMinHeight() || candidate.getBlockY() >= world.getMaxHeight()) {
                    continue;
                }
                final Block block = candidate.getBlock();
                if (block.getType().isAir() && !isPending(block.getLocation())
                        && !block.getLocation().equals(player.getLocation().getBlock().getLocation())
                        && !block.getLocation().equals(player.getEyeLocation().getBlock().getLocation())) {
                    return block;
                }
            }
        }
        return null;
    }

    private boolean isPending(final Location location) {
        return pending.values().stream().anyMatch(p -> p.location().equals(location));
    }

    @EventHandler
    public void onInteract(final PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        final Player player = event.getPlayer();
        final PendingImport session = pending.get(player.getUniqueId());
        if (session == null || event.getClickedBlock() == null
                || !event.getClickedBlock().getLocation().equals(session.location())) {
            return;
        }

        if (player.isSneaking()) {
            event.setCancelled(true);
            cancelImport(player, true);
            return;
        }

        if (!(event.getClickedBlock().getState() instanceof CommandBlock commandBlock)) {
            plugin.getLogger().warning("Pending command-block import target for " + player.getName()
                    + " is no longer a command block; cancelling import.");
            cancelImport(player, true);
            return;
        }

        final String raw = commandBlock.getCommand();
        if (raw == null || raw.isBlank() || raw.equals(session.initial())) {
            return; // first click just opens the editor; nothing typed yet
        }
        if (session.plain()) {
            event.setCancelled(true);
            finishImport(player, Component.text(raw.trim()));
            return;
        }

        final String stripped = TELLRAW_PREFIX.matcher(raw.trim()).replaceFirst("");
        final Component parsed;
        try {
            parsed = GsonComponentSerializer.gson().deserialize(stripped);
        } catch (final Exception e) {
            plugin.getLogger().log(Level.FINE, "Adventure JSON parse failed during command-block import for " + player.getName(), e);
            player.sendMessage(Lang.text("Invalid JSON: " + e.getMessage()).color(NamedTextColor.RED));
            player.sendMessage(Lang.text("Fix it in the block and right-click again, or type 'cancel'.").color(NamedTextColor.GRAY));
            return;
        }
        event.setCancelled(true);
        finishImport(player, parsed);
    }

    @EventHandler
    public void onChat(final AsyncChatEvent event) {
        final Player player = event.getPlayer();
        if (!pending.containsKey(player.getUniqueId())) {
            return;
        }
        final String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (text.equalsIgnoreCase("cancel")) {
            event.setCancelled(true);
            plugin.getServer().getScheduler().runTask(plugin, () -> cancelImport(player, true));
        }
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        cancelImport(event.getPlayer(), false);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBreak(final BlockBreakEvent event) {
        if (isPending(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBlockExplode(final BlockExplodeEvent event) {
        event.blockList().removeIf(block -> isPending(block.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntityExplode(final EntityExplodeEvent event) {
        event.blockList().removeIf(block -> isPending(block.getLocation()));
    }

    @EventHandler
    public void onRedstone(final BlockRedstoneEvent event) {
        if (isPending(event.getBlock().getLocation())) {
            event.setNewCurrent(0);
        }
    }

    /** Removes every pending block. Call from the plugin's onDisable(). */
    public void shutdown() {
        for (final UUID playerId : List.copyOf(pending.keySet())) {
            final PendingImport session = pending.remove(playerId);
            if (session != null) {
                restoreBlock(session.location());
            }
        }
        saveRecovery();
    }

    private void finishImport(final Player player, final Component parsed) {
        final PendingImport removed = pending.remove(player.getUniqueId());
        if (removed == null) {
            return;
        }
        restoreBlock(removed.location());
        saveRecovery();
        removed.onSuccess().accept(parsed);
    }

    private void cancelImport(final Player player, final boolean notify) {
        final PendingImport session = pending.remove(player.getUniqueId());
        if (session == null) {
            return;
        }
        restoreBlock(session.location());
        saveRecovery();
        if (notify) {
            player.sendMessage(Lang.text("Import cancelled.").color(NamedTextColor.YELLOW));
        }
        if (session.onCancel() != null) {
            session.onCancel().run();
        }
    }

    /** The block was air before we placed it, so restoring = air (only if it's still our command block). */
    private static void restoreBlock(final Location location) {
        final Block block = location.getBlock();
        if (block.getType() == Material.COMMAND_BLOCK) {
            block.setType(Material.AIR, false);
        }
    }

    // ------------------------------------------------------------------ crash recovery

    private void saveRecovery() {
        final YamlConfiguration yaml = new YamlConfiguration();
        final List<String> entries = new ArrayList<>();
        for (final PendingImport session : pending.values()) {
            final Location l = session.location();
            entries.add(Objects.requireNonNull(l.getWorld()).getName() + ";" + l.getBlockX() + ";" + l.getBlockY() + ";" + l.getBlockZ());
        }
        try {
            if (entries.isEmpty()) {
                if (recoveryFile.exists()) {
                    recoveryFile.delete();
                }
                return;
            }
            yaml.set("blocks", entries);
            yaml.save(recoveryFile);
        } catch (final IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not write import-blocks.yml", e);
        }
    }

    private void recoverLeftovers() {
        if (!recoveryFile.exists()) {
            return;
        }
        final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(recoveryFile);
        int cleaned = 0;
        for (final String entry : yaml.getStringList("blocks")) {
            final String[] parts = entry.split(";");
            if (parts.length != 4) {
                continue;
            }
            final World world = plugin.getServer().getWorld(parts[0]);
            if (world == null) {
                continue;
            }
            try {
                restoreBlock(new Location(world, Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3])));
                cleaned++;
            } catch (final NumberFormatException ignored) {
                // malformed line — skip
            }
        }
        recoveryFile.delete();
        if (cleaned > 0) {
            plugin.getLogger().info("Removed " + cleaned + " leftover import command block(s) from a previous run.");
        }
    }
}
