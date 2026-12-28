package com.monindo.protocol.s7comm.cli.ui;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What the start of {@code s7 ui} fixed for every operation. The page can read it, and cannot change it.
 *
 * @param site      the name of the site profile, or {@code null}
 * @param profile   the site profile as the user gave it to {@code --site}, or {@code null}
 * @param certified the CPUs of the site profile that have a certificate there: the page trusts no other one for them
 * @param readOnly  why the changes are refused, or {@code null} when they are allowed
 * @param version   the version of the CLI
 * @param password  whether the environment has a password
 * @param cpu       the settings of the CPU of the command line, by the names of the arguments, or empty
 * @param authority the file of {@code --ca}
 * @param timeout   the time to wait for an answer, for each operation that does not say it
 * @param reports   whether each operation prints anomaly reports
 * @param configs   the files of {@code --serve-config}
 * @param state     the state directory, for the files of the run
 */
public record UiSession(String site, String profile, Set<String> certified, String readOnly, String version, boolean password,
        Map<String, Object> cpu, Optional<Path> authority, Optional<String> timeout, boolean reports, List<Path> configs,
        Path state) {

    /** Copies the collections. */
    public UiSession {
        certified = Set.copyOf(certified);
        cpu = Map.copyOf(cpu);
        configs = List.copyOf(configs);
    }

    /** A run without any option. */
    public static UiSession plain(String version, Path state) {
        return new UiSession(null, null, Set.of(), null, version, false, Map.of(), Optional.empty(), Optional.empty(), false,
                List.of(), state);
    }

    /** What the page gets: no path. */
    Map<String, Object> json() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("site", site);
        m.put("readOnly", readOnly);
        m.put("version", version);
        m.put("password", password);
        m.put("cpu", cpu.isEmpty() ? null : cpu);
        m.put("authority", authority.isPresent());
        m.put("timeout", timeout.orElse(null));
        m.put("anomalyReports", reports);
        m.put("configs", configs.stream().map(p -> String.valueOf(p.getFileName())).toList());
        return m;
    }
}
