package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.mcp.McpTools;
import com.monindo.protocol.s7comm.docs.DocChecks;
import com.monindo.protocol.s7comm.docs.ModuleChecks;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The documents and the module of the command. */
class DocsTest {

    private static final Pattern OPTION = Pattern.compile("(--[a-z][a-z-]+)");

    private static String run(String... args) {
        StringWriter out = new StringWriter();
        PrintWriter o = new PrintWriter(out, true);
        Main.run(Console.of(o, o, false, q -> Optional.empty(), java.io.InputStream::nullInputStream, Map.of()), o, o, args);
        return out.toString();
    }

    /** The names of the commands in the output of {@code s7 describe}, without {@code s7}. */
    private static List<String> commands(Object described) {
        List<String> all = new ArrayList<>();
        for (Object c : (List<?>) ((Map<?, ?>) described).get("commands")) {
            String name = String.valueOf(((Map<?, ?>) c).get("command")).substring("s7 ".length());
            if (!name.equals("completion")) { // Its options come from picocli.
                all.add(name);
                all.addAll(commands(c));
            }
        }
        return all;
    }

    @Test
    void documentsAreConsistent() throws IOException {
        DocChecks.mandatoryDocumentsExistAndAreIndexed(List.of("README.md", "AGENTS.md", "NOTICE", "LICENSE",
                "CONTRIBUTING.md", "SECURITY.md", "docs/README.md", "docs/tutorials/read-your-first-value.md",
                "docs/tutorials/publish-a-value.md", "docs/explanation/safety.md", "docs/how-to/use-the-command.md",
                "docs/how-to/use-a-site-profile.md", "docs/how-to/use-the-page.md",
                "docs/how-to/connect-an-ai-agent.md", "docs/how-to/install-agent-skills.md",
                "docs/how-to/run-a-checkout-plan.md", "docs/how-to/survey-a-site.md", "docs/how-to/undo-a-change.md",
                "docs/how-to/run-serve-as-a-service.md", "docs/how-to/check-a-device.md", "docs/how-to/report-a-protocol-anomaly.md",
                "docs/reference/site-profiles.md", "docs/reference/commands.md", "docs/reference/output.md",
                "docs/reference/configuration.md", "docs/reference/limits.md", "docs/reference/mcp.md",
                "docs/reference/checkout-plan.md", "docs/reference/serve-configuration.md", "internal/README.md",
                "internal/s7comm/feature-matrix.md", "internal/s7comm/building.md",
                "internal/s7comm/knowledge-base-consumption.md", "internal/maintenance/DESIGN.md",
                "internal/maintenance/DEVICE_CHECKS.md",
                "internal/compliance/RESIDUAL_RISKS.md", "internal/security/THREAT_MODEL.md",
                "internal/security/ATTACK_SURFACE.md", "internal/security/SECURITY_DESIGN_DECISIONS.md",
                "internal/security/SECURITY_TEST_RESULTS.md"));
        DocChecks.linksAndPathsResolve();
        DocChecks.publicDocumentsStayPublic();
        DocChecks.changelogIsCurrent();
    }

    /** Every option of every command is in the reference page, and the page names no other option. */
    @Test
    void theReferenceHasEveryOption() throws Exception {
        String page = Files.readString(Path.of("docs/reference/commands.md"));
        java.util.Set<String> real = new java.util.TreeSet<>(List.of("--version", "--help"));
        List<String> commands = commands(JsonReader.readObject(run("describe")));
        assertThat(commands).contains("read", "plus write", "skills install");
        for (String command : commands) {
            assertThat(page).contains("## " + command + "\n");
            Matcher m = OPTION.matcher(run((command + " --help").split(" ")));
            while (m.find()) {
                real.add(m.group());
            }
        }
        java.util.Set<String> named = new java.util.TreeSet<>();
        Matcher m = OPTION.matcher(page);
        while (m.find()) {
            named.add(m.group());
        }
        assertThat(named).isEqualTo(real);
    }

    /** The page of the limits has the rows of the command, and no other one. */
    @Test
    void theLimitsAreThoseOfTheCommand() throws IOException {
        List<String> rows = Limits.ROWS.stream().map(r -> "| " + r.item() + " | " + r.value() + " | "
                + (r.range().isEmpty() ? "Fixed" : r.range()) + " |").toList();
        assertThat(Files.readAllLines(Path.of("docs/reference/limits.md")).stream().filter(l -> l.startsWith("| ")).skip(1))
                .containsExactlyElementsOf(rows);
    }

    /** Each tool is in the page of the tools. */
    @Test
    void theReferenceHasEveryTool() throws IOException {
        String page = Files.readString(Path.of("docs/reference/mcp.md"));
        for (McpTools.Tool t : java.util.stream.Stream.concat(McpTools.TOOLS.stream(), McpTools.WRITE_TOOLS.stream()).toList()) {
            assertThat(page).contains("| `" + t.name() + "` |");
        }
    }

    @Test
    void theModuleExportsNothing() throws IOException {
        assertThat(ModuleChecks.exports(ModuleChecks.descriptor("com.monindo.protocol.s7comm.cli"))).isEmpty();
    }
}
