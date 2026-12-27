package me.stormgrizli.stormcoreplugin.dialog.gui;

import me.stormgrizli.stormcoreplugin.lang.Lang;
import me.stormgrizli.stormcoreplugin.dialog.*;
import me.stormgrizli.stormcoreplugin.dialog.step.ClickBehavior;
import me.stormgrizli.stormcoreplugin.dialog.step.MessageStep;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Handles clicks across all voice GUI inventories. Text input goes through {@link ChatInputManager}. */
public final class VoiceGuiListener implements Listener {
    private final VoiceManager voiceManager;
    private final ConversationManager conversationManager;
    private final ChatInputManager chatInput;
    private final Map<UUID, Boolean> deleteMode = new ConcurrentHashMap<>();

    public VoiceGuiListener(final VoiceManager voiceManager, final ConversationManager conversationManager, final ChatInputManager chatInput) {
        this.voiceManager = Objects.requireNonNull(voiceManager, "voiceManager must not be null");
        this.conversationManager = Objects.requireNonNull(conversationManager, "conversationManager must not be null");
        this.chatInput = Objects.requireNonNull(chatInput, "chatInput must not be null");
    }

    @EventHandler
    public void onInventoryClick(final InventoryClickEvent event) {
        final Object holder = event.getInventory().getHolder();
        if (!(holder instanceof StormGuiHolder) || !StormGuiHolder.isMenuClick(event)) {
            return; // GuiProtectionListener already cancelled it
        }

        if (holder instanceof VoiceListHolder listHolder) {
            event.setCancelled(true);
            handleListClick(event, listHolder);
        } else if (holder instanceof VoiceEditorHolder editorHolder) {
            event.setCancelled(true);
            handleEditorClick(event, editorHolder);
        } else if (holder instanceof SoundSelectorHolder selectorHolder) {
            event.setCancelled(true);
            handleSoundSelectorClick(event, selectorHolder);
        } else if (holder instanceof VoiceDeleteConfirmHolder confirmHolder) {
            event.setCancelled(true);
            handleConfirmClick(event, confirmHolder);
        }
    }

    private void handleListClick(final InventoryClickEvent event, final VoiceListHolder holder) {
        final ItemStack clicked = event.getCurrentItem();
        final String label = displayName(clicked);
        if (label == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        switch (label) {
            case "Previous Page" -> player.openInventory(VoiceGuiService.buildListInventory(voiceManager, holder.getPage() - 1, holder.getFilter()));
            case "Next Page" -> player.openInventory(VoiceGuiService.buildListInventory(voiceManager, holder.getPage() + 1, holder.getFilter()));
            case "\u2795 Create Profile" -> chatInput.prompt(player,
                    Lang.text("Type the new profile name in chat.").color(NamedTextColor.YELLOW),
                    (p, input) -> {
                        try {
                            final VoiceProfile created = voiceManager.createProfile(input);
                            p.sendMessage(Lang.text("Created voice '" + created.id() + "'.").color(NamedTextColor.GREEN));
                            p.openInventory(VoiceGuiService.buildEditorInventory(voiceManager, created.id()));
                        } catch (final IllegalArgumentException e) {
                            p.sendMessage(Lang.text("Could not create profile: " + e.getMessage()).color(NamedTextColor.RED));
                            p.openInventory(VoiceGuiService.buildListInventory(voiceManager, 0, null));
                        }
                    },
                    () -> player.openInventory(VoiceGuiService.buildListInventory(voiceManager, holder.getPage(), holder.getFilter())));
            case "\uD83D\uDDD1 Toggle Delete Mode" -> {
                final boolean now = !deleteMode.getOrDefault(player.getUniqueId(), false);
                deleteMode.put(player.getUniqueId(), now);
                player.sendMessage(Lang.text("Delete mode " + (now ? "ON" : "OFF")
                        + " — click a profile to delete it.").color(NamedTextColor.YELLOW));
            }
            case "\u2B05 Back" -> me.stormgrizli.stormcoreplugin.menu.StormMenus.get().openMain(player);
            case "\u27F3 Reload" -> {
                voiceManager.reload();
                player.sendMessage(Lang.text("voices.yml reloaded.").color(NamedTextColor.GREEN));
                player.openInventory(VoiceGuiService.buildListInventory(voiceManager, 0, null));
            }
            default -> handleVoiceItemClick(event, player, clicked, holder);
        }
    }

    private void handleVoiceItemClick(final InventoryClickEvent event, final Player player, final ItemStack clicked, final VoiceListHolder holder) {
        final String id = displayName(clicked);
        if (id == null || !voiceManager.hasVoice(id)) {
            return;
        }

        final boolean deleteRequested = event.getClick() == ClickType.SHIFT_RIGHT
                || deleteMode.getOrDefault(player.getUniqueId(), false);

        if (deleteRequested) {
            player.openInventory(VoiceGuiService.buildConfirmInventory(id, holder.getPage()));
        } else {
            player.openInventory(VoiceGuiService.buildEditorInventory(voiceManager, id));
        }
    }

    private void handleConfirmClick(final InventoryClickEvent event, final VoiceDeleteConfirmHolder holder) {
        final String label = displayName(event.getCurrentItem());
        if (label == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        if ("YES".equals(label)) {
            voiceManager.deleteProfile(holder.getVoiceId());
            deleteMode.remove(player.getUniqueId());
            player.sendMessage(Lang.text("Deleted '" + holder.getVoiceId() + "'.").color(NamedTextColor.GREEN));
        }
        player.openInventory(VoiceGuiService.buildListInventory(voiceManager, holder.getReturnPage(), null));
    }

    private void handleEditorClick(final InventoryClickEvent event, final VoiceEditorHolder holder) {
        final String action = displayName(event.getCurrentItem());
        if (action == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        final String id = holder.getVoiceId();
        final VoiceProfile existing = voiceManager.getVoice(id);

        if ("Change Sound".equals(action)) {
            if (event.getClick().isRightClick()) {
                // Bug fix 2: preview in place, no navigation, no inventory close.
                preview(player, existing);
            } else {
                player.openInventory(VoiceGuiService.buildSoundSelectorInventory(id, 0, null));
            }
            return;
        }

        switch (action) {
            case "Increase Pitch" -> applyAndPreview(id, existing, existing.volume(), clamp(existing.pitch() + 0.1f, 0.5f, 2f), existing.minimumIntervalMillis(), event, player);
            case "Decrease Pitch" -> applyAndPreview(id, existing, existing.volume(), clamp(existing.pitch() - 0.1f, 0.5f, 2f), existing.minimumIntervalMillis(), event, player);
            case "Increase Volume" -> applyAndPreview(id, existing, clamp(existing.volume() + 0.1f, 0f, 2f), existing.pitch(), existing.minimumIntervalMillis(), event, player);
            case "Decrease Volume" -> applyAndPreview(id, existing, clamp(existing.volume() - 0.1f, 0f, 2f), existing.pitch(), existing.minimumIntervalMillis(), event, player);
            case "Increase Interval" -> applyAndPreview(id, existing, existing.volume(), existing.pitch(), existing.minimumIntervalMillis() + 10L, event, player);
            case "Decrease Interval" -> applyAndPreview(id, existing, existing.volume(), existing.pitch(), Math.max(0L, existing.minimumIntervalMillis() - 10L), event, player);
            case "Test Voice" -> testVoice(player, id);
            case "Reset To Default" -> {
                voiceManager.updateVoice(voiceManager.getDefault(id));
                VoiceGuiService.refreshEditorInventory(event.getInventory(), voiceManager, id);
            }
            case "Rename Profile" -> chatInput.prompt(player,
                    Lang.text("Type the new name for '" + id + "' in chat.").color(NamedTextColor.YELLOW),
                    (p, input) -> {
                        try {
                            final VoiceProfile renamed = voiceManager.renameProfile(id, input);
                            p.sendMessage(Lang.text("Renamed to '" + renamed.id() + "'.").color(NamedTextColor.GREEN));
                            p.openInventory(VoiceGuiService.buildEditorInventory(voiceManager, renamed.id()));
                        } catch (final IllegalArgumentException e) {
                            p.sendMessage(Lang.text("Could not rename: " + e.getMessage()).color(NamedTextColor.RED));
                            p.openInventory(VoiceGuiService.buildEditorInventory(voiceManager, id));
                        }
                    },
                    () -> player.openInventory(VoiceGuiService.buildEditorInventory(voiceManager, id)));
            case "Duplicate Profile" -> {
                final VoiceProfile copy = voiceManager.duplicateProfile(id);
                player.sendMessage(Lang.text("Created '" + copy.id() + "'.").color(NamedTextColor.GREEN));
                player.openInventory(VoiceGuiService.buildEditorInventory(voiceManager, copy.id()));
            }
            case "Save" -> player.sendMessage(Lang.text("Voice '" + id + "' is already saved.").color(NamedTextColor.GRAY));
            case "Back" -> me.stormgrizli.stormcoreplugin.menu.StormMenus.get().openVoiceList(player);
            default -> { }
        }
    }

    private void handleSoundSelectorClick(final InventoryClickEvent event, final SoundSelectorHolder holder) {
        final String action = displayName(event.getCurrentItem());
        if (action == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        switch (action) {
            case "Previous Page" -> player.openInventory(VoiceGuiService.buildSoundSelectorInventory(
                    holder.getTargetVoiceId(), Math.max(0, holder.getPage() - 1), holder.getFilter()));
            case "Next Page" -> player.openInventory(VoiceGuiService.buildSoundSelectorInventory(
                    holder.getTargetVoiceId(), holder.getPage() + 1, holder.getFilter()));
            case "Back" -> player.openInventory(VoiceGuiService.buildEditorInventory(voiceManager, holder.getTargetVoiceId()));
            case "Search" -> chatInput.prompt(player,
                    Lang.text("Type a sound name to search.").color(NamedTextColor.YELLOW),
                    (p, input) -> p.openInventory(VoiceGuiService.buildSoundSelectorInventory(holder.getTargetVoiceId(), 0, input)),
                    () -> player.openInventory(VoiceGuiService.buildSoundSelectorInventory(holder.getTargetVoiceId(), holder.getPage(), holder.getFilter())));
            default -> assignSound(player, holder, action);
        }
    }

    private void assignSound(final Player player, final SoundSelectorHolder holder, final String soundName) {
        final Sound sound = voiceManager.parseSoundInput(soundName);
        if (sound == null) {
            return;
        }

        final VoiceProfile existing = voiceManager.getVoice(holder.getTargetVoiceId());
        final VoiceProfile updated = new VoiceProfile(holder.getTargetVoiceId(), sound, existing.volume(), existing.pitch(), existing.minimumIntervalMillis());
        voiceManager.updateVoice(updated);
        preview(player, updated);
        player.openInventory(VoiceGuiService.buildEditorInventory(voiceManager, holder.getTargetVoiceId()));
    }

    private void applyAndPreview(final String id, final VoiceProfile existing, final float volume, final float pitch,
                                 final long interval, final InventoryClickEvent event, final Player player) {
        final VoiceProfile updated = new VoiceProfile(id, existing.sound(), volume, pitch, interval);
        voiceManager.updateVoice(updated);
        preview(player, updated);
        VoiceGuiService.refreshEditorInventory(event.getInventory(), voiceManager, id);
    }

    private void preview(final Player player, final VoiceProfile profile) {
        if (profile.sound() != null) {
            player.playSound(player.getLocation(), profile.sound(), profile.volume(), profile.pitch());
        }
    }

    private void testVoice(final Player player, final String voiceId) {
        final MessageStep step = new MessageStep(
                Lang.text("Testing voice: " + voiceId).color(NamedTextColor.WHITE),
                voiceId,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                Visibility.SELF,
                10.0,
                AdvanceMode.AUTO,
                Duration.ZERO,
                ClickBehavior.IGNORE
        );
        conversationManager.previewSequence(player, new DialogSequence("voicetest-preview", "VoiceTest", List.of(step)));
    }

    private static float clamp(final float value, final float min, final float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String displayName(final ItemStack item) {
        if (item == null) {
            return null;
        }
        final ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasDisplayName()) {
            return null;
        }
        return Lang.untranslate(PlainTextComponentSerializer.plainText().serialize(meta.displayName()));
    }
}