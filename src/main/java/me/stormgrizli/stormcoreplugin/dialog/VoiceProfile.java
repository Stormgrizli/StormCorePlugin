package me.stormgrizli.stormcoreplugin.dialog;

import org.bukkit.Sound;

/**
 * Immutable playback parameters for one named voice.
 * <p>
 * Kept as a plain value type (not an enum) because voices are now
 * data-driven from {@code voices.yml} — new voices must not require a code
 * change or a recompile.
 *
 * @param id                      the voice's config key, lowercase
 * @param sound                   the sound to play, or null for silence
 * @param volume                  playback volume
 * @param pitch                   playback pitch
 * @param minimumIntervalMillis   minimum time between consecutive plays of this voice
 */
public record VoiceProfile(String id, Sound sound, float volume, float pitch, long minimumIntervalMillis) {
}