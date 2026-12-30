package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.Tsap;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.Question;
import com.monindo.protocol.s7comm.cli.config.DefaultSite;
import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.config.SiteWriter;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** The subcommands of {@code s7 site}. They change files of this computer, and connect to nothing. */
public final class SiteCommands {

    private static final Set<String> NUMBERS = Set.of("port", "rack", "slot");
    private static final Set<String> KEYS = Set.of("port", "rack", "slot", "type", "tsaps", "timeout", "user");

    private SiteCommands() {
    }

    /** The command with its subcommands. */
    public static CommandLine create(Console console) {
        return new CommandLine(new SiteCommand(console)).addSubcommand(new ListSites(console)).addSubcommand(new Show(console))
                .addSubcommand(new Add(console)).addSubcommand(new Change(console)).addSubcommand(new Use(console))
                .addSubcommand(new Remove(console));
    }

    /** {@code s7 site list}. */
    @Command(name = "list", description = "List the site profiles, and the default one.")
    static final class ListSites extends BaseCommand {

        ListSites(Console console) {
            super(console);
        }

        @Override
        public Integer call() throws IOException {
            Dirs dirs = Dirs.of(console());
            List<String> names = SiteProfile.names(dirs);
            Optional<String> chosen;
            try {
                chosen = DefaultSite.read(dirs);
            } catch (CliException e) {
                console().note().accept("s7: " + e.getMessage());
                chosen = Optional.empty();
            }
            Table table = new Table("PROFILE", "CPUS", "CHANGES", "DEFAULT", "DESCRIPTION");
            List<Object> profiles = new ArrayList<>();
            for (String name : names) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", name);
                m.put("default", chosen.filter(name::equals).isPresent());
                String isDefault = chosen.filter(name::equals).isPresent() ? "default" : "";
                try {
                    SiteProfile p = SiteProfile.load(dirs, name);
                    m.put("description", p.settings().description().orElse(null));
                    m.put("readOnly", p.readOnly());
                    m.put("cpus", p.cpus().size());
                    table.row(name, p.cpus().size(), p.readOnly() ? "read-only" : "ask", isDefault,
                            p.settings().description().orElse(""));
                } catch (CliException e) {
                    m.put("error", e.getMessage());
                    table.row(name, "", "", isDefault, "not valid: s7 site show " + name);
                }
                profiles.add(m);
            }
            if (names.isEmpty()) {
                console().note().accept("s7: no profile in " + dirs.sites());
            }
            Map<String, Object> d = document("sites");
            d.put("directory", dirs.sites().toString());
            d.put("sites", names);
            d.put("default", chosen.orElse(null));
            d.put("profiles", profiles);
            emit(table, d);
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code s7 site show}. */
    @Command(name = "show", description = "Check a site profile, and show its CPUs and addresses. Also for a profile whose name is a "
            + "word of this command, such as list.")
    static final class Show extends BaseCommand {

        @Parameters(index = "0", paramLabel = "PROFILE", description = "The profile: its name, or the path of a JSON file.")
        private String name;

        Show(Console console) {
            super(console);
        }

        @Override
        public Integer call() {
            SiteCommand.show(this, SiteProfile.load(Dirs.of(console()), name));
            return ExitCode.SUCCESS.code();
        }
    }

    /** What add and set have in common. */
    abstract static class Edit extends BaseCommand {

        @Parameters(index = "0", paramLabel = "PROFILE", description = "The name of the profile.")
        private String name;

        @Option(names = "--description", paramLabel = "TEXT", description = "One line about the site.")
        private String description;

        @Option(names = "--timeout", paramLabel = "DURATION", description = "The time to wait for an answer of each CPU that has no "
                + "time of its own, for example 500ms or 5s.")
        private String timeout;

        @Option(names = "--anomaly-reports", negatable = true, description = "Print a report, without values and addresses, when a "
                + "CPU of the site answers against the protocol.")
        private Boolean reports;

        @Option(names = "--read-only", description = "Refuse every change of the CPUs of the site, and every change of the profile "
                + "by this command. To remove this lock, change the file.")
        private boolean readOnly;

        @Option(names = "--cpu", paramLabel = "NAME=HOST [KEY=VALUE...]", description = "A CPU, for example "
                + "\"press=192.0.2.10 slot=2\". The keys: port, rack, slot, type, tsaps, timeout, user. Can be repeated.")
        private List<String> cpus = List.of();

        Edit(Console console) {
            super(console);
        }

        final String name() {
            return name;
        }

        /** What the options change, one line for each. */
        List<String> lines() {
            List<String> lines = new ArrayList<>();
            line(lines, "description", description);
            line(lines, "timeout", timeout);
            line(lines, "anomalyReports", reports);
            if (readOnly) {
                lines.add("readOnly: true");
            }
            cpus.forEach(c -> lines.add("CPU " + c));
            return lines;
        }

        private static void line(List<String> lines, String key, Object value) {
            if (value != null) {
                lines.add(value.equals("") ? key + ": removed" : key + ": " + value);
            }
        }

        void edit(Map<String, Object> file) {
            SiteWriter.put(file, "description", description);
            SiteWriter.put(file, "timeout", timeout);
            SiteWriter.put(file, "anomalyReports", reports);
            SiteWriter.put(file, "readOnly", readOnly ? Boolean.TRUE : null);
            Map<String, Object> all = SiteWriter.object(file, "cpus");
            Set<String> seen = new HashSet<>();
            for (String text : cpus) {
                String[] words = text.strip().split("\\s+");
                String[] first = pair(text, words[0]);
                if (first[1].isEmpty() || !seen.add(first[0])) {
                    throw wrong(text);
                }
                Map<String, Object> cpu = SiteWriter.object(all, first[0]);
                cpu.put("host", first[1]);
                for (int i = 1; i < words.length; i++) {
                    String[] two = pair(text, words[i]);
                    if (!KEYS.contains(two[0])) {
                        throw wrong(text);
                    }
                    SiteWriter.put(cpu, two[0], value(text, two[0], two[1]));
                }
            }
        }

        private static String[] pair(String text, String word) {
            int at = word.indexOf('=');
            if (at < 1) {
                throw wrong(text);
            }
            return new String[] {word.substring(0, at), word.substring(at + 1)};
        }

        private static Object value(String text, String key, String value) {
            if (value.isEmpty()) {
                return value;
            }
            try {
                if (key.equals("timeout")) {
                    CpuOptions.timeout(value);
                } else if (key.equals("tsaps")) {
                    String[] two = value.split(",", -1);
                    if (two.length != 2) {
                        throw wrong(text);
                    }
                    Tsap.parse(two[0]);
                    Tsap.parse(two[1]);
                }
                return NUMBERS.contains(key) ? (Object) Long.valueOf(value) : value;
            } catch (IllegalArgumentException e) {
                throw wrong(text);
            }
        }

        private static CliException wrong(String text) {
            return new CliException(ExitCode.USAGE, "--cpu needs \"NAME=HOST\", then settings such as port=102 slot=2 "
                    + "tsaps=03.00,02.00, and each name once: " + Text.oneLine(text));
        }

        final Integer done(String action, SiteProfile p) {
            Dirs dirs = Dirs.of(console());
            Map<String, Object> d = document("site-change");
            d.put("action", action);
            d.put("site", p.name());
            d.put("file", SiteWriter.file(dirs, p.name()).toString());
            d.put("cpus", List.copyOf(p.cpus().keySet()));
            Table table = new Table("RESULT", "PROFILE", "CPUS");
            table.row(action, p.name(), p.cpus().size());
            emit(table, d);
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code s7 site add}. */
    @Command(name = "add", description = "Make a site profile.")
    static final class Add extends Edit {

        @Option(names = "--replace", description = "Replace the profile of the same name, with everything in it.")
        private boolean replace;

        @Option(names = "--yes", description = "Replace without a question.")
        private boolean yes;

        Add(Console console) {
            super(console);
        }

        @Override
        public Integer call() throws IOException {
            Dirs dirs = Dirs.of(console());
            boolean there = Files.exists(SiteWriter.file(dirs, name()));
            if (there && replace) {
                SiteWriter.unlocked(dirs, name());
            }
            ask(console(), dirs, name(), there && replace ? "Replace the site profile " + name() + "?" : "Make the site profile " + name()
                    + "?", lines(), there && replace && !yes);
            SiteProfile p = SiteWriter.save(dirs, name(), replace ? SiteWriter.Mode.REPLACE : SiteWriter.Mode.ADD, this::edit);
            return done(there ? "replaced" : "added", p);
        }
    }

    /** {@code s7 site set}. */
    @Command(name = "set", description = "Change settings of a site profile, and keep the rest of the file. An empty value removes "
            + "a setting.")
    static final class Change extends Edit {

        @Option(names = "--remove-cpu", paramLabel = "NAME", description = "Remove a CPU with its addresses. Can be repeated.")
        private List<String> removed = List.of();

        Change(Console console) {
            super(console);
        }

        @Override
        List<String> lines() {
            List<String> lines = super.lines();
            removed.forEach(c -> lines.add("CPU " + c + ": removed"));
            return lines;
        }

        @Override
        void edit(Map<String, Object> file) {
            super.edit(file);
            Map<String, Object> all = SiteWriter.object(file, "cpus");
            for (String c : removed) {
                if (!all.containsKey(c)) {
                    throw new CliException(ExitCode.USAGE, "nothing was saved: the profile has no CPU " + Text.oneLine(c));
                }
                all.remove(c);
            }
        }

        @Override
        public Integer call() throws IOException {
            if (lines().isEmpty()) {
                throw new CliException(ExitCode.USAGE, "nothing to change: give a setting, for example --description");
            }
            Dirs dirs = Dirs.of(console());
            SiteWriter.unlocked(dirs, name());
            ask(console(), dirs, name(), "Change the site profile " + name() + "?", lines(), false);
            return done("changed", SiteWriter.save(dirs, name(), SiteWriter.Mode.CHANGE, this::edit));
        }
    }

    /** {@code s7 site use}. */
    @Command(name = "use", description = "Set the default site: the profile of each command of a person that has no --site and no "
            + "S7_SITE. s7 mcp does not use it.")
    static final class Use extends BaseCommand {

        @Parameters(index = "0", arity = "0..1", paramLabel = "PROFILE", description = "The name of the profile.")
        private String name;

        @Option(names = "--none", description = "Have no default site.")
        private boolean none;

        Use(Console console) {
            super(console);
        }

        @Override
        public Integer call() throws IOException {
            if (none == (name != null)) {
                throw new CliException(ExitCode.USAGE, "give the name of a profile, or --none");
            }
            Dirs dirs = Dirs.of(console());
            if (none) {
                DefaultSite.clear(dirs);
            } else {
                SiteWriter.file(dirs, name); // A name, not a path.
                SiteProfile.load(dirs, name);
                DefaultSite.write(dirs, name);
            }
            Map<String, Object> d = document("site-default");
            d.put("site", name);
            Table table = new Table("DEFAULT SITE");
            table.row(none ? "none" : name);
            emit(table, d);
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code s7 site remove}. */
    @Command(name = "remove", description = "Delete a site profile. The audit trail stays.")
    static final class Remove extends BaseCommand {

        @Parameters(index = "0", paramLabel = "PROFILE", description = "The name of the profile.")
        private String name;

        @Option(names = "--yes", description = "Delete without a question.")
        private boolean yes;

        Remove(Console console) {
            super(console);
        }

        @Override
        public Integer call() throws IOException {
            Dirs dirs = Dirs.of(console());
            String file = SiteWriter.file(dirs, name).toString();
            SiteWriter.unlocked(dirs, name);
            ask(console(), dirs, name, "Delete the site profile " + name + "?", List.of("the file is deleted"), !yes);
            SiteWriter.remove(dirs, name);
            boolean wasDefault = DefaultSite.read(dirs).filter(name::equals).isPresent();
            if (wasDefault) {
                DefaultSite.clear(dirs);
            }
            Map<String, Object> d = document("site-change");
            d.put("action", "removed");
            d.put("site", name);
            d.put("file", file);
            d.put("cpus", List.of());
            Table table = new Table("RESULT", "PROFILE");
            table.row("removed", name);
            emit(table, d);
            if (wasDefault) {
                console().note().accept("s7: there is no default site now");
            }
            return ExitCode.SUCCESS.code();
        }
    }

    /** Asks before a file changes: always in the page, and on a terminal when something would be lost. */
    private static void ask(Console console, Dirs dirs, String name, String question, List<String> lines, boolean lost) {
        Optional<Boolean> answer;
        String file = SiteWriter.file(dirs, name).toString();
        if (console.via() == Console.Via.UI) {
            answer = console.confirm().ask(new Question(Question.Kind.FILES, question, lines.stream()
                    .map(l -> new Question.Item(null, Text.oneLine(l), file, null, null)).toList(), null));
        } else if (lost) {
            answer = console.confirm().ask(question + " " + file);
        } else {
            return;
        }
        if (!answer.orElseThrow(() -> new CliException(ExitCode.USAGE, "without a terminal, give --yes"))) {
            throw new CliException(ExitCode.REFUSED, "not confirmed. No file changed.");
        }
    }
}
