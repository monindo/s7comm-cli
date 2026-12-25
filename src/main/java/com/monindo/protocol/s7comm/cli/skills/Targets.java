package com.monindo.protocol.s7comm.cli.skills;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Where each agent reads its skills: the targets table. Each row has the date of its check against the documentation
 * of the agents; check the rows again at each release.
 */
public final class Targets {

    /** The project scope: the Git repository of the working directory, else the working directory. */
    public static final String PROJECT = "project";
    /** The user scope: the home directory. */
    public static final String USER = "user";

    /**
     * One agent.
     *
     * @param agent the value of {@code --agent}
     * @param directory the skills directory, relative to the project or the home directory
     * @param projectMarkers directories of a project that show the agent is used there
     * @param userMarkers directories of the home directory that show the agent is used
     * @param readBy the agents that read the directory, as their documentation says
     * @param checked the date of the check against that documentation
     */
    public record Row(String agent, String directory, List<String> projectMarkers, List<String> userMarkers,
            String readBy, String checked) {

        /** Copies the lists. */
        public Row {
            projectMarkers = List.copyOf(projectMarkers);
            userMarkers = List.copyOf(userMarkers);
        }
    }

    /** The table. */
    public static final List<Row> ROWS = List.of(
            new Row("claude", ".claude/skills", List.of(".claude"), List.of(".claude"), "Claude Code", "2026-12-21"),
            new Row("generic", ".agents/skills", List.of(".agents", ".github", ".gemini", ".codex", ".cursor"),
                    List.of(".agents", ".codex", ".gemini", ".copilot", ".cursor"),
                    "Codex, GitHub Copilot, Gemini CLI", "2026-12-21"));

    private static final int MAX_DEPTH = 64;

    private Targets() {
    }

    /**
     * The row of an agent.
     *
     * @param agent {@code claude} or {@code generic}
     * @return the row, or empty
     */
    public static Optional<Row> row(String agent) {
        return ROWS.stream().filter(r -> r.agent().equals(agent)).findFirst();
    }

    /**
     * The root of the project scope: the nearest directory, from the working directory up, that holds {@code .git};
     * else the working directory.
     *
     * @param workingDirectory the working directory, absolute
     * @return the root
     */
    public static Path projectRoot(Path workingDirectory) {
        Path d = workingDirectory;
        for (int i = 0; d != null && i < MAX_DEPTH; i++, d = d.getParent()) {
            if (Files.exists(d.resolve(".git"), LinkOption.NOFOLLOW_LINKS)) {
                return d;
            }
        }
        return workingDirectory;
    }

    /**
     * The target of an agent in a scope.
     *
     * @param row the agent
     * @param scope {@link #PROJECT} or {@link #USER}
     * @param base the root of the project, or the home directory
     * @return the target
     */
    public static Target target(Row row, String scope, Path base) {
        return new Target(row.agent(), scope, base.resolve(row.directory()));
    }

    /**
     * The agents in use in a scope: the rows whose marker directories exist.
     *
     * @param scope {@link #PROJECT} or {@link #USER}
     * @param base the root of the project, or the home directory
     * @return the targets, in the order of the table
     */
    public static List<Target> found(String scope, Path base) {
        List<Target> found = new ArrayList<>();
        for (Row r : ROWS) {
            List<String> markers = PROJECT.equals(scope) ? r.projectMarkers() : r.userMarkers();
            if (markers.stream().anyMatch(m -> Files.isDirectory(base.resolve(m)))) {
                found.add(target(r, scope, base));
            }
        }
        return found;
    }

    /**
     * The targets of a scope where the CLI installed skills: those with a manifest.
     *
     * @param scope {@link #PROJECT} or {@link #USER}
     * @param base the root of the project, or the home directory
     * @return the targets, in the order of the table
     */
    public static List<Target> installed(String scope, Path base) {
        List<Target> found = new ArrayList<>();
        for (Row r : ROWS) {
            Target t = target(r, scope, base);
            if (Files.exists(t.directory().resolve(Manifest.FILE), LinkOption.NOFOLLOW_LINKS)) {
                found.add(t);
            }
        }
        return found;
    }
}
