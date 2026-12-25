package com.monindo.protocol.s7comm.cli.config;

import com.monindo.protocol.s7comm.cli.Console;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/**
 * The directories of the command. {@code S7_CONFIG_DIR} and {@code S7_STATE_DIR} override them.
 *
 * @param config the configuration: the site profiles
 * @param state  the state: the audit trail, and the large results of the server for agents
 */
public record Dirs(Path config, Path state) {

    /** The directories for a run. Nothing is created. */
    public static Dirs of(Console console) {
        return of(console, Path.of(System.getProperty("user.home")), System.getProperty("os.name"));
    }

    static Dirs of(Console console, Path home, String system) {
        String os = system.toLowerCase(Locale.ROOT);
        Path config;
        Path state;
        if (os.startsWith("windows")) {
            config = absolute(console, "APPDATA").orElse(home.resolve("AppData").resolve("Roaming")).resolve("s7");
            state = absolute(console, "LOCALAPPDATA").orElse(home.resolve("AppData").resolve("Local")).resolve("s7")
                    .resolve("state");
        } else if (os.startsWith("mac")) {
            config = home.resolve("Library").resolve("Application Support").resolve("s7");
            state = config.resolve("state");
        } else {
            config = absolute(console, "XDG_CONFIG_HOME").orElse(home.resolve(".config")).resolve("s7");
            state = absolute(console, "XDG_STATE_HOME").orElse(home.resolve(".local").resolve("state")).resolve("s7");
        }
        return new Dirs(console.env("S7_CONFIG_DIR").map(Path::of).orElse(config),
                console.env("S7_STATE_DIR").map(Path::of).orElse(state));
    }

    /** The directory of the site profiles. */
    public Path sites() {
        return config.resolve("sites");
    }

    /** The audit trail. */
    public Path audit() {
        return state.resolve("audit.jsonl");
    }

    private static Optional<Path> absolute(Console console, String name) {
        return console.env(name).map(Path::of).filter(Path::isAbsolute);
    }
}
