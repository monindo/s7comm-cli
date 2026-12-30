package com.monindo.protocol.s7comm.cli.ui;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.cli.args.Arguments;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.mcp.McpTools;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The files of the page: third-party files without a change, no dangerous construct, one place for the brand. */
class PageFilesTest {

    private static final Path ROOT = Path.of("src/main/resources/com/monindo/protocol/s7comm/cli/ui");

    private static List<Path> own() throws Exception {
        try (Stream<Path> all = Files.walk(ROOT)) {
            return all.filter(Files::isRegularFile).filter(p -> !p.startsWith(ROOT.resolve("vendor"))).toList();
        }
    }

    @Test
    void theThirdPartyFilesAreThoseOfTheManifest() throws Exception {
        List<String> named = new ArrayList<>(List.of("vendor/manifest.json"));
        for (Object c : (List<?>) JsonReader.readObject(Files.readString(ROOT.resolve("vendor/manifest.json"))).get("components")) {
            Map<?, ?> component = (Map<?, ?>) c;
            assertThat(Path.of("licenses", (String) component.get("licenceFile"))).exists();
            assertThat(Files.readString(Path.of("NOTICE"))).contains(component.get("name") + " " + component.get("version"));
            for (Object f : (List<?>) component.get("files")) {
                Map<?, ?> file = (Map<?, ?>) f;
                named.add((String) file.get("file"));
                assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(
                        ROOT.resolve((String) file.get("file")))))).isEqualTo(file.get("sha256"));
            }
        }
        try (Stream<Path> all = Files.list(ROOT.resolve("vendor"))) {
            assertThat(all.map(p -> ROOT.relativize(p).toString().replace('\\', '/'))).containsExactlyInAnyOrderElementsOf(named);
        }
    }

    @Test
    void theServerGivesEachFile() throws Exception {
        assertThat(own().stream().map(p -> ROOT.relativize(p).toString().replace('\\', '/')).filter(f -> !List.of("index.html",
                "refused.html", "enter.html", "icon.svg").contains(f))).allMatch(Assets.FILES::contains);
    }

    @Test
    void noFileHasADangerousConstruct() throws Exception {
        for (Path p : own()) {
            assertThat(Files.readString(p)).as(p.toString()).doesNotContain("innerHTML", "outerHTML", "insertAdjacentHTML", "v-html",
                    "document.write", "eval(", "Function(", "javascript:", "template:", "unsafe-", "<a ", "h('a'", "srcdoc");
        }
    }

    @Test
    void onlyTheBrandFileHasColoursAndTheName() throws Exception {
        for (Path p : own()) {
            if (!p.endsWith("brand.json")) {
                assertThat(Files.readString(p)).as(p.toString()).doesNotContain("Monindo").doesNotContainPattern(
                        "#[0-9a-fA-F]{6}\\b|#[0-9a-fA-F]{3}\\b|rgba?\\([0-9]");
            }
        }
    }

    /** An operation of the page gives nothing to an agent. */
    @Test
    void theToolsOfAnAgentAreTheSame() {
        assertThat(McpTools.TOOLS.stream().map(McpTools.Tool::name)).containsExactly("list_cpus", "slots", "info", "read", "watch",
                "blocks", "clock", "snapshot", "session_info", "list_variables", "read_variables", "watch_variables",
                "snapshot_variables");
        assertThat(McpTools.WRITE_TOOLS.stream().map(McpTools.Tool::name)).containsExactly("write", "write_variable");
    }

    private static Map<String, Object> describe() throws Exception {
        java.io.StringWriter out = new java.io.StringWriter();
        java.io.PrintWriter o = new java.io.PrintWriter(out, true);
        com.monindo.protocol.s7comm.cli.Main.run(com.monindo.protocol.s7comm.cli.Console.of(o, o, false, q -> java.util.Optional.empty(),
                java.io.InputStream::nullInputStream, Map.of()), o, o, "describe");
        return JsonReader.readObject(out.toString());
    }

    /** Each operation that can change a CPU may do so, and none takes a path or an answer. */
    @Test
    void theOperationsAreThoseOfTheCommand() throws Exception {
        Map<String, Boolean> changes = new java.util.HashMap<>();
        collect(describe(), changes);
        for (Operations.Operation op : Operations.ALL) {
            String command = "s7 " + String.join(" ", op.command());
            assertThat(changes).containsKey(command);
            if (op.mode() == Operations.Mode.READ) {
                assertThat(!changes.get(command) || op.name().equals("clock")).as(op.name()).isTrue();
            } else if (op.mode() == Operations.Mode.PLAN) {
                assertThat(changes.get(command)).as(op.name()).isTrue();
            }
            // A profile can get a lock from the page. No option takes one away, and no task chooses its own lock.
            boolean file = op.name().equals("site-add") || op.name().equals("site-set");
            assertThat(op.args().stream().flatMap(a -> a.option().stream()).filter(o -> !file || !o.equals("--read-only"))).noneMatch(o -> o.equals("--yes") || o.startsWith("--confirm")
                    || List.of("--file", "--site", "--audit-file", "--dir", "--dry-run", "--read-only").contains(o));
            assertThat(op.args()).noneMatch(a -> a.required() && a.option().isPresent());
        }
        assertThat(Operations.ALL.stream().map(Operations.Operation::name)).doesNotHaveDuplicates();
    }

    /** What the page leaves out, with its reason. */
    private static final Map<String, String> EXCEPTIONS = Map.ofEntries(
            Map.entry("--help", "the view Settings shows the reference of the commands"),
            Map.entry("--output", "the views need JSON"), Map.entry("--yes", "the page always asks"),
            Map.entry("--dry-run", "the page shows each change before it asks"),
            Map.entry("--confirm-set-clock", "the page always asks"), Map.entry("--confirm-stop", "the page always asks"),
            Map.entry("--confirm-warm-restart", "the page always asks"), Map.entry("--confirm-cold-restart", "the page always asks"),
            Map.entry("--dir", "the browser never names a path"));

    /** Each command and each option has its place in the page, or a reason to have none. */
    @Test
    void thePageCoversEachCommandAndEachOption() throws Exception {
        java.util.Set<String> wanted = new java.util.TreeSet<>();
        arguments(describe(), wanted);
        Map<String, Object> table;
        try (java.io.InputStream in = PageFilesTest.class.getResourceAsStream("coverage.json")) {
            table = JsonReader.readObject(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
        java.util.Set<String> covered = new java.util.TreeSet<>();
        for (Object o : (List<?>) table.get("rows")) {
            String command = (String) ((List<?>) o).get(0);
            String argument = (String) ((List<?>) o).get(1);
            covered.add(command + " " + argument);
            List<Operations.Operation> ops = Operations.ALL.stream().filter(x -> String.join(" ", x.command()).equals(command)).toList();
            boolean option = argument.startsWith("--");
            boolean there = switch ((String) ((List<?>) o).get(2)) {
                case "control", "connection", "upload" -> !ops.isEmpty() && (!option || ops.stream().anyMatch(x -> x.fixed().contains(argument)
                        || x.args().stream().anyMatch(a -> a.option().equals(java.util.Optional.of(argument)))));
                case "download" -> ops.stream().anyMatch(x -> x.outputs().stream().anyMatch(f -> f.option().equals(option ? argument : "")));
                case "session" -> argument.equals("FILE") || wanted.contains("ui " + argument);
                case "exception" -> EXCEPTIONS.containsKey(argument) || List.of("ui", "mcp", "completion", "site show").contains(command);
                default -> false;
            };
            assertThat(there).as(command + " " + argument).isTrue();
        }
        assertThat(covered).containsExactlyElementsOf(wanted);
    }

    private static void arguments(Map<?, ?> command, java.util.Set<String> found) {
        for (Object o : (List<?>) command.get("commands")) {
            Map<?, ?> c = (Map<?, ?>) o;
            String name = ((String) c.get("command")).substring(3);
            ((List<?>) c.get("parameters")).forEach(p -> found.add(name + " " + ((Map<?, ?>) p).get("label")));
            ((List<?>) c.get("options")).forEach(p -> {
                List<?> names = (List<?>) ((Map<?, ?>) p).get("names");
                found.add(name + " " + names.get(names.size() - 1));
            });
            arguments(c, found);
        }
    }

    /** The scripts of the page use each operation and each argument: nothing of the table is without a control. */
    @Test
    void theScriptsUseEachOperationAndArgument() throws Exception {
        StringBuilder all = new StringBuilder();
        for (Path p : own()) {
            all.append(Files.readString(p));
        }
        for (Operations.Operation op : Operations.ALL) {
            assertThat(all).as(op.name()).contains("'" + op.name() + "'");
            op.args().forEach(a -> assertThat(all).as(op.name() + " " + a.name()).containsPattern("\\b" + a.name() + "\\b"));
        }
    }

    private static void collect(Map<?, ?> command, Map<String, Boolean> changes) {
        for (Object c : (List<?>) command.get("commands")) {
            changes.put((String) ((Map<?, ?>) c).get("command"), (Boolean) ((Map<?, ?>) c).get("changesCpu"));
            collect((Map<?, ?>) c, changes);
        }
    }
}
