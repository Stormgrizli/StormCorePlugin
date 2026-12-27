package me.stormgrizli.stormcoreplugin.lang;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * UI language. The plugin's texts are written in English; {@link #t} maps them to the
 * chosen language using {@code lang/<code>.json} (English text → translation).
 * Keys may contain {0}, {1}... placeholders, so texts built with concatenation are
 * translated too ("Point #{0} added to '{1}'."), and the inserted values are themselves
 * translated when they match an entry. Missing entries simply stay English.
 * <p>
 * {@link #untranslate} does the reverse, for the older menus that route clicks by the
 * button's text. An optional {@code plugins/StormCorePlugin/lang/<code>.json} overrides entries.
 */
public final class Lang {

    public static final List<String> LANGUAGES = List.of("en", "ru");

    private record Template(Pattern pattern, String target, int groups, int literal) {
    }

    private static volatile String language = "en";
    private static volatile Map<String, String> exact = Map.of();
    private static volatile Map<String, String> reverseExact = Map.of();
    private static volatile List<Template> templates = List.of();
    private static volatile List<Template> reverseTemplates = List.of();
    private static final Map<String, String> cache = new ConcurrentHashMap<>();
    private static final Map<String, String> reverseCache = new ConcurrentHashMap<>();
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d)}");
    private static final int CACHE_LIMIT = 8192;

    private Lang() {
    }

    public static String language() {
        return language;
    }

    /** Reads config "language" and the matching dictionary. */
    public static void load(final JavaPlugin plugin) {
        String code = plugin.getConfig().getString("language", "en").toLowerCase(Locale.ROOT);
        if (!LANGUAGES.contains(code)) {
            plugin.getLogger().warning("Unknown language '" + code + "', using English. Available: " + LANGUAGES);
            code = "en";
        }
        final Map<String, String> entries = new HashMap<>();
        if (!code.equals("en")) {
            try (InputStream in = plugin.getResource("lang/" + code + ".json")) {
                if (in != null) {
                    read(new InputStreamReader(in, StandardCharsets.UTF_8), entries);
                }
            } catch (final Exception e) {
                plugin.getLogger().warning("Could not read built-in lang/" + code + ".json: " + e.getMessage());
            }
            final File override = new File(plugin.getDataFolder(), "lang/" + code + ".json");
            if (override.isFile()) {
                try (Reader reader = Files.newBufferedReader(override.toPath(), StandardCharsets.UTF_8)) {
                    read(reader, entries);
                } catch (final Exception e) {
                    plugin.getLogger().warning("Could not read " + override + ": " + e.getMessage());
                }
            }
        }
        warnAmbiguous(plugin, code, entries);
        install(code, entries);
    }

    /**
     * Older menus route clicks by translating the button text back to English, so two English
     * strings with the same translation make one of those buttons do nothing. Logs every such pair.
     */
    private static void warnAmbiguous(final JavaPlugin plugin, final String code, final Map<String, String> entries) {
        final Map<String, List<String>> byTarget = new TreeMap<>();
        entries.forEach((source, target) -> {
            if (!PLACEHOLDER.matcher(source).find()) {
                byTarget.computeIfAbsent(target, t -> new ArrayList<>()).add(source);
            }
        });
        byTarget.forEach((target, sources) -> {
            if (sources.size() > 1) {
                Collections.sort(sources);
                plugin.getLogger().warning("lang/" + code + ".json: \"" + target + "\" is the translation of " + sources
                        + " — a menu button with one of these names may stop reacting. Give each its own text.");
            }
        });
    }

    /** Activates a language from an already-read dictionary (English text → translation). */
    public static void install(final String code, final Map<String, String> entries) {
        final Map<String, String> plain = new HashMap<>();
        final Map<String, String> reversePlain = new HashMap<>();
        final List<Template> forward = new ArrayList<>();
        final List<Template> backward = new ArrayList<>();
        entries.forEach((source, target) -> {
            if (PLACEHOLDER.matcher(source).find()) {
                forward.add(compile(source, target));
                backward.add(compile(target, source));
            } else {
                plain.put(source, target);
                reversePlain.putIfAbsent(target, source);
            }
        });
        // Most specific (most literal text) first, so "Walk {0}: {1} +{2} lines" wins over "Walk {0}: {1}".
        final Comparator<Template> specific = Comparator.comparingInt(Template::literal).reversed();
        forward.sort(specific);
        backward.sort(specific);
        exact = plain;
        reverseExact = reversePlain;
        templates = forward;
        reverseTemplates = backward;
        cache.clear();
        reverseCache.clear();
        language = code;
    }

    private static void read(final Reader reader, final Map<String, String> into) {
        final JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
        json.entrySet().forEach(e -> {
            if (!e.getKey().startsWith("//") && e.getValue().isJsonPrimitive()) {
                into.put(e.getKey(), e.getValue().getAsString());
            }
        });
    }

    private static Template compile(final String source, final String target) {
        final StringBuilder regex = new StringBuilder("^");
        final Matcher m = PLACEHOLDER.matcher(source);
        int last = 0;
        int groups = 0;
        final List<Integer> order = new ArrayList<>();
        while (m.find()) {
            regex.append(Pattern.quote(source.substring(last, m.start()))).append("(.+?)");
            order.add(Integer.parseInt(m.group(1)));
            last = m.end();
            groups++;
        }
        regex.append(Pattern.quote(source.substring(last))).append("$");
        // Rewrite the target's {n} (numbered as in the source) to the capture group positions.
        final StringBuilder rewritten = new StringBuilder();
        final Matcher t = PLACEHOLDER.matcher(target);
        while (t.find()) {
            final int group = order.indexOf(Integer.parseInt(t.group(1)));
            t.appendReplacement(rewritten, Matcher.quoteReplacement(group < 0 ? t.group() : "\u0000" + group + "\u0000"));
        }
        t.appendTail(rewritten);
        final int literal = PLACEHOLDER.matcher(source).replaceAll("").length();
        return new Template(Pattern.compile(regex.toString(), Pattern.DOTALL), rewritten.toString(), groups, literal);
    }

    /** English UI text → current language. */
    public static String t(final String english) {
        if (english == null || english.isEmpty() || language.equals("en")) {
            return english;
        }
        final String cached = cache.get(english);
        if (cached != null) {
            return cached;
        }
        final String result = translate(english, exact, templates, 0);
        if (cache.size() < CACHE_LIMIT) {
            cache.put(english, result);
        }
        return result;
    }

    /** Text shown on a button back to the English text the code compares against. */
    public static String untranslate(final String shown) {
        if (shown == null || shown.isEmpty() || language.equals("en")) {
            return shown;
        }
        final String cached = reverseCache.get(shown);
        if (cached != null) {
            return cached;
        }
        final String result = translate(shown, reverseExact, reverseTemplates, 0);
        if (reverseCache.size() < CACHE_LIMIT) {
            reverseCache.put(shown, result);
        }
        return result;
    }

    private static String translate(final String text, final Map<String, String> plain, final List<Template> patterns, final int depth) {
        final String direct = plain.get(text);
        if (direct != null) {
            return direct;
        }
        if (depth > 2) {
            return text;
        }
        for (final Template template : patterns) {
            final Matcher m = template.pattern().matcher(text);
            if (m.matches()) {
                String out = template.target();
                for (int g = 0; g < template.groups(); g++) {
                    out = out.replace("\u0000" + g + "\u0000", translate(m.group(g + 1), plain, patterns, depth + 1));
                }
                return out;
            }
        }
        return text;
    }

    public static Component text(final String english) {
        return Component.text(t(english));
    }

    public static Component text(final String english, final TextColor color) {
        return Component.text(t(english), color);
    }
}
