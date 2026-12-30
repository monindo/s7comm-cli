package com.monindo.protocol.s7comm.cli.ui;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;

/**
 * What the start of {@code s7 ui} fixed for the whole run. The page can read it, and cannot change it.
 *
 * @param site      the site of the start. The person can open another one: see {@link OpenSite}
 * @param sites     gives the other sites
 * @param version   the version of the CLI
 * @param password  whether the environment has a password
 * @param cpu       the settings of the CPU of the command line, by the names of the arguments, or empty
 * @param authority the file of {@code --ca}
 * @param configs   the files of {@code --serve-config}
 * @param state     the state directory, for the files of the run and the memory of the page
 */
public record UiSession(OpenSite site, OpenSite.Sites sites, String version, boolean password, Map<String, Object> cpu,
        Optional<Path> authority, List<Path> configs, Path state) {

    /** Copies the collections. */
    public UiSession {
        cpu = Map.copyOf(cpu);
        configs = List.copyOf(configs);
    }

    /** A run without any option, for a person who chose to work without a site. */
    public static UiSession plain(String version, Path state) {
        return new UiSession(OpenSite.none(true, null), new OpenSite.Sites() {
            @Override
            public OpenSite open(String name) {
                if (name != null) {
                    throw new IllegalArgumentException("no site profile " + name);
                }
                return OpenSite.none(true, null);
            }

            @Override
            public List<String> names() {
                return List.of();
            }
        }, version, false, Map.of(), Optional.empty(), List.of(), state);
    }

    /** What the page gets: no path. The CPU of the command line belongs to the site of the start. */
    Map<String, Object> json(OpenSite open) {
        Map<String, Object> m = new LinkedHashMap<>(open.json());
        m.put("version", version);
        m.put("password", password);
        m.put("cpu", cpu.isEmpty() || !Objects.equals(open.name(), site.name()) ? null : cpu);
        m.put("authority", authority.isPresent());
        m.put("configs", configs.stream().map(p -> String.valueOf(p.getFileName())).toList());
        return m;
    }
}
