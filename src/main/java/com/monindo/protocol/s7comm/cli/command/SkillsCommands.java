package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.Question;
import com.monindo.protocol.s7comm.cli.RootCommand;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.cli.skills.Bundle;
import com.monindo.protocol.s7comm.cli.skills.Installer;
import com.monindo.protocol.s7comm.cli.skills.Manifest;
import com.monindo.protocol.s7comm.cli.skills.Skill;
import com.monindo.protocol.s7comm.cli.skills.SkillFile;
import com.monindo.protocol.s7comm.cli.skills.Target;
import com.monindo.protocol.s7comm.cli.skills.Targets;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;
import picocli.CommandLine;

/** {@code s7 skills}: the agent skills that the command holds, and their files in the directories of agents. */
public final class SkillsCommands {

    private SkillsCommands() {
    }

    /** The command with its subcommands. */
    public static CommandLine create(Console console) {
        return new CommandLine(new Group()).addSubcommand(new ListSkills(console)).addSubcommand(new Show(console))
                .addSubcommand(new Install(console)).addSubcommand(new Update(console))
                .addSubcommand(new Remove(console));
    }

    /** Without a subcommand: the usage. */
    @Command(name = "skills", description = "List, show, install, update and remove the agent skills of s7: instructions "
            + "that teach an AI agent to use this command safely.")
    static final class Group implements Callable<Integer> {

        @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show this help.")
        private boolean help;

        @Spec
        private CommandSpec spec;

        @Override
        public Integer call() {
            spec.commandLine().usage(spec.commandLine().getErr());
            return ExitCode.USAGE.code();
        }
    }

    private static Path home(Console console) {
        return Path.of(console.env("HOME").orElseGet(() -> System.getProperty("user.home")));
    }

    private static Path directory() {
        return Path.of(System.getProperty("user.dir"));
    }

    private static void checkNames(List<String> names) {
        List<String> known = Bundle.skills().stream().map(Skill::name).toList();
        for (String n : names) {
            if (!known.contains(n)) {
                throw new CliException(ExitCode.USAGE, "no skill " + Text.oneLine(n) + ": the skills are "
                        + String.join(", ", known));
            }
        }
    }

    /** {@code s7 skills list}. */
    @Command(name = "list", description = "List the skills of this version, the agents with their directories, and the "
            + "skills that are installed.")
    static final class ListSkills extends BaseCommand {

        ListSkills(Console console) {
            super(console);
        }

        private Map<String, Object> installed(Target t) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("agent", t.agent());
            m.put("scope", t.scope());
            m.put("directory", t.directory().toString());
            try {
                Manifest manifest = Manifest.read(t.directory()).orElseThrow();
                m.put("version", manifest.version());
                m.put("skills", manifest.files().stream().map(e -> Manifest.skillOf(e.path())).distinct().toList());
            } catch (IOException e) {
                m.put("error", Text.oneLine(e.getMessage()));
            }
            return m;
        }

        @Override
        public Integer call() {
            Table table = new Table("SKILL", "FILES", "DESCRIPTION");
            List<Object> skills = new ArrayList<>();
            for (Skill s : Bundle.skills()) {
                table.row(s.name(), s.files().size(), s.description());
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", s.name());
                m.put("description", s.description());
                m.put("files", s.files().stream().map(SkillFile::path).toList());
                skills.add(m);
            }
            List<Object> agents = new ArrayList<>();
            for (Targets.Row r : Targets.ROWS) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("agent", r.agent());
                m.put("directory", r.directory());
                m.put("readBy", r.readBy());
                m.put("checked", r.checked());
                agents.add(m);
            }
            List<Object> installed = new ArrayList<>();
            Targets.installed(Targets.PROJECT, Targets.projectRoot(directory())).forEach(t -> installed.add(installed(t)));
            Targets.installed(Targets.USER, home(console())).forEach(t -> installed.add(installed(t)));
            Map<String, Object> d = document("skills-list");
            d.put("version", RootCommand.version());
            d.put("skills", skills);
            d.put("agents", agents);
            d.put("installed", installed);
            emit(table, d);
            if (!json()) {
                installed.forEach(m -> console().note().accept("installed: " + m));
            }
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code s7 skills show}. */
    @Command(name = "show", description = "Print a file of a skill: its SKILL.md, or another one.")
    static final class Show implements Callable<Integer> {

        @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show this help.")
        private boolean help;

        @Parameters(index = "0", paramLabel = "SKILL", description = "The skill, for example s7-cli.")
        private String name;

        @Parameters(index = "1", arity = "0..1", paramLabel = "FILE", description = "A file of the skill, for example "
                + "references/addresses.md. Default: SKILL.md.")
        private String file;

        private final Console console;

        Show(Console console) {
            this.console = console;
        }

        @Override
        public Integer call() {
            checkNames(List.of(name));
            Skill skill = Bundle.skill(name).orElseThrow();
            String path = name + "/" + (file == null ? "SKILL.md" : file);
            SkillFile f = skill.files().stream().filter(s -> s.path().equals(path)).findFirst()
                    .orElseThrow(() -> new CliException(ExitCode.USAGE, "the skill " + name + " has no file "
                            + Text.oneLine(file) + ": its files are " + String.join(", ", skill.files().stream()
                            .map(s -> s.path().substring(name.length() + 1)).toList())));
            console.data().accept(f.text());
            return ExitCode.SUCCESS.code();
        }
    }

    /** What install, update and remove have in common. */
    abstract static class Change extends BaseCommand {

        @Parameters(paramLabel = "SKILL", arity = "0..*", description = "The skills. Default: all to install, or the installed "
                + "ones to update and to remove.")
        private List<String> names = List.of();

        @Option(names = "--agent", paramLabel = "AGENT", description = "claude (.claude/skills), generic (.agents/skills, "
                + "which several agents read) or auto (the agents found in the project or the home directory). Default: "
                + "auto.")
        private String agent;

        @Option(names = "--scope", paramLabel = "SCOPE", description = "project (the Git repository of the working directory, "
                + "else this directory) or user (the home directory). Default: project.")
        private String scope;

        @Option(names = "--dir", paramLabel = "DIR", description = "A skills directory, in place of --agent and --scope.")
        private Path dir;

        @Option(names = "--force", description = "Also replace or delete the files that you changed, and those that s7 did not "
                + "install.")
        private boolean force;

        @Option(names = "--dry-run", description = "Show the files, and change none.")
        private boolean dryRun;

        @Option(names = "--yes", description = "Take every agent found, without a question.")
        private boolean yes;

        Change(Console console) {
            super(console);
        }

        abstract String action();

        abstract Installer.Outcome run(Target target, List<String> wanted, boolean overwrite, boolean dry) throws IOException;

        /** The directories of {@code --agent auto}. */
        abstract List<Target> found(String where, Path base);

        final boolean silent() {
            return yes || dryRun || console().via() == Console.Via.UI; // A page asks for the files, not for each agent.
        }

        private List<Target> targets() {
            if (dir != null) {
                if (agent != null || scope != null) {
                    throw new CliException(ExitCode.USAGE, "--dir goes without --agent and --scope");
                }
                return List.of(new Target("dir", "dir", directory().resolve(dir)));
            }
            String s = scope == null ? Targets.PROJECT : scope;
            if (!s.equals(Targets.PROJECT) && !s.equals(Targets.USER)) {
                throw new CliException(ExitCode.USAGE, "--scope must be project or user");
            }
            Path base = s.equals(Targets.USER) ? home(console()) : Targets.projectRoot(directory());
            if (agent == null || agent.equals("auto")) {
                return found(s, base);
            }
            return List.of(Targets.target(Targets.row(agent).orElseThrow(() -> new CliException(ExitCode.USAGE,
                    "--agent must be claude, generic or auto")), s, base));
        }

        @Override
        public final Integer call() {
            checkNames(names);
            List<Installer.Outcome> outcomes = new ArrayList<>();
            try {
                List<Target> chosen = targets();
                if (console().via() == Console.Via.UI && !dryRun) {
                    confirm(chosen);
                }
                for (Target t : chosen) {
                    outcomes.add(run(t, names, force, dryRun));
                }
            } catch (IOException e) {
                throw new CliException(ExitCode.USAGE, Text.oneLine(e.getMessage()));
            }
            Table table = new Table("RESULT", "DIRECTORY", "FILE");
            List<Object> targets = new ArrayList<>();
            for (Installer.Outcome o : outcomes) {
                Map<String, Object> t = new LinkedHashMap<>();
                t.put("agent", o.target().agent());
                t.put("scope", o.target().scope());
                t.put("directory", o.target().directory().toString());
                List<Object> files = new ArrayList<>();
                for (Installer.Step s : o.steps()) {
                    table.row(s.result().word(), o.target().directory(), s.path());
                    files.add(Map.of("path", s.path(), "result", s.result().word()));
                }
                t.put("files", files);
                targets.add(t);
            }
            Map<String, Object> d = document("skills");
            d.put("action", action());
            d.put("dryRun", dryRun);
            d.put("version", RootCommand.version());
            d.put("targets", targets);
            emit(table, d);
            if (dryRun) {
                console().note().accept("dry run: nothing changed");
            }
            boolean kept = outcomes.stream().anyMatch(Installer.Outcome::kept);
            if (kept) {
                console().note().accept("some files were kept: you changed them after the install, or s7 did not install "
                        + "them. --force replaces or deletes them.");
            }
            return (kept ? ExitCode.PARTIAL : ExitCode.SUCCESS).code();
        }

        /** In a page, a person sees each file before anything changes. */
        private void confirm(List<Target> chosen) throws IOException {
            List<Question.Item> items = new ArrayList<>();
            for (Target t : chosen) {
                for (Installer.Step step : run(t, names, force, true).steps()) {
                    items.add(new Question.Item(null, step.result().word(), t.directory().resolve(step.path()).toString(), null, null));
                }
            }
            if (!console().confirm().ask(new Question(Question.Kind.FILES, action() + " " + items.size() + " file(s) of skills?", items,
                    null)).orElse(false)) {
                throw new CliException(ExitCode.REFUSED, "not confirmed. No file changed.");
            }
        }

        /** The directories of the scope where s7 installed skills. */
        static List<Target> installed(String where, Path base) {
            List<Target> found = Targets.installed(where, base);
            if (found.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "no skills of s7 are installed in " + base + " (" + where
                        + " scope): give --dir, or another --scope");
            }
            return found;
        }
    }

    /** {@code s7 skills install}. */
    @Command(name = "install", description = "Install skills in the skills directory of an agent. It keeps a file that you "
            + "changed, or that s7 did not install.")
    static final class Install extends Change {

        Install(Console console) {
            super(console);
        }

        @Override
        String action() {
            return "install";
        }

        @Override
        Installer.Outcome run(Target t, List<String> wanted, boolean overwrite, boolean dry) throws IOException {
            return Installer.install(t, Bundle.skills(), wanted, RootCommand.version(), false, overwrite, dry);
        }

        /** The agents in use; on a terminal, a question for each. */
        @Override
        List<Target> found(String where, Path base) {
            List<Target> found = Targets.found(where, base);
            if (found.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "no agent found in " + base + ": give --agent claude or --agent "
                        + "generic");
            }
            if (silent()) {
                return found;
            }
            List<Target> chosen = new ArrayList<>();
            for (Target t : found) {
                Optional<Boolean> answer = console().confirm().ask("Install the skills for " + t.agent() + " in "
                        + t.directory() + "?");
                if (answer.orElseThrow(() -> new CliException(ExitCode.USAGE, "without a terminal, give --agent claude, "
                        + "--agent generic, or --yes for every agent found (" + String.join(", ", found.stream().map(Target::agent).toList()) + ")"))) {
                    chosen.add(t);
                }
            }
            if (chosen.isEmpty()) {
                throw new CliException(ExitCode.REFUSED, "no agent chosen: nothing was installed");
            }
            return chosen;
        }
    }

    /** {@code s7 skills update}. */
    @Command(name = "update", description = "Update the skills that s7 installed to this version. It keeps a file that you "
            + "changed.")
    static final class Update extends Change {

        Update(Console console) {
            super(console);
        }

        @Override
        String action() {
            return "update";
        }

        @Override
        Installer.Outcome run(Target t, List<String> wanted, boolean overwrite, boolean dry) throws IOException {
            return Installer.install(t, Bundle.skills(), wanted, RootCommand.version(), true, overwrite, dry);
        }

        @Override
        List<Target> found(String where, Path base) {
            return installed(where, base);
        }
    }

    /** {@code s7 skills remove}. */
    @Command(name = "remove", description = "Remove the skills that s7 installed. It keeps a file that you changed, and never "
            + "touches another file.")
    static final class Remove extends Change {

        Remove(Console console) {
            super(console);
        }

        @Override
        String action() {
            return "remove";
        }

        @Override
        Installer.Outcome run(Target t, List<String> wanted, boolean overwrite, boolean dry) throws IOException {
            return Installer.remove(t, wanted, overwrite, dry);
        }

        @Override
        List<Target> found(String where, Path base) {
            return installed(where, base);
        }
    }
}
