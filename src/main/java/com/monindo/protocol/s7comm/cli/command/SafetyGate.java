package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7SymbolException;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.client.plus.Symbol;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;
import picocli.CommandLine.Option;

/**
 * The only way to a change of a CPU: the read-only lock, the list of an agent, the dry run, the confirmation, then the
 * audit trail.
 */
final class SafetyGate {

    @Option(names = "--yes", description = "Send the change without a question. Necessary when no terminal can ask.")
    private boolean yes;

    @Option(names = "--dry-run", description = "Show the change, and do not send it.")
    private boolean dryRun;

    @Option(names = "--read-only", description = "Refuse every change. Also with S7_READ_ONLY=true in the environment, and "
            + "with readOnly in the site profile.")
    private boolean readOnly;

    @Option(names = "--audit-file", paramLabel = "FILE", description = "The audit trail: JSON lines for each change. Also "
            + "with S7_AUDIT_FILE in the environment. Default: audit.jsonl in the state directory.")
    private Path auditFile;

    /**
     * One change.
     *
     * @param text    what it does, with the values, on one line
     * @param address the address that it writes, or {@code null}
     * @param variable the variable that it writes over S7comm-plus, or {@code null}
     * @param before  the value before as JSON, or {@code null}
     * @param value   the value that it sends as JSON, or {@code null}
     */
    record Change(String text, S7Address address, Symbol variable, Object before, Object value) {

        /** Whether the profile lets an agent do it: never a change without an address or a variable. */
        boolean agentMay(SiteProfile site, String cpu) {
            return address != null && site.agentMayWrite(cpu, address)
                    || variable != null && site.agentMayWrite(cpu, variable.name());
        }
    }

    /** The values of S7_READ_ONLY that do not lock. Any other one locks: a mistake is safe. */
    private static final Set<String> OFF = Set.of("false", "False", "FALSE", "0", "no");

    /** Why every change of a run is refused, if it is. */
    static Optional<String> lock(Console console, boolean option, Optional<SiteProfile> site) {
        return console.lock().or(() -> option ? Optional.of("--read-only is given") : Optional.empty())
                .or(() -> console.env("S7_READ_ONLY").filter(v -> !OFF.contains(v))
                        .map(v -> "S7_READ_ONLY is set"))
                .or(() -> site.filter(SiteProfile::readOnly).map(p -> "the site profile is read-only"));
    }

    /** The file of the audit trail. */
    Path auditFile(Console console) {
        return auditFile != null ? auditFile : console.env("S7_AUDIT_FILE").map(Path::of)
                .orElseGet(() -> Dirs.of(console).audit());
    }

    /**
     * Asks before some changes of one CPU.
     *
     * @return false for a dry run: the caller must send nothing
     * @throws CliException if the changes are refused
     */
    boolean confirm(Console console, Target target, List<Change> changes) {
        return confirm(console, changes.stream().map(c -> new Planned(target, c)).toList());
    }

    /**
     * One change of one CPU.
     *
     * @param target the CPU
     * @param change the change
     */
    record Planned(Target target, Change change) {
    }

    /** As {@link #confirm(Console, Target, List)}, for changes of several CPUs: one question for all. */
    boolean confirm(Console console, List<Planned> planned) {
        for (Planned p : planned) {
            allowed(console, p.target(), p.change());
        }
        List<String> hosts = planned.stream().map(p -> Text.oneLine(p.target().name())).distinct().toList();
        String what = String.join("; ", planned.stream().map(p -> Text.oneLine(p.change().text())
                + (hosts.size() > 1 ? " on " + Text.oneLine(p.target().name()) : "")).toList());
        if (dryRun) {
            console.note().accept("dry run: would " + what);
            return false;
        }
        if (!yes) {
            Optional<Boolean> answer = console.confirm().ask(what + (hosts.size() > 1 ? "" : " on " + hosts.get(0))
                    + ". Send?");
            if (answer.isEmpty()) {
                throw refused("no terminal can confirm the change. Give --yes to confirm it, or --dry-run to see it");
            }
            if (!answer.get()) {
                throw new CliException(ExitCode.REFUSED, "not confirmed. Nothing was sent.");
            }
        }
        return true;
    }

    private void allowed(Console console, Target target, Change c) {
        Optional<String> lock = lock(console, readOnly, target.site());
        if (lock.isPresent()) {
            throw refused("read-only, because " + lock.get());
        }
        if (console.via() == Console.Via.MCP) {
            if (target.site().filter(p -> c.agentMay(p, target.name())).isEmpty()) {
                throw refused(c.variable() == null ? "mcp.writable of the site profile does not list this change"
                        : "mcp.writableVariables of the site profile does not list " + Text.oneLine(c.variable().name()));
            }
        }
    }

    private static CliException refused(String reason) {
        return new CliException(ExitCode.REFUSED, "refused: " + reason + ". Nothing was sent.");
    }

    /** Sends a change that {@link #confirm} accepted. The audit trail gets a line before it, and one with its result. */
    void send(Console console, String command, Target target, Change change, Supplier<CompletionStage<Void>> request) {
        audit(console, command, target, change, "asked"); // Without the line, there is no change.
        try {
            CpuTarget.await(request.get());
        } catch (S7Exception e) {
            audit(console, command, target, change, "failed: " + Text.oneLine(e.getMessage()));
            if (console.via() == Console.Via.CLI && e instanceof S7SymbolException s
                    && s.reason() == S7SymbolException.Reason.PROGRAM_NOT_CHECKED) {
                console.note().accept("s7: " + ProgramCheck.OPTION + " writes without this check");
            }
            throw e;
        }
        audit(console, command, target, change, "done");
    }

    private void audit(Console console, String command, Target target, Change change, String result) {
        Map<String, Object> line = AuditTrail.line(console, console.via().word());
        line.put("command", command);
        line.put("site", target.site().map(SiteProfile::name).orElse(null));
        line.put("host", target.name());
        line.put("connection", target.connection());
        line.put("change", Text.oneLine(change.text()));
        if (change.address() != null) {
            line.put("address", change.address().toString());
        }
        if (change.variable() != null) {
            line.put("variable", change.variable().name());
            line.put("type", change.variable().typeText());
        }
        if (change.address() != null || change.variable() != null) {
            line.put("before", change.before());
            line.put("value", change.value());
        }
        line.put("result", result);
        Path file = auditFile(console).toAbsolutePath();
        try {
            AuditTrail.append(file, line);
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, "the audit file " + Text.oneLine(file.toString())
                    + " cannot be written: " + SecureFiles.reason(e)
                    + (result.equals("asked") ? ". Nothing was sent." : ". The change was sent: " + result));
        }
    }
}
