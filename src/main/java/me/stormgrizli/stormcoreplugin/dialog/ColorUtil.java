package me.stormgrizli.stormcoreplugin.dialog;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Central place for turning raw config/user-supplied color strings into
 * Adventure types.
 * <p>
 * Config authors mix MiniMessage tags, legacy {@code &} codes and plain hex
 * strings depending on habit, so this class exists to normalize all three
 * paths into one behavior instead of every call site guessing the format
 * itself.
 */
public final class ColorUtil {

    private static final Pattern HEX_PATTERN = Pattern.compile("^#[0-9a-fA-F]{6}$");
    private static final LegacyComponentSerializer LEGACY_SERIALIZER =
            LegacyComponentSerializer.builder().hexColors().character('&').build();
    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();

    private ColorUtil() {
    }

    /**
     * Converts raw text into an Adventure {@link Component}.
     * <p>
     * MiniMessage is used when the text contains tag-like markup, otherwise
     * it falls back to legacy {@code &} code parsing, so both formats work
     * without callers having to declare which one they're using.
     *
     * @param text the raw text to colorize, must not be null
     * @return the resulting component
     */
    public static Component colorize(final String text) {
        Objects.requireNonNull(text, "text must not be null");

        if (text.indexOf('<') >= 0 && text.indexOf('>') > text.indexOf('<')) {
            return MINI_MESSAGE.deserialize(text);
        }

        return LEGACY_SERIALIZER.deserialize(text);
    }

    /**
     * Parses a single color string into a {@link TextColor}.
     * <p>
     * Accepts either a {@code #RRGGBB} hex string or a named legacy color
     * (e.g. {@code "red"}, {@code "dark_green"}), covering how colors show
     * up as individual config values (as opposed to inline in dialog text,
     * which goes through {@link #colorize(String)} instead).
     *
     * @param input the raw color string, must not be null
     * @return the parsed text color
     * @throws IllegalArgumentException if the input matches neither format
     */
    public static TextColor parseColor(final String input) {
        Objects.requireNonNull(input, "input must not be null");

        final String trimmed = input.trim();

        if (HEX_PATTERN.matcher(trimmed).matches()) {
            return TextColor.fromHexString(trimmed);
        }

        final NamedTextColor named = NamedTextColor.NAMES.value(trimmed.toLowerCase());
        if (named != null) {
            return named;
        }

        throw new IllegalArgumentException("Invalid color: " + trimmed);
    }
}