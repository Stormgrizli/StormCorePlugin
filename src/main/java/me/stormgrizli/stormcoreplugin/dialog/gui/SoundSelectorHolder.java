package me.stormgrizli.stormcoreplugin.dialog.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/**
 * Holder for the paginated sound selector, tracking which voice it will
 * assign the chosen sound to plus current page and search filter.
 */
public final class SoundSelectorHolder implements StormGuiHolder {

    private final String targetVoiceId;
    private final int page;
    private final String filter;
    private Inventory inventory;

    /**
     * Creates a new sound selector holder.
     *
     * @param targetVoiceId the voice id that will receive the selected sound
     * @param page          the current page, zero-indexed
     * @param filter        the current search filter, may be null
     */
    public SoundSelectorHolder(final String targetVoiceId, final int page, final String filter) {
        this.targetVoiceId = targetVoiceId;
        this.page = page;
        this.filter = filter;
    }

    /**
     * Returns the voice id that will receive the selected sound.
     *
     * @return the target voice id
     */
    public String getTargetVoiceId() {
        return targetVoiceId;
    }

    /**
     * Returns the current page.
     *
     * @return the page, zero-indexed
     */
    public int getPage() {
        return page;
    }

    /**
     * Returns the current search filter.
     *
     * @return the filter, or null if unset
     */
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