package dev.chatfilter.chattag.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import dev.chatfilter.chattag.core.FilterBook;
import dev.chatfilter.chattag.core.ServerChatFormat;
import dev.chatfilter.chattag.core.ServerChatFormat.AutoGgSettings;
import dev.chatfilter.chattag.core.Settings;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

public final class ClientConfigStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int MAX_BYTES = 1024 * 1024;
    private static final int LEGACY_VERSION = 1;
    private static final int WORD_LIST_VERSION = 2;
    private static final int SERVER_FORMAT_VERSION = 3;
    private static final int NAME_MATCH_VERSION = 4;
    private static final int LOOSE_SELF_VERSION = 5;
    private static final int AUTO_LAYOUT_VERSION = 6;
    private static final int SELF_DISPLAY_VERSION = 7;
    private static final int VERSION = 8;
    private final Path path;
    private volatile Settings settings = Settings.defaults();
    private byte[] baseline;
    private volatile Exception loadError;

    public ClientConfigStore(Path path) {
        this.path = path;
        try {
            baseline = read();
            if (baseline != null) settings = decode(baseline);
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException e) {
            loadError = e;
        }
    }

    public Settings settings() { return settings; }
    public Exception loadError() { return loadError; }

    public synchronized void save(Settings next) throws IOException {
        if (loadError != null) throw new IOException("Existing configuration was unreadable", loadError);
        Files.createDirectories(path.toAbsolutePath().getParent());
        Path temp = Files.createTempFile(path.toAbsolutePath().getParent(), "chatfilter_chattag-", ".tmp");
        try {
            var formats = next.serverFormats().stream().map(FormatData::new).toList();
            int version = formats.stream().anyMatch(f -> f.autoGg() != null) ? VERSION : SELF_DISPLAY_VERSION;
            byte[] bytes = (GSON.toJson(new FileData(version, next.rules(), next.tags(), formats)) + "\n")
                    .getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_BYTES) throw new IOException("Configuration exceeds size limit");
            Files.write(temp, bytes);
            if (!Arrays.equals(read(), baseline)) throw new IOException("Configuration changed on disk; restart before saving");
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            baseline = bytes;
            settings = next;
            ChatPresenter.clearInspectionAfterSave();
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private byte[] read() throws IOException {
        try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = in.readNBytes(MAX_BYTES + 1);
            if (data.length > MAX_BYTES) throw new IOException("Configuration exceeds size limit");
            return data;
        } catch (NoSuchFileException ignored) {
            return null;
        }
    }

    private static Settings decode(byte[] bytes) throws IOException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        try (var reader = new JsonReader(new StringReader(text))) {
            JsonElement data = readValue(reader, 0, Settings.MAX_RULES);
            JsonElement version = data.isJsonObject() ? data.getAsJsonObject().get("version") : null;
            boolean legacy = new JsonPrimitive(LEGACY_VERSION).equals(version);
            boolean current = new JsonPrimitive(VERSION).equals(version);
            boolean hasSelfDisplay = current || new JsonPrimitive(SELF_DISPLAY_VERSION).equals(version);
            boolean hasAutoLayout = hasSelfDisplay || new JsonPrimitive(AUTO_LAYOUT_VERSION).equals(version);
            boolean v5 = new JsonPrimitive(LOOSE_SELF_VERSION).equals(version);
            boolean hasNameMatches = hasAutoLayout || v5 || new JsonPrimitive(NAME_MATCH_VERSION).equals(version);
            boolean hasServerFormats = hasNameMatches || new JsonPrimitive(SERVER_FORMAT_VERSION).equals(version);
            if (reader.peek() != JsonToken.END_DOCUMENT
                    || (!legacy && !hasServerFormats && !new JsonPrimitive(WORD_LIST_VERSION).equals(version))) {
                throw new IOException("Unsupported configuration version or trailing data");
            }
            JsonObject root = hasServerFormats ? fields(data, "version", "rules", "tags", "serverFormats")
                    : fields(data, "version", "rules", "tags");
            if (!root.get("rules").isJsonArray() || !root.get("tags").isJsonArray()
                    || (hasServerFormats && !root.get("serverFormats").isJsonArray())) {
                throw new IOException("Expected rules, tags and (since v3) serverFormats arrays");
            }
            var rules = new ArrayList<Settings.Rule>();
            for (JsonElement element : root.getAsJsonArray("rules")) {
                JsonObject r = fields(element, "enabled", "match", "pattern", "action", "replacement");
                JsonElement enabled = r.get("enabled");
                if (!enabled.isJsonPrimitive() || !enabled.getAsJsonPrimitive().isBoolean()) {
                    throw new IOException("enabled must be boolean");
                }
                rules.add(new Settings.Rule(enabled.getAsBoolean(), Settings.Match.valueOf(text(r, "match")),
                        text(r, "pattern"), Settings.Action.valueOf(text(r, "action")), text(r, "replacement")));
            }
            var tags = new ArrayList<Settings.Tag>();
            for (JsonElement element : root.getAsJsonArray("tags")) {
                JsonObject t = hasNameMatches ? fields(element, "account", "prefix", "suffix", "nameColor")
                        : fields(element, "account", "prefix", "suffix");
                tags.add(new Settings.Tag(text(t, "account"), text(t, "prefix"), text(t, "suffix"),
                        hasNameMatches ? text(t, "nameColor") : ""));
            }
            var formats = new ArrayList<ServerChatFormat>();
            if (hasServerFormats) {
                for (JsonElement element : root.getAsJsonArray("serverFormats")) {
                    boolean hasLooseSelfAuthor = v5 && element.isJsonObject() && element.getAsJsonObject().has("looseSelfAuthor");
                    if (hasAutoLayout) {
                        boolean hasDisplayName = hasSelfDisplay && element.isJsonObject()
                                && element.getAsJsonObject().has("selfDisplayName");
                        boolean hasAutoGg = current && element.isJsonObject() && element.getAsJsonObject().has("autoGg");
                        var keys = new ArrayList<>(List.of("address", "template", "alias", "searchName", "matchedName",
                                "matchOwner", "looseSelfAuthor", "autoLayout", "autoLoginName"));
                        if (hasDisplayName) keys.add("selfDisplayName");
                        if (hasAutoGg) keys.add("autoGg");
                        JsonObject f = fields(element, keys.toArray(String[]::new));
                        String owner = text(f, "matchOwner");
                        java.util.UUID id = owner.isEmpty() ? null : java.util.UUID.fromString(owner);
                        if (id != null && !id.toString().equalsIgnoreCase(owner)) throw new IOException("Invalid match owner");
                        formats.add(new ServerChatFormat(text(f, "address"), text(f, "template"), text(f, "alias"),
                                text(f, "searchName"), text(f, "matchedName"), id, bool(f, "looseSelfAuthor"),
                                bool(f, "autoLayout"), text(f, "autoLoginName"),
                                hasDisplayName ? text(f, "selfDisplayName") : null,
                                hasAutoGg ? autoGg(f.get("autoGg")) : AutoGgSettings.DEFAULTS));
                    } else if (hasNameMatches && element.isJsonObject() && element.getAsJsonObject().size() != 3) {
                        JsonObject f = hasLooseSelfAuthor
                                ? fields(element, "address", "template", "alias", "searchName", "matchedName", "matchOwner", "looseSelfAuthor")
                                : fields(element, "address", "template", "alias", "searchName", "matchedName", "matchOwner");
                        String owner = text(f, "matchOwner");
                        java.util.UUID id = owner.isEmpty() ? null : java.util.UUID.fromString(owner);
                        if (id != null && !id.toString().equalsIgnoreCase(owner)) throw new IOException("Invalid match owner");
                        formats.add(new ServerChatFormat(text(f, "address"), text(f, "template"), text(f, "alias"),
                                text(f, "searchName"), text(f, "matchedName"), id,
                                hasLooseSelfAuthor && bool(f, "looseSelfAuthor")));
                    } else {
                        // v3 and intermediate v4 three-field layouts; absent v5 flags also stay strict.
                        JsonObject f = fields(element, "address", "template", "alias");
                        formats.add(new ServerChatFormat(text(f, "address"), text(f, "template"), text(f, "alias")));
                    }
                }
            }
            // Only v1 backfills word-list defaults; v1/v2 have no enabled server formats.
            // Migration is persisted only by the normal explicit save.
            return new Settings(legacy ? FilterBook.merge(rules, FilterBook.bundledRules()) : rules, tags, formats);
        }
    }

    private static JsonElement readValue(JsonReader reader, int depth, int maxEntries) throws IOException {
        if (depth > 4) throw new IOException("Unexpected configuration nesting");
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                var object = new JsonObject();
                reader.beginObject();
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    if (object.has(key) || object.size() >= 11) throw new IOException("Unexpected configuration key: " + key);
                    int limit = depth == 0 ? switch (key) {
                        case "tags" -> Settings.MAX_TAGS;
                        case "serverFormats" -> Settings.MAX_SERVER_FORMATS;
                        default -> maxEntries;
                    } : maxEntries;
                    object.add(key, readValue(reader, depth + 1, limit));
                }
                reader.endObject();
                yield object;
            }
            case BEGIN_ARRAY -> {
                var array = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) {
                    if (array.size() >= maxEntries) throw new IOException("Too many entries");
                    array.add(readValue(reader, depth + 1, maxEntries));
                }
                reader.endArray();
                yield array;
            }
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case STRING -> new JsonPrimitive(reader.nextString());
            case NUMBER -> {
                String number = reader.nextString();
                if ((depth == 1 && number.matches("[1-8]"))
                        || (depth == 4 && number.matches("0|[1-9][0-9]?"))) {
                    yield new JsonPrimitive(Integer.parseInt(number));
                }
                throw new IOException("Unexpected configuration number");
            }
            default -> throw new IOException("Unexpected configuration value");
        };
    }

    private static JsonObject fields(JsonElement element, String... keys) throws IOException {
        if (!element.isJsonObject() || !element.getAsJsonObject().keySet().equals(Set.of(keys))) {
            throw new IOException("Invalid configuration fields");
        }
        return element.getAsJsonObject();
    }

    private static String text(JsonObject object, String key) throws IOException {
        if (!object.get(key).isJsonPrimitive() || !object.getAsJsonPrimitive(key).isString()) {
            throw new IOException("Expected string: " + key);
        }
        return object.get(key).getAsString();
    }

    private static AutoGgSettings autoGg(JsonElement element) throws IOException {
        JsonObject settings = fields(element, "enabled", "triggerLine", "delaySeconds");
        JsonElement delay = settings.get("delaySeconds");
        if (!delay.isJsonPrimitive() || !delay.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Expected integer: delaySeconds");
        }
        return new AutoGgSettings(bool(settings, "enabled"), text(settings, "triggerLine"), delay.getAsInt());
    }

    private static boolean bool(JsonObject object, String key) throws IOException {
        if (!object.get(key).isJsonPrimitive() || !object.getAsJsonPrimitive(key).isBoolean()) {
            throw new IOException("Expected boolean: " + key);
        }
        return object.get(key).getAsBoolean();
    }

    private record FileData(int version, java.util.List<Settings.Rule> rules, java.util.List<Settings.Tag> tags,
                            java.util.List<FormatData> serverFormats) {}
    private record FormatData(String address, String template, String alias, String searchName,
                              String matchedName, String matchOwner, boolean looseSelfAuthor, boolean autoLayout,
                              String autoLoginName, String selfDisplayName, AutoGgSettings autoGg) {
        FormatData(ServerChatFormat f) {
            // Gson omits null fields by default; explicit empty strings must remain present.
            this(f.address(), f.template(), f.alias(), f.searchName(), f.matchedName(),
                    f.matchOwner() == null ? "" : f.matchOwner().toString(), f.looseSelfAuthor(), f.autoLayout(),
                    f.autoLoginName(), f.selfDisplayName(),
                    AutoGgSettings.DEFAULTS.equals(f.autoGg()) ? null : f.autoGg());
        }
    }
}
