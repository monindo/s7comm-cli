package com.monindo.protocol.s7comm.cli.ui;

import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The files of the page, from the jar: a fixed list. Three pages and the icon are made from a text of the jar and the file of the brand.
 * The class is immutable.
 */
final class Assets {

    /** The files that the server gives as they are, by their paths. */
    static final List<String> FILES = List.of("brand.json", "app.css", "app.js", "api.js", "help.js", "icons.js", "kit.js",
            "link.js", "pickers.js", "sites.js", "store.js", "values.js", "views/changes.js", "views/checkout.js", "views/checks.js",
            "views/compare.js", "views/cpu.js", "views/settings.js", "views/simulate.js", "views/site.js", "views/watch.js",
            "vendor/manifest.json", "vendor/vue.runtime.global.prod.js", "vendor/vuetify.min.js", "vendor/vuetify.min.css");

    private static final Map<String, String> TYPES = Map.of("js", "text/javascript", "css", "text/css", "json",
            "application/json");

    /**
     * One file.
     *
     * @param type its content type
     * @param body its octets
     */
    record File(String type, byte[] body) {
    }

    private final Map<String, File> files = new LinkedHashMap<>();
    private final Map<String, String> brand = new LinkedHashMap<>();
    private final String index;
    private final String refused;
    private final String enter;

    /**
     * Reads the files.
     *
     * @throws IOException if one is missing from the jar
     */
    Assets() throws IOException {
        for (String f : FILES) {
            files.put("/" + f, new File(TYPES.get(f.substring(f.lastIndexOf('.') + 1)) + "; charset=utf-8", read(f)));
        }
        try {
            Map<String, Object> b = JsonReader.readObject(text("brand.json"));
            brand.put("@NAME@", String.valueOf(b.get("vendor")));
            brand.put("@TOOL@", String.valueOf(b.get("tool")));
            Map<?, ?> light = (Map<?, ?>) ((Map<?, ?>) b.get("themes")).get("light");
            brand.put("@ACCENT@", String.valueOf(light.get("accent")));
        } catch (JsonException e) {
            throw new IOException("the brand file of the page is damaged", e);
        }
        index = branded(text("index.html"));
        refused = branded(text("refused.html"));
        enter = branded(text("enter.html"));
        files.put("/icon.svg", new File("image/svg+xml", branded(text("icon.svg")).getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] read(String name) throws IOException {
        try (InputStream in = Assets.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IOException("the file " + name + " of the page is missing from the jar");
            }
            return in.readAllBytes();
        }
    }

    private static String text(String name) throws IOException {
        return new String(read(name), StandardCharsets.UTF_8);
    }

    private String branded(String text) {
        String t = text;
        for (Map.Entry<String, String> e : brand.entrySet()) {
            t = t.replace(e.getKey(), e.getValue());
        }
        return t;
    }

    Optional<File> file(String path) {
        return Optional.ofNullable(files.get(path));
    }

    /** The page, with the nonce of this load for the style of the theme. */
    byte[] index(String nonce) {
        return index.replace("@NONCE@", nonce).getBytes(StandardCharsets.UTF_8);
    }

    /** The page for a browser without the key of the session. It loads nothing. */
    byte[] refused(String nonce) {
        return refused.replace("@NONCE@", nonce).getBytes(StandardCharsets.UTF_8);
    }

    /** A page that goes to an address of the server at once. It loads nothing. */
    String enter(String address) {
        return enter.replace("@ADDRESS@", address);
    }
}
