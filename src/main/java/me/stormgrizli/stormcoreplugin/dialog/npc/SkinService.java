package me.stormgrizli.stormcoreplugin.dialog.npc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Turns an {@link NpcSkin} source into a signed Minecraft texture.
 * <ul>
 *   <li>PLAYER — copies a real account's skin straight from Mojang (signed).</li>
 *   <li>URL / FILE — a custom PNG (your own drawn skin). The client only shows textures hosted by
 *       Mojang, so the image is uploaded through MineSkin, which returns a signed texture. The PNG
 *       is downloaded/validated here first (64x64 or 64x32), and results are cached by image hash
 *       in {@code skins-cache.yml}, so the same picture is only ever uploaded once.</li>
 *   <li>PACK — no network at all; the texture comes from the server resource pack (handled by NpcManager).</li>
 * </ul>
 * All network work happens on a private 2-thread pool; callers get a future and must hop back to
 * the main thread before touching entities.
 */
public final class SkinService {

    public record Texture(String value, String signature) {
    }

    /** Thrown with a message that is safe and useful to show to the admin in chat. */
    public static final class SkinException extends RuntimeException {
        public SkinException(final String message) {
            super(message);
        }
    }

    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final Pattern FILE_NAME = Pattern.compile("[A-Za-z0-9_.\\-]{1,64}\\.png");
    private static final String MINESKIN = "https://api.mineskin.org";
    private static final int MAX_IMAGE_BYTES = 1024 * 1024;
    private static final int MAX_REDIRECTS = 3;
    private static final Duration POLL_INTERVAL = Duration.ofSeconds(2);
    private static final Duration POLL_TIMEOUT = Duration.ofSeconds(90);

    private final JavaPlugin plugin;
    private final File skinsDirectory;
    private final File cacheFile;
    private final Map<String, Texture> cache = new ConcurrentHashMap<>();
    private final ExecutorService executor;
    private final HttpClient http;

    public SkinService(final JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
        this.skinsDirectory = new File(plugin.getDataFolder(), "skins");
        this.cacheFile = new File(plugin.getDataFolder(), "skins-cache.yml");
        this.executor = Executors.newFixedThreadPool(2, runnable -> {
            final Thread thread = new Thread(runnable, "StormCore-Skins");
            thread.setDaemon(true);
            return thread;
        });
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .executor(executor)
                .build();
        if (!skinsDirectory.exists()) {
            skinsDirectory.mkdirs();
        }
        loadCache();
    }

    public File getSkinsDirectory() {
        return skinsDirectory;
    }

    /** Resolves the skin asynchronously. PACK skins complete immediately with null (nothing to fetch). */
    public CompletableFuture<Texture> resolve(final NpcSkin skin) {
        if (skin.kind() == NpcSkin.Kind.PACK) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.supplyAsync(() -> switch (skin.kind()) {
            case PLAYER -> fetchPlayer(skin.source());
            case URL -> generate(download(skin.source()), skin.slim());
            case FILE -> generate(readLocalFile(skin.source()), skin.slim());
            case PACK -> null;
        }, executor);
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    // ------------------------------------------------------------------ input validation (called on main thread too)

    public static void validateSource(final NpcSkin.Kind kind, final String source) {
        switch (kind) {
            case PLAYER -> {
                if (!USERNAME.matcher(source).matches()) {
                    throw new SkinException("Not a valid Minecraft username: " + source);
                }
            }
            case URL -> {
                final URI uri = parseHttpUri(source);
                if (uri.getHost() == null) {
                    throw new SkinException("URL has no host.");
                }
            }
            case FILE -> {
                if (!FILE_NAME.matcher(source).matches()) {
                    throw new SkinException("File name must look like my_skin.png (letters, digits, _ . -), placed in plugins/StormCorePlugin/skins/");
                }
            }
            case PACK -> {
                if (!source.matches("([a-z0-9_.\\-]+:)?[a-z0-9_./\\-]+")) {
                    throw new SkinException("Resource key must look like namespace:path, e.g. story:entity/npc/hero");
                }
            }
        }
    }

    private static URI parseHttpUri(final String raw) {
        final URI uri;
        try {
            uri = URI.create(raw.trim());
        } catch (final IllegalArgumentException e) {
            throw new SkinException("Invalid URL: " + raw);
        }
        final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !scheme.equals("http")) {
            throw new SkinException("Only http(s) links are supported.");
        }
        return uri;
    }

    // ------------------------------------------------------------------ PLAYER

    private Texture fetchPlayer(final String username) {
        validateSource(NpcSkin.Kind.PLAYER, username);
        final String cacheKey = "player:" + username.toLowerCase(Locale.ROOT);
        final JsonObject profile = getJson("https://api.mojang.com/users/profiles/minecraft/" + username, false);
        if (profile == null || !profile.has("id")) {
            throw new SkinException("No Minecraft account named '" + username + "'.");
        }
        final String id = profile.get("id").getAsString();
        final JsonObject session = getJson("https://sessionserver.mojang.com/session/minecraft/profile/" + id + "?unsigned=false", false);
        if (session == null || !session.has("properties")) {
            throw new SkinException("Mojang returned no skin for '" + username + "'.");
        }
        for (final JsonElement element : session.getAsJsonArray("properties")) {
            final JsonObject property = element.getAsJsonObject();
            if ("textures".equals(property.get("name").getAsString())) {
                final Texture texture = new Texture(property.get("value").getAsString(),
                        property.has("signature") ? property.get("signature").getAsString() : null);
                cache.put(cacheKey, texture);
                return texture;
            }
        }
        throw new SkinException("Mojang returned no skin for '" + username + "'.");
    }

    // ------------------------------------------------------------------ URL / FILE

    private byte[] readLocalFile(final String name) {
        validateSource(NpcSkin.Kind.FILE, name);
        final File file = new File(skinsDirectory, name);
        try {
            // Defense in depth: the regex already forbids separators, but never read outside skins/.
            if (!file.getCanonicalFile().toPath().startsWith(skinsDirectory.getCanonicalFile().toPath())) {
                throw new SkinException("File must be inside the skins folder.");
            }
            if (!file.isFile()) {
                throw new SkinException("File not found: plugins/" + plugin.getName() + "/skins/" + name);
            }
            if (file.length() > MAX_IMAGE_BYTES) {
                throw new SkinException("Skin file is larger than 1 MB.");
            }
            return Files.readAllBytes(file.toPath());
        } catch (final IOException e) {
            throw new SkinException("Could not read " + name + ": " + e.getMessage());
        }
    }

    /**
     * Downloads the image ourselves (instead of letting MineSkin fetch it) so it can be validated
     * and hashed, and so redirects/hosts can be checked: links pointing at the server's own
     * machine or private network are refused.
     */
    private byte[] download(final String url) {
        URI uri = parseHttpUri(url);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            assertPublicHost(uri);
            final HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(15))
                    .header("User-Agent", userAgent())
                    .GET().build();
            final HttpResponse<InputStream> response;
            try {
                response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            } catch (final IOException e) {
                throw new SkinException("Download failed: " + e.getMessage());
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new SkinException("Download interrupted.");
            }
            final int status = response.statusCode();
            if (status >= 300 && status < 400) {
                closeQuietly(response.body());
                final String location = response.headers().firstValue("Location")
                        .orElseThrow(() -> new SkinException("Redirect without a target."));
                uri = uri.resolve(location);
                parseHttpUri(uri.toString());
                continue;
            }
            if (status != 200) {
                closeQuietly(response.body());
                throw new SkinException("Download failed: HTTP " + status);
            }
            try (InputStream in = response.body()) {
                final byte[] data = in.readNBytes(MAX_IMAGE_BYTES + 1);
                if (data.length > MAX_IMAGE_BYTES) {
                    throw new SkinException("Image is larger than 1 MB.");
                }
                return data;
            } catch (final IOException e) {
                throw new SkinException("Download failed: " + e.getMessage());
            }
        }
        throw new SkinException("Too many redirects.");
    }

    private static void assertPublicHost(final URI uri) {
        try {
            for (final InetAddress address : InetAddress.getAllByName(uri.getHost())) {
                if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isSiteLocalAddress()
                        || address.isLinkLocalAddress() || address.isMulticastAddress()
                        || isUniqueLocalV6(address)) {
                    throw new SkinException("Links to local/private network addresses are not allowed.");
                }
            }
        } catch (final java.net.UnknownHostException e) {
            throw new SkinException("Unknown host: " + uri.getHost());
        }
    }

    private static boolean isUniqueLocalV6(final InetAddress address) {
        final byte[] raw = address.getAddress();
        return raw.length == 16 && (raw[0] & 0xFE) == 0xFC;
    }

    private static void validateSkinImage(final byte[] data) {
        final BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(data));
        } catch (final IOException e) {
            throw new SkinException("Not a readable image.");
        }
        if (image == null) {
            throw new SkinException("Not a PNG image.");
        }
        if (image.getWidth() != 64 || (image.getHeight() != 64 && image.getHeight() != 32)) {
            throw new SkinException("A skin must be 64x64 (or legacy 64x32), got " + image.getWidth() + "x" + image.getHeight() + ".");
        }
    }

    private Texture generate(final byte[] png, final boolean slim) {
        validateSkinImage(png);
        final String cacheKey = "sha256:" + sha256(png) + (slim ? ":slim" : ":classic");
        final Texture cached = cache.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        final String boundary = "----StormCore" + UUID.randomUUID().toString().replace("-", "");
        final byte[] body = multipart(boundary, Map.of("variant", slim ? "slim" : "classic", "name", "stormcore-npc"), png);
        final HttpRequest.Builder submit = mineskinRequest("/v2/queue")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        JsonObject response = sendMineskin(submit.build());

        Texture texture = extractTexture(response);
        final long deadline = System.nanoTime() + POLL_TIMEOUT.toNanos();
        while (texture == null) {
            final JsonObject job = response.has("job") && response.get("job").isJsonObject() ? response.getAsJsonObject("job") : null;
            if (job == null || !job.has("id")) {
                throw new SkinException("MineSkin returned an unexpected response.");
            }
            final String status = job.has("status") ? job.get("status").getAsString() : "unknown";
            if (status.equals("failed")) {
                throw new SkinException("MineSkin could not generate the skin: " + errorMessage(response));
            }
            if (status.equals("completed") && job.has("result") && !job.get("result").isJsonNull()) {
                texture = extractTexture(sendMineskin(mineskinRequest("/v2/skins/" + job.get("result").getAsString()).GET().build()));
                if (texture == null) {
                    throw new SkinException("MineSkin finished but returned no texture.");
                }
                break;
            }
            if (System.nanoTime() > deadline) {
                throw new SkinException("MineSkin took too long — try again in a minute.");
            }
            sleep(POLL_INTERVAL);
            response = sendMineskin(mineskinRequest("/v2/queue/" + job.get("id").getAsString()).GET().build());
            texture = extractTexture(response);
        }

        cache.put(cacheKey, texture);
        saveCache();
        return texture;
    }

    private static Texture extractTexture(final JsonObject root) {
        final JsonObject skin = root.has("skin") && root.get("skin").isJsonObject() ? root.getAsJsonObject("skin") : root;
        if (!skin.has("texture") || !skin.get("texture").isJsonObject()) {
            return null;
        }
        final JsonObject texture = skin.getAsJsonObject("texture");
        final JsonObject data = texture.has("data") && texture.get("data").isJsonObject() ? texture.getAsJsonObject("data") : texture;
        if (!data.has("value") || data.get("value").isJsonNull()) {
            return null;
        }
        return new Texture(data.get("value").getAsString(),
                data.has("signature") && !data.get("signature").isJsonNull() ? data.get("signature").getAsString() : null);
    }

    private HttpRequest.Builder mineskinRequest(final String path) {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(MINESKIN + path))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", userAgent())
                .header("Accept", "application/json");
        final String key = plugin.getConfig().getString("skins.mineskin-api-key", "");
        if (key != null && !key.isBlank()) {
            builder.header("Authorization", "Bearer " + key.trim());
        }
        return builder;
    }

    private JsonObject sendMineskin(final HttpRequest request) {
        final HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (final IOException e) {
            throw new SkinException("Could not reach MineSkin: " + e.getMessage());
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SkinException("Interrupted.");
        }
        final JsonObject json = parseObject(response.body());
        if (response.statusCode() == 429) {
            throw new SkinException("MineSkin rate limit reached — wait a minute (an API key in config.yml raises the limit).");
        }
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            throw new SkinException("MineSkin rejected the API key (skins.mineskin-api-key in config.yml).");
        }
        if (response.statusCode() >= 400) {
            throw new SkinException("MineSkin error (HTTP " + response.statusCode() + "): " + errorMessage(json));
        }
        return json;
    }

    private static String errorMessage(final JsonObject json) {
        if (json.has("errors") && json.get("errors").isJsonArray()) {
            final JsonArray errors = json.getAsJsonArray("errors");
            if (!errors.isEmpty() && errors.get(0).isJsonObject() && errors.get(0).getAsJsonObject().has("message")) {
                return errors.get(0).getAsJsonObject().get("message").getAsString();
            }
        }
        if (json.has("error")) {
            return json.get("error").toString();
        }
        return "unknown error";
    }

    private JsonObject getJson(final String url, final boolean required) {
        final HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", userAgent())
                .GET().build();
        try {
            final HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 204 || response.statusCode() == 404) {
                return null;
            }
            if (response.statusCode() == 429) {
                throw new SkinException("Mojang rate limit reached — try again in a minute.");
            }
            if (response.statusCode() != 200) {
                if (required) {
                    throw new SkinException("HTTP " + response.statusCode() + " from " + URI.create(url).getHost());
                }
                return null;
            }
            return parseObject(response.body());
        } catch (final IOException e) {
            throw new SkinException("Network error: " + e.getMessage());
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SkinException("Interrupted.");
        }
    }

    private static JsonObject parseObject(final String body) {
        try {
            final JsonElement element = JsonParser.parseString(body == null || body.isBlank() ? "{}" : body);
            return element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
        } catch (final RuntimeException e) {
            return new JsonObject();
        }
    }

    private static byte[] multipart(final String boundary, final Map<String, String> fields, final byte[] file) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream(file.length + 512);
        for (final Map.Entry<String, String> field : fields.entrySet()) {
            write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field.getKey() + "\"\r\n\r\n"
                    + field.getValue() + "\r\n");
        }
        write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n");
        out.writeBytes(file);
        write(out, "\r\n--" + boundary + "--\r\n");
        return out.toByteArray();
    }

    private static void write(final ByteArrayOutputStream out, final String text) {
        out.writeBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    private String userAgent() {
        return "StormCorePlugin/" + plugin.getPluginMeta().getVersion();
    }

    private static String sha256(final byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void sleep(final Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SkinException("Interrupted.");
        }
    }

    private static void closeQuietly(final InputStream in) {
        try {
            in.close();
        } catch (final IOException ignored) {
            // nothing useful to do
        }
    }

    // ------------------------------------------------------------------ cache

    private void loadCache() {
        if (!cacheFile.exists()) {
            return;
        }
        final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(cacheFile);
        for (final String key : yaml.getKeys(false)) {
            final String value = yaml.getString(key + ".value");
            if (value != null) {
                cache.put(key.replace('_', ':'), new Texture(value, yaml.getString(key + ".signature")));
            }
        }
    }

    private synchronized void saveCache() {
        final YamlConfiguration yaml = new YamlConfiguration();
        for (final Map.Entry<String, Texture> entry : cache.entrySet()) {
            if (!entry.getKey().startsWith("sha256:")) {
                continue; // player skins change over time — only image uploads are cached on disk
            }
            final String key = entry.getKey().replace(':', '_');
            yaml.set(key + ".value", entry.getValue().value());
            yaml.set(key + ".signature", entry.getValue().signature());
        }
        try {
            yaml.save(cacheFile);
        } catch (final IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not save skins-cache.yml", e);
        }
    }
}
