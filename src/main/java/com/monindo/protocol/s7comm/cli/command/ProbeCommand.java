package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.Stop;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 probe}: checks everything that reads, and writes a report. */
@Command(name = "probe", description = "Check how the command works with one CPU, over S7comm and S7comm-plus, and write a "
        + "report. It changes no value and no configuration. Without --slot or --tsaps, it searches the slot. Use it on a test bench, not on an installation in production. The "
        + "report holds the address, the names and the values of the CPU. The command sends it to nobody.")
public final class ProbeCommand extends BaseCommand {

    /** The most addresses, and the most names, of one run. */
    static final int MOST = 50;

    @Parameters(index = "0", paramLabel = "HOST", description = "The CPU: its IP address, its host name, or its name in the "
            + "site profile.")
    private String host;

    @Parameters(index = "1..*", arity = "0..*", paramLabel = "ADDRESS", description = "Addresses to read, with their types, "
            + "or their names in the site profile. Without one, the command reads one octet of M, I and Q.")
    private List<String> addresses = new ArrayList<>();

    @Option(names = "--address", paramLabel = "ADDRESS", description = "The same as an address after the host. Can be repeated.")
    private List<String> more = new ArrayList<>();

    @Option(names = "--name", paramLabel = "NAME", description = "A variable to read over S7comm-plus. Can be repeated. "
            + "Default: at most 20 variables that the command chooses.")
    private List<String> names = new ArrayList<>();

    @Option(names = "--no-subscribe", description = "Leave out the subscriptions. They are a temporary state in the CPU, for "
            + "a few seconds.")
    private boolean noSubscribe;

    @Option(names = "--classic-password", description = "Also check the password of S7comm, from S7_PASSWORD in the "
            + "environment. S7comm does not protect it: everybody on the network can read it.")
    private boolean password;

    @Option(names = "--file", paramLabel = "FILE", description = "The file of the report. Default: probe-<date>-<id>.json in "
            + "the working directory.")
    private Path file;

    @Mixin
    private CpuOptions options;

    @Mixin
    private ProbeSession session;

    /** Makes the command. */
    public ProbeCommand(Console console) {
        super(console);
    }

    @Override
    public Integer call() {
        addresses.addAll(more);
        if (addresses.size() > MOST || names.size() > MOST) {
            throw new CliException(ExitCode.USAGE, "at most " + MOST + " addresses and " + MOST + " names");
        }
        Target target = options.target(console(), host);
        List<S7Address> parsed = addresses.stream().map(target::address).distinct().toList();
        Target plus = session.target(target);
        // A wrong setting of S7comm-plus stops the command before the first request, and before there is a file.
        plus.plus().builder(console(), plus.host(), plus.port(), plus.timeout(), false);
        try (ProbeRun run = new ProbeRun(console(), "probe", target.host() + ":" + target.port(), options.reports(target.site()));
                Stop stop = new Stop(console(), Duration.ofSeconds(10), "stopping: the report comes");
                ProbeLink link = new ProbeLink(console(), run, target)) {
            run.setting("subscribe", !noSubscribe);
            link.openClassic(options.placed(console(), host));
            stop.hold(); // A subscription ends before the process does.
            if (link.classic() != null) {
                new ProbeClassic(run, link, stop).all(parsed, !noSubscribe, password, console());
            }
            Path out = run.file(file);
            if (link.classic() != null) {
                early(run, out); // The question about the certificate can wait long, and Ctrl+C can end it.
            }
            if (stop.requested()) {
                run.notRun(ProbeRun.PLUS, "all checks of S7comm-plus", "the run was stopped");
            } else {
                link.openPlus(plus);
            }
            link.reached();
            if (link.plus() != null) {
                new ProbePlus(run, link, stop).all(names.stream().map(n -> ProbeSession.variable(target, n)).distinct()
                        .toList(), parsed, !noSubscribe);
            }
            run.complete(true);
            Map<String, Object> report = run.document("s7comm-probe/1", Map.of());
            CliException failure = null;
            try {
                ProbeRun.write(out, report);
            } catch (CliException e) {
                failure = e; // The results still go to the standard output.
            }
            Map<String, Object> d = document("probe");
            d.put("schema", "s7comm-cli/probe/2"); // The first one was the search of the slot.
            d.put("file", failure == null ? out.toString() : null);
            d.put("report", report);
            emit(run.table(), d);
            if (failure != null) {
                throw failure;
            }
            run.end(out);
            return (run.has(ProbeRun.FAIL) || run.has(ProbeRun.NO_ANSWER) ? ExitCode.PARTIAL : ExitCode.SUCCESS).code();
        }
    }

    /** Writes what the run knows already. A failure comes again at the end. */
    private void early(ProbeRun run, Path out) {
        run.complete(false);
        try {
            ProbeRun.write(out, run.document("s7comm-probe/1", Map.of()));
        } catch (CliException e) {
            console().note().accept("s7: " + e.getMessage());
        }
    }
}
