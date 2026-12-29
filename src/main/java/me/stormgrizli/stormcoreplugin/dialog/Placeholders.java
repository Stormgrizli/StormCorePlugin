package me.stormgrizli.stormcoreplugin.dialog;

import me.stormgrizli.stormcoreplugin.dialog.npc.NpcData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves {@code %placeholder%} tokens in dialog text and commands.
 * <p>
 * Built-ins: {@code %player%}, {@code %player_uuid%}, {@code %player_displayname%},
 * {@code %npc%}, {@code %npc_id%}, {@code %world%}. Anything else is passed to
 * PlaceholderAPI if it is installed (looked up reflectively — no hard dependency),
 * otherwise left untouched.
 */
public final class Placeholders {

    private static final Pattern TOKEN = Pattern.compile("%[A-Za-z0-9_.:\\-]+%");
    /** Characters allowed in a placeholder value that ends up inside a console command. */
    private static final Pattern CONSOLE_UNSAFE = Pattern.compile("[^\\p{L}\\p{N}_.\\-]");

    private static volatile Method papiSetPlaceholders;
    private static volatile boolean papiResolved;

    private Placeholders() {
    }

    public static String apply(final String text, final Player player, final NpcData npc) {
        return apply(text, player, name(npc), id(npc), UnaryOperator.identity());
    }

    /** Same as {@link #apply(String, Player, NpcData)} but every substituted value is stripped to letters, digits, '_', '.', '-'. */
    public static String applyForConsole(final String text, final Player player, final NpcData npc) {
        return applyForConsole(text, player, name(npc), id(npc));
    }

    public static String applyForConsole(final String text, final Player player, final String npcName, final String npcId) {
        return apply(text, player, npcName, npcId, value -> CONSOLE_UNSAFE.matcher(value).replaceAll(""));
    }

    public static Component apply(final Component component, final Player player, final NpcData npc) {
        return apply(component, player, name(npc), id(npc));
    }

    public static Component apply(final Component component, final Player player, final String npcName, final String npcId) {
        return component.replaceText(TextReplacementConfig.builder()
                .match(TOKEN)
                .replacement((match, builder) -> builder.content(resolve(match.group(), player, npcName, npcId)))
                .build());
    }

    private static String name(final NpcData npc) {
        return npc == null ? null : npc.displayNamePlain();
    }

    private static String id(final NpcData npc) {
        return npc == null ? null : npc.internalId();
    }

    /**
     * For NPCs that aren't StormCore's own.
     *
     * @param escape applied to every inserted value, not to the text around it
     */
    public static String apply(final String text, final Player player, final String npcName, final String npcId,
                               final UnaryOperator<String> escape) {
        if (text.indexOf('%') < 0) {
            return text;
        }
        final Matcher matcher = TOKEN.matcher(text);
        final StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(out, Matcher.quoteReplacement(escape.apply(resolve(matcher.group(), player, npcName, npcId))));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static String resolve(final String token, final Player player, final String npcName, final String npcId) {
        final String key = token.substring(1, token.length() - 1).toLowerCase();
        return switch (key) {
            case "player", "player_name" -> player == null ? token : player.getName();
            case "player_uuid" -> player == null ? token : player.getUniqueId().toString();
            case "player_displayname" -> player == null ? token : PlainTextComponentSerializer.plainText().serialize(player.displayName());
            case "npc" -> npcName == null ? token : npcName;
            case "npc_id" -> npcId == null ? token : npcId;
            case "world" -> player == null ? token : player.getWorld().getName();
            default -> papi(token, player);
        };
    }

    private static String papi(final String token, final Player player) {
        if (player == null) {
            return token;
        }
        final Method method = papiMethod();
        if (method == null) {
            return token;
        }
        try {
            return String.valueOf(method.invoke(null, player, token));
        } catch (final ReflectiveOperationException | RuntimeException e) {
            return token;
        }
    }

    private static Method papiMethod() {
        if (!papiResolved) {
            synchronized (Placeholders.class) {
                if (!papiResolved) {
                    try {
                        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
                            final Class<?> api = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
                            papiSetPlaceholders = api.getMethod("setPlaceholders", org.bukkit.OfflinePlayer.class, String.class);
                        }
                    } catch (final ReflectiveOperationException ignored) {
                        papiSetPlaceholders = null;
                    }
                    papiResolved = true;
                }
            }
        }
        return papiSetPlaceholders;
    }

    /** Forget the cached PlaceholderAPI lookup (used by /storm reload). */
    public static void resetHooks() {
        papiResolved = false;
        papiSetPlaceholders = null;
    }
}
