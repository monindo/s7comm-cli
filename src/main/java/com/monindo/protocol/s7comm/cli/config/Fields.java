package com.monindo.protocol.s7comm.cli.config;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * The members of one JSON object of a configuration file. Each one is taken once; {@link #end} refuses the rest. A mistake
 * is an {@link IllegalArgumentException} that says where it is. Not thread-safe.
 */
public final class Fields {

    private final String path;
    private final Map<String, Object> values;

    /**
     * The members of an object.
     *
     * @param path   where the object is in the file; empty for the file itself
     * @param values the members, as the JSON reader gives them
     */
    public Fields(String path, Map<String, Object> values) {
        this.path = path;
        this.values = new LinkedHashMap<>(values);
    }

    /** Where the object is in the file. */
    public String path() {
        return path;
    }

    /** The keys that were not taken yet. */
    public List<String> keys() {
        return List.copyOf(values.keySet());
    }

    /** Whether a key is there, and not taken yet. */
    public boolean has(String key) {
        return values.containsKey(key);
    }

    private String at(String key) {
        return path.isEmpty() ? key : path + "." + key;
    }

    /** A mistake in this object. */
    public IllegalArgumentException error(String message) {
        return new IllegalArgumentException(path.isEmpty() ? message : path + ": " + message);
    }

    private <T> Optional<T> take(String key, Class<T> type, String kind) {
        Object v = values.remove(key);
        if (v == null) {
            return Optional.empty();
        }
        if (!type.isInstance(v)) {
            throw new IllegalArgumentException(at(key) + " must be " + kind);
        }
        return Optional.of(type.cast(v));
    }

    /** Checks the schema of a file. */
    public void schema(String wanted) {
        String schema = text("schema").orElseThrow(() -> new IllegalArgumentException("schema is missing: " + wanted));
        if (!schema.equals(wanted)) {
            throw new IllegalArgumentException("schema must be " + wanted);
        }
    }

    /** A text. */
    public Optional<String> text(String key) {
        return take(key, String.class, "a text");
    }

    /** A text that must be there. */
    public String need(String key) {
        return text(key).orElseThrow(() -> new IllegalArgumentException(at(key) + " is missing"));
    }

    /** A boolean; without the key, the default. */
    public boolean flag(String key, boolean otherwise) {
        return take(key, Boolean.class, "true or false").orElse(otherwise);
    }

    /** An integer of a range. */
    public Optional<Integer> integer(String key, int min, int max) {
        return take(key, Long.class, "an integer").map(n -> {
            if (n < min || n > max) {
                throw new IllegalArgumentException(at(key) + " must be " + min + " to " + max);
            }
            return n.intValue();
        });
    }

    /** A number. */
    public Optional<Double> number(String key) {
        return take(key, Number.class, "a number").map(Number::doubleValue);
    }

    /** A duration with a unit, in a range. */
    public Optional<Duration> duration(String key, Duration min, Duration max) {
        return text(key).map(t -> {
            Duration d;
            try {
                d = com.monindo.protocol.s7comm.cli.ValueText.duration(t);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(at(key) + ": " + e.getMessage(), e);
            }
            if (d.compareTo(min) < 0 || d.compareTo(max) > 0) {
                throw new IllegalArgumentException(at(key) + " is out of its range");
            }
            return d;
        });
    }

    /** A list of texts; empty without the key. */
    public List<String> texts(String key) {
        return take(key, List.class, "a list of texts").map(l -> {
            List<String> texts = new ArrayList<>();
            for (Object o : l) {
                if (!(o instanceof String s)) {
                    throw new IllegalArgumentException(at(key) + " must be a list of texts");
                }
                texts.add(s);
            }
            return texts;
        }).orElse(List.of());
    }

    /** One value or a list of values, as the words that a command line takes for it. */
    public Optional<List<String>> words(String key) {
        return take(key, Object.class, "a value").map(v -> {
            try {
                return words(v);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(at(key) + ": " + e.getMessage(), e);
            }
        });
    }

    /**
     * The words of a JSON value: a number, a boolean, a text, or a list of them.
     *
     * @throws IllegalArgumentException if it is another value
     */
    public static List<String> words(Object json) {
        List<String> out = new ArrayList<>();
        for (Object o : json instanceof List<?> l ? l : java.util.Collections.singletonList(json)) {
            switch (o) {
                case BigDecimal d -> out.add(d.stripTrailingZeros().toPlainString());
                case Number n -> out.add(n.toString());
                case Boolean b -> out.add(b.toString());
                case String s -> out.add(s);
                case null, default -> throw new IllegalArgumentException("a value is a number, a boolean, a text, or a "
                        + "list of them");
            }
        }
        return out;
    }

    /** An object. */
    public Optional<Fields> object(String key) {
        return take(key, Map.class, "an object").map(m -> new Fields(at(key), cast(m)));
    }

    /** A list of objects; empty without the key. */
    public List<Fields> objects(String key) {
        List<Fields> all = new ArrayList<>();
        take(key, List.class, "a list of objects").ifPresent(l -> {
            for (Object o : l) {
                String at = at(key) + "[" + all.size() + "]";
                if (!(o instanceof Map<?, ?> m)) {
                    throw new IllegalArgumentException(at + " must be an object");
                }
                all.add(new Fields(at, cast(m)));
            }
        });
        return all;
    }

    /** Takes every member; each must be an object. */
    public void all(BiConsumer<String, Fields> each) {
        for (String key : keys()) {
            each.accept(key, object(key).orElseThrow(() -> new IllegalArgumentException(at(key) + " must be an object")));
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> m) {
        return (Map<String, Object>) m; // JsonReader gives texts as keys.
    }

    /** Refuses the keys that nothing took. */
    public void end() {
        if (!values.isEmpty()) {
            throw new IllegalArgumentException("unknown key: " + at(values.keySet().iterator().next()));
        }
    }
}
