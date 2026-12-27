package me.stormgrizli.stormcoreplugin;

import me.stormgrizli.stormcoreplugin.command.StormCoreCommand;
import me.stormgrizli.stormcoreplugin.core.Manager;
import me.stormgrizli.stormcoreplugin.dialog.ConversationManager;
import me.stormgrizli.stormcoreplugin.dialog.DialogLibrary;
import me.stormgrizli.stormcoreplugin.dialog.Placeholders;
import me.stormgrizli.stormcoreplugin.dialog.PlayerProgressStore;
import me.stormgrizli.stormcoreplugin.dialog.VoiceManager;
import me.stormgrizli.stormcoreplugin.dialog.gui.ChatInputManager;
import me.stormgrizli.stormcoreplugin.dialog.gui.CommandBlockImportManager;
import me.stormgrizli.stormcoreplugin.dialog.gui.DialogLibraryEditorGuiListener;
import me.stormgrizli.stormcoreplugin.dialog.gui.GuiProtectionListener;
import me.stormgrizli.stormcoreplugin.dialog.gui.MessageStepEditorGuiListener;
import me.stormgrizli.stormcoreplugin.dialog.gui.SequenceEditorGuiListener;
import me.stormgrizli.stormcoreplugin.dialog.gui.VoiceGuiListener;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcChunkLoadListener;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcCleanupListener;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcInteractListener;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcManager;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcProtectionListener;
import me.stormgrizli.stormcoreplugin.dialog.npc.NpcStorage;
import me.stormgrizli.stormcoreplugin.dialog.npc.SkinService;
import me.stormgrizli.stormcoreplugin.managers.CommandManager;
import me.stormgrizli.stormcoreplugin.managers.ConfigManager;
import me.stormgrizli.stormcoreplugin.managers.ModuleManager;
import me.stormgrizli.stormcoreplugin.menu.MenuListener;
import me.stormgrizli.stormcoreplugin.menu.MenuMemoryListener;
import me.stormgrizli.stormcoreplugin.menu.StormMenus;
import net.kyori.adventure.text.Component;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/**
 * Main entry point of the StormCore plugin.
 */
public final class StormCorePlugin extends JavaPlugin {

    private static StormCorePlugin instance;

    private VoiceManager voiceManager;
    private DialogLibrary dialogLibrary;
    private SkinService skinService;
    private NpcManager npcManager;
    private PlayerProgressStore progressStore;
    private ConversationManager conversationManager;
    private ChatInputManager chatInputManager;
    private CommandBlockImportManager commandBlockImportManager;
    private StormMenus menus;

    private ConfigManager configManager;
    private ModuleManager moduleManager;
    private CommandManager commandManager;
    private List<Manager> managers;

    public static StormCorePlugin getInstance() {
        return instance;
    }

    @Override
    public void onEnable() {
        instance = this;

        configManager = new ConfigManager(this);
        moduleManager = new ModuleManager();
        commandManager = new CommandManager(this);
        managers = List.of(configManager, commandManager, moduleManager);
        for (final Manager manager : managers) {
            manager.enable();
        }

        me.stormgrizli.stormcoreplugin.lang.Lang.load(this);
        voiceManager = new VoiceManager(this);
        voiceManager.load();
        dialogLibrary = new DialogLibrary(this);
        dialogLibrary.load();

        skinService = new SkinService(this);
        npcManager = new NpcManager(this, new NpcStorage(this), skinService);
        npcManager.load();

        progressStore = new PlayerProgressStore(this);
        conversationManager = new ConversationManager(this, npcManager, dialogLibrary, voiceManager, progressStore);
        npcManager.getWalker().setBusyCheck(conversationManager::isNpcInConversation);
        chatInputManager = new ChatInputManager(this);
        commandBlockImportManager = new CommandBlockImportManager(this);

        menus = new StormMenus(this, npcManager, dialogLibrary, voiceManager, conversationManager, progressStore,
                chatInputManager, commandBlockImportManager);

        commandManager.registerCommand(StormCoreCommand.create(this));
        commandManager.registerCommand(StormCoreCommand.createChoiceCommand(this));

        final var pluginManager = getServer().getPluginManager();
        pluginManager.registerEvents(new GuiProtectionListener(), this);
        pluginManager.registerEvents(new MenuListener(this), this);
        pluginManager.registerEvents(new MenuMemoryListener(menus, dialogLibrary, voiceManager), this);
        pluginManager.registerEvents(new VoiceGuiListener(voiceManager, conversationManager, chatInputManager), this);
        pluginManager.registerEvents(new NpcInteractListener(npcManager, conversationManager), this);
        pluginManager.registerEvents(chatInputManager, this);
        pluginManager.registerEvents(commandBlockImportManager, this);
        pluginManager.registerEvents(new NpcProtectionListener(npcManager), this);
        pluginManager.registerEvents(new NpcCleanupListener(npcManager), this);
        pluginManager.registerEvents(new NpcChunkLoadListener(npcManager), this);
        pluginManager.registerEvents(new DialogLibraryEditorGuiListener(dialogLibrary, conversationManager, chatInputManager), this);
        pluginManager.registerEvents(new MessageStepEditorGuiListener(dialogLibrary, voiceManager, chatInputManager, commandBlockImportManager), this);
        pluginManager.registerEvents(new SequenceEditorGuiListener(dialogLibrary, npcManager, conversationManager, chatInputManager, commandBlockImportManager, voiceManager), this);
        getComponentLogger().info(Component.text("StormCore has been enabled."));
    }

    /** /storm reload: config.yml, dialogs and voices. NPC entities are left alone. */
    public void reloadContent() {
        conversationManager.stopAll();
        configManager.reload();
        me.stormgrizli.stormcoreplugin.lang.Lang.load(this);
        dialogLibrary.reload();
        voiceManager.reload();
        Placeholders.resetHooks();
    }

    @Override
    public void onDisable() {
        // 1. Remove temporary import command blocks first.
        if (commandBlockImportManager != null) {
            commandBlockImportManager.shutdown();
        }
        // 2. Stop typewriters, timers and conversations.
        if (conversationManager != null) {
            conversationManager.shutdown();
        }
        // 3. Despawn NPC entities.
        if (npcManager != null) {
            npcManager.shutdown();
        }
        if (skinService != null) {
            skinService.shutdown();
        }
        // 4. Platform managers, in reverse order.
        if (managers != null) {
            for (int i = managers.size() - 1; i >= 0; i--) {
                managers.get(i).disable();
            }
        }
        getComponentLogger().info(Component.text("StormCore has been disabled."));
        instance = null;
    }

    public ConfigManager getConfigManager() { return configManager; }
    public ModuleManager getModuleManager() { return moduleManager; }
    public CommandManager getCommandManager() { return commandManager; }
    public ConversationManager getConversationManager() { return conversationManager; }
    public NpcManager getNpcManager() { return npcManager; }
    public PlayerProgressStore getProgressStore() { return progressStore; }
    public StormMenus getMenus() { return menus; }
}
