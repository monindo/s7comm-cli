package com.monindo.protocol.s7comm.cli.config;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The site that a command of a person takes without {@code --site} and {@code S7_SITE}. The file holds the name of a profile, never
 * a path.
 */
public final class DefaultSite {

    /** The schema of the file. */
    public static final String SCHEMA = "s7comm-default-site/1";

    private DefaultSite() {
    }

    /** The file. */
    public static Path file(Dirs dirs) {
        return dirs.config().resolve("default-site.json");
    }

    /** The name of the profile, or empty without a default site. */
    public static Optional<String> read(Dirs dirs) {
        Path file = file(dirs);
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            Fields f = new Fields("", JsonReader.readObject(SecureFiles.read(file, Limits.MAX_CONFIG_BYTES)));
            f.schema(SCHEMA);
            String site = SiteProfile.name("site", f.need("site"));
            f.end();
            return Optional.of(site);
        } catch (IOException e) {
            throw broken(file, SecureFiles.reason(e));
        } catch (JsonException | IllegalArgumentException e) {
            throw broken(file, Text.oneLine(e.getMessage()));
        }
    }

    private static CliException broken(Path file, String why) {
        return new CliException(ExitCode.USAGE, "the default site " + Text.oneLine(file.toString()) + " cannot be read: " + why
                + ". 's7 site use --none' removes it");
    }

    /** Sets the default site. */
    public static void write(Dirs dirs, String site) throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schema", SCHEMA);
        m.put("site", SiteProfile.name("site", site));
        SecureFiles.write(file(dirs), Json.write(m, true) + "\n");
    }

    /** Removes the default site. */
    public static void clear(Dirs dirs) throws IOException {
        Files.deleteIfExists(file(dirs));
    }
}
