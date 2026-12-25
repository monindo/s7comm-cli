package com.monindo.protocol.s7comm.cli.skills;

import java.nio.file.Path;
import java.util.Objects;

/**
 * A skills directory: where one agent reads its skills, in one scope.
 *
 * @param agent {@code claude}, {@code generic}, or {@code dir} for a directory given with {@code --dir}
 * @param scope {@code project}, {@code user}, or {@code dir}
 * @param directory the directory, absolute
 */
public record Target(String agent, String scope, Path directory) {

    /** Checks the values. */
    public Target {
        Objects.requireNonNull(agent, "agent");
        Objects.requireNonNull(scope, "scope");
        directory = directory.toAbsolutePath().normalize();
    }
}
