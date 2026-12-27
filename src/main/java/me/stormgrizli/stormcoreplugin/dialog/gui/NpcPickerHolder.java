package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class NpcPickerHolder implements StormGuiHolder {

    private final String targetSequenceId;
    private final int page;
    private final String filter;
    private final java.util.Map<Integer, java.util.UUID> slotNpcIds = new java.util.HashMap<>();
    private Inventory inventory;

    void setNpcAtSlot(final int slot, final java.util.UUID npcId) {
        slotNpcIds.put(slot, npcId);
    }

    public java.util.Optional<java.util.UUID> getNpcAtSlot(final int slot) {
        return java.util.Optional.ofNullable(slotNpcIds.get(slot));
    }

    public NpcPickerHolder(final String targetSequenceId, final int page, final String filter) {
        this.targetSequenceId = targetSequenceId;
        this.page = page;
        this.filter = filter;
    }

    public String getTargetSequenceId() {
        return targetSequenceId;
    }

    public int getPage() {
        return page;
    }

    public String getFilter() {
        return filter;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void setInventory(final Inventory inventory) {
        this.inventory = inventory;
    }
}