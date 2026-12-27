package me.stormgrizli.stormcoreplugin.dialog.npc;

/** Parses "player Notch", "url https://... slim", "file hero.png", "pack story:npc/hero", "none". */
public final class NpcSkinParser {

    private NpcSkinParser() {
    }

    /**
     * @return the parsed skin, or null for "none"/"default"
     * @throws IllegalArgumentException (with a chat-friendly message) on bad input
     */
    public static NpcSkin parse(final String input) {
        final String[] parts = input.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) {
            throw new IllegalArgumentException("Type e.g. 'player Notch' or 'url https://... slim'.");
        }
        if (parts[0].equalsIgnoreCase("none") || parts[0].equalsIgnoreCase("default") || parts[0].equalsIgnoreCase("reset")) {
            return null;
        }
        if (parts.length < 2) {
            throw new IllegalArgumentException("Missing value after '" + parts[0] + "'.");
        }
        final NpcSkin.Kind kind;
        try {
            kind = NpcSkin.Kind.parse(parts[0]);
        } catch (final IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown skin source '" + parts[0] + "' — use player, url, file, pack or none.");
        }
        final boolean slim = parts.length >= 3 && (parts[2].equalsIgnoreCase("slim") || parts[2].equalsIgnoreCase("alex"));
        final String source = kind == NpcSkin.Kind.PACK ? parts[1].toLowerCase() : parts[1];
        try {
            SkinService.validateSource(kind, source);
        } catch (final SkinService.SkinException e) {
            throw new IllegalArgumentException(e.getMessage());
        }
        return new NpcSkin(kind, source, slim, null, null);
    }
}
