package me.stormgrizli.stormcoreplugin.dialog.npc;

import java.util.Locale;
import java.util.Objects;

/**
 * Where an NPC's skin comes from, plus the resolved, signed Mojang texture
 * (so restarts never need a network call).
 *
 * @param kind      PLAYER (copy a real account), URL / FILE (custom PNG, signed through MineSkin),
 *                  PACK (texture from the server resource pack, no upload needed)
 * @param source    username, URL, file name inside {@code skins/}, or resource key — depending on kind
 * @param slim      Alex-style (3px) arms
 * @param value     base64 "textures" property value, or null if not resolved yet / PACK
 * @param signature Mojang signature for {@code value}, or null
 */
public record NpcSkin(Kind kind, String source, boolean slim, String value, String signature) {

    public enum Kind {
        PLAYER, URL, FILE, PACK;

        public static Kind parse(final String raw) {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        }
    }

    public NpcSkin {
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(source, "source must not be null");
    }

    public boolean isResolved() {
        return kind == Kind.PACK || (value != null && !value.isBlank());
    }

    public NpcSkin withTexture(final String newValue, final String newSignature) {
        return new NpcSkin(kind, source, slim, newValue, newSignature);
    }

    public String describe() {
        return kind.name().toLowerCase(Locale.ROOT) + ": " + source + (slim ? " (slim)" : "");
    }
}
