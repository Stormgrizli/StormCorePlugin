package me.stormgrizli.stormcoreplugin.dialog;

import org.bukkit.Sound;

/**
 * Defines the voice sound profile played while a dialog line is being typed.
 * <p>
 * Sound, volume, pitch and minimum replay interval are bundled into the
 * enum constant itself instead of being resolved via external switch
 * statements. This keeps the mapping in one place and means adding a new
 * voice never requires touching unrelated playback code.
 */
public enum VoiceType {

    /**
     * No sound is played.
     */
    NONE(new VoiceProfile("null", null, 0f, 1f, 0L)),

    /**
     * Villager-style voice, used for neutral or friendly NPCs.
     */
    VILLAGER(new VoiceProfile("villager", Sound.ENTITY_VILLAGER_AMBIENT, 1f, 1f, 2000L)),

    /**
     * Zombie-style voice, used for hostile or corrupted NPCs.
     */
    ZOMBIE(new VoiceProfile("zombie", Sound.ENTITY_ZOMBIE_AMBIENT, 1f, 1f, 150L)),

    /**
     * Female-style voice. Vanilla has no dedicated female mob sound, so a
     * pitch-shifted villager sound is used as a substitute.
     */
    FEMALE(new VoiceProfile("female", Sound.ENTITY_VILLAGER_AMBIENT, 1f, 1.5f, 150L));

    private final VoiceProfile profile;

    VoiceType(final VoiceProfile profile) {
        this.profile = profile;
    }

    /**
     * Returns the full sound profile for this voice type.
     *
     * @return the voice profile
     */
    public VoiceProfile getProfile() {
        return profile;
    }

    /**
     * Returns the sound to play for this voice type.
     *
     * @return the sound, or null if this voice type produces no sound
     */
    public Sound getSound() {
        return profile.sound();
    }

    /**
     * Returns the volume to play the sound at.
     *
     * @return the volume
     */
    public float getVolume() {
        return profile.volume();
    }

    /**
     * Returns the pitch to play the sound at.
     *
     * @return the pitch
     */
    public float getPitch() {
        return profile.pitch();
    }

    /**
     * Returns the minimum time that must pass between consecutive plays of
     * this voice's sound, so rapid text reveal doesn't spam audio.
     *
     * @return the minimum interval in milliseconds
     */
    public long getMinimumIntervalMillis() {
        return profile.minimumIntervalMillis();
    }
}