package com.monindo.protocol.s7comm.cli.ui;

import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * What the page keeps from one start to the next, in one private file: the look, and the names of the last sites and CPUs. It never
 * holds a certificate, a key, a password, a user or a value. Only known keys with valid values go in, and come out. Thread-safe.
 */
final class Memory {

    /** The schema of the file. */
    static final String SCHEMA = "s7-ui-memory/1";
    /** The most sites and CPUs that it holds. */
    static final int RECENT = 8;
    /** The intervals of the live values that the page offers. */
    static final Set<String> INTERVALS = Set.of("500ms", "1s", "2s", "5s", "10s", "30s", "1m");
    private static final Set<String> THEMES = Set.of("light", "dark", "system");
    private static final Pattern SITE = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,63}");
    private static final Pattern PLACE = Pattern.compile("#/[A-Za-z0-9%/_.~:!'()*-]{0,300}");
    private static final Pattern HOST = Pattern.compile("[^\\p{Cntrl}\\s]{1,253}");
    private static final Map<String, Pattern> LINK = Map.of("port", Pattern.compile("[0-9]{1,5}"), "rack", Pattern.compile("[0-9]"),
            "slot", Pattern.compile("[0-9]{1,2}"), "type", Pattern.compile("pg|op|basic"),
            "tsaps", Pattern.compile("[0-9A-Fa-f.]{1,8},[0-9A-Fa-f.]{1,8}"));

    private final Path file;
    private final Clock clock;
    private final Consumer<String> trace;
    private final Map<String, Object> values = new LinkedHashMap<>();
    private boolean told;
    /** Whether the file was there and could not be read. */
    private boolean invalid;

    Memory(Path state, Clock clock, Consumer<String> trace) {
        this.file = state.resolve("ui.json");
        this.clock = clock;
        this.trace = trace;
        load();
        if (invalid) {
            trace.accept("ui: " + Text.oneLine(file.toString()) + " is not valid: it counts as empty");
        }
    }

    Path file() {
        return file;
    }

    private void load() {
        Map<String, Object> read = Map.of();
        if (Files.exists(file)) {
            try {
                read = JsonReader.readObject(SecureFiles.read(file, Limits.MAX_CONFIG_BYTES));
                if (!SCHEMA.equals(read.get("schema"))) {
                    throw new IOException("schema");
                }
            } catch (IOException | JsonException e) {
                invalid = true;
                read = Map.of();
            }
        }
        values.clear();
        for (String key : List.of("theme", "help", "live", "lastSite")) {
            if (valid(key, read.get(key))) {
                values.put(key, read.get(key));
            }
        }
        List<Object> recent = new ArrayList<>();
        if (read.get("recent") instanceof List<?> l) {
            l.stream().map(Memory::entry).filter(Objects::nonNull).limit(RECENT).forEach(recent::add);
        }
        values.put("recent", recent);
    }

    private static boolean matches(Pattern p, Object value) {
        return value instanceof String s && p.matcher(s).matches();
    }

    private static boolean valid(String key, Object value) {
        return switch (key) {
            case "theme" -> value instanceof String s && THEMES.contains(s);
            case "help" -> value instanceof Boolean;
            case "live" -> value instanceof String s && INTERVALS.contains(s);
            case "lastSite" -> matches(SITE, value);
            default -> false;
        };
    }

    /** A site or a CPU of the list with its known keys only, or {@code null} if it is not valid. */
    private static Map<String, Object> entry(Object o) {
        if (!(o instanceof Map<?, ?> m) || !(m.get("at") instanceof String at)) {
            return null;
        }
        Map<String, Object> e = new LinkedHashMap<>();
        if (matches(SITE, m.get("site"))) {
            e.put("site", m.get("site"));
            if (matches(PLACE, m.get("place"))) {
                e.put("place", m.get("place"));
            }
        } else if (matches(HOST, m.get("host"))) {
            e.put("host", m.get("host"));
            LINK.forEach((k, p) -> {
                Object v = m.get(k);
                if (v != null && p.matcher(String.valueOf(v)).matches()) {
                    e.put(k, v);
                }
            });
        } else {
            return null;
        }
        try {
            e.put("at", Instant.parse(at).toString());
        } catch (DateTimeParseException x) {
            return null;
        }
        return e;
    }

    /** What the page gets, without the schema. The page hears one time that the file was not valid. */
    synchronized Map<String, Object> json() {
        Map<String, Object> m = new LinkedHashMap<>(values);
        m.put("file", file.toString());
        m.put("invalid", invalid && !told);
        told = true;
        return m;
    }

    /**
     * Keeps a choice of the person: {@code theme}, {@code help} or {@code live}.
     *
     * @return whether the value is valid
     */
    synchronized boolean set(String key, Object value) {
        if (key.equals("lastSite") || !valid(key, value)) {
            return false;
        }
        change(() -> values.put(key, value));
        return true;
    }

    /** Puts a site first in the list. */
    synchronized void site(String name) {
        change(() -> {
            values.put("lastSite", name);
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("site", name);
            recent().stream().filter(r -> name.equals(r.get("site")) && r.containsKey("place")).findFirst()
                    .ifPresent(r -> e.put("place", r.get("place")));
            first(e, r -> name.equals(r.get("site")));
        });
    }

    /** Keeps the last place in a site that is in the list. */
    synchronized boolean place(String name, Object place) {
        if (name == null || !matches(PLACE, place)) {
            return false;
        }
        change(() -> recent().stream().filter(r -> name.equals(r.get("site"))).forEach(r -> r.put("place", place)));
        return true;
    }

    /** Puts a CPU that the person opened without a site first in the list. */
    synchronized boolean device(Object device) {
        if (!(device instanceof Map<?, ?> m) || m.containsKey("site")) {
            return false;
        }
        Map<Object, Object> dated = new LinkedHashMap<>(m);
        dated.put("at", clock.instant().toString());
        Map<String, Object> e = entry(dated);
        if (e == null) {
            return false;
        }
        change(() -> first(e, r -> e.get("host").equals(r.get("host")) && Objects.equals(e.get("port"), r.get("port"))));
        return true;
    }

    /** Forgets the sites and the CPUs. The look stays. */
    synchronized void forget() {
        change(() -> {
            values.remove("lastSite");
            recent().clear();
        });
    }

    private void first(Map<String, Object> e, java.util.function.Predicate<Map<String, Object>> same) {
        List<Map<String, Object>> recent = recent();
        recent.removeIf(same);
        e.put("at", clock.instant().toString());
        recent.add(0, e);
        while (recent.size() > RECENT) {
            recent.remove(recent.size() - 1);
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> recent() {
        return (List<Map<String, Object>>) values.get("recent"); // load() makes it.
    }

    /** Changes the file as it is now: another page can have changed it since the start. */
    private void change(Runnable edit) {
        boolean before = invalid;
        load();
        invalid = before;
        edit.run();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schema", SCHEMA);
        m.putAll(values);
        try {
            SecureFiles.write(file, Json.write(m, true) + "\n");
        } catch (IOException e) {
            trace.accept("ui: the choices of the page are not kept: " + SecureFiles.reason(e));
        }
    }
}
