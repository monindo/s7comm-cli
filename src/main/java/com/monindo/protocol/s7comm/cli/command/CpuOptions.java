package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.ConnectionType;
import com.monindo.protocol.s7comm.Tsap;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import picocli.CommandLine.Option;

/** The options of a command that talks to a CPU. An option replaces the setting of the site profile. */
final class CpuOptions {

    @Option(names = "--site", paramLabel = "PROFILE", description = "The site profile: its name, or the path of a JSON "
            + "file. It gives names to CPUs and addresses. Also with S7_SITE in the environment.")
    private String site;

    @Option(names = "--port", description = "The TCP port. Default: 102.")
    private Integer port;

    @Option(names = "--rack", description = "The rack of the CPU. Default: 0.")
    private Integer rack;

    @Option(names = "--slot", description = "The slot of the CPU: 1 for most S7-1200 and S7-1500, 2 for an S7-300. "
            + "Default: 1; probe and probe-write search it.")
    private Integer slot;

    @Option(names = "--type", description = "The kind of connection: pg, op or basic. Default: pg.")
    private ConnectionType type;

    @Option(names = "--tsaps", paramLabel = "LOCAL,REMOTE", description = "The two TSAPs, for example 03.00,02.00. They "
            + "replace the rack, the slot and the type.")
    private String tsaps;

    @Option(names = "--timeout", paramLabel = "DURATION", description = "The time to wait for an answer, for example "
            + "500ms or 5s. Default: 3s.")
    private String timeout;

    @Option(names = "--anomaly-reports", description = "Print a report, without values and addresses, when the CPU "
            + "answers against the protocol. You can send it to the project.")
    private boolean reports;

    /** The site profile of a run, if there is one. */
    static Optional<SiteProfile> profile(Console console, String option) {
        return Optional.ofNullable(option).or(() -> console.env("S7_SITE"))
                .map(s -> SiteProfile.load(Dirs.of(console), s));
    }

    /** The site profile of these options, if there is one. */
    Optional<SiteProfile> profile(Console console) {
        return profile(console, site);
    }

    /** The CPU of the profile, if there is one. An agent with a profile reaches no other. */
    static Optional<SiteProfile.Cpu> cpu(Console console, Optional<SiteProfile> profile, String host) {
        Optional<SiteProfile.Cpu> cpu = profile.map(p -> p.cpus().get(host));
        if (console.via() == Console.Via.MCP && profile.isPresent() && cpu.isEmpty()) {
            throw new CliException(ExitCode.REFUSED, "refused: the site profile has no CPU of this name, and an agent "
                    + "reaches only the CPUs of the profile");
        }
        return cpu;
    }

    Target target(Console console, String host) {
        Optional<SiteProfile> profile = profile(console, site);
        Optional<SiteProfile.Cpu> cpu = cpu(console, profile, host);
        if (console.via() == Console.Via.MCP && profile.isPresent() && (port != null || rack != null || slot != null)) {
            throw new CliException(ExitCode.REFUSED, "refused: the site profile gives the port, the rack and the slot, and "
                    + "an agent cannot replace them");
        }
        int p = pick(port, cpu.flatMap(SiteProfile.Cpu::port), 102);
        int r = pick(rack, cpu.flatMap(SiteProfile.Cpu::rack), 0);
        int s = pick(slot, cpu.flatMap(SiteProfile.Cpu::slot), 1);
        ConnectionType t = pick(type, cpu.flatMap(SiteProfile.Cpu::type), ConnectionType.PG);
        Tsap local = Tsap.DEFAULT_CALLING;
        Tsap remote = Tsap.of(t, r, s);
        // A rack, a slot or a type on the command line is more precise than the TSAPs of the profile.
        String pair = tsaps != null || rack != null || slot != null || type != null ? tsaps
                : cpu.flatMap(SiteProfile.Cpu::tsaps).orElse(null);
        if (pair != null) {
            String[] two = pair.split(",", -1);
            if (two.length != 2) {
                throw new CliException(ExitCode.USAGE, "the TSAPs are two values with a comma, for example 03.00,02.00");
            }
            local = Tsap.parse(two[0]);
            remote = Tsap.parse(two[1]);
        }
        return new Target(host, cpu.map(SiteProfile.Cpu::host).orElse(host), p, r, t, local, remote,
                timeout(pick(timeout, cpu.flatMap(SiteProfile.Cpu::timeout), "3s")), reports,
                cpu.map(SiteProfile.Cpu::addresses).orElse(Map.of()), profile, null);
    }

    /** Whether the command line or the profile says where the CPU is: then no search of the slot is necessary. */
    boolean placed(Console console, String host) {
        Optional<SiteProfile.Cpu> cpu = cpu(console, profile(console, site), host);
        return slot != null || tsaps != null || cpu.flatMap(SiteProfile.Cpu::slot).isPresent()
                || cpu.flatMap(SiteProfile.Cpu::tsaps).isPresent();
    }

    /** Whether the user wants the anomaly reports on the standard error too. */
    boolean reports() {
        return reports;
    }

    private static <T> T pick(T option, Optional<T> profile, T otherwise) {
        return option != null ? option : profile.orElse(otherwise);
    }

    static Duration timeout(String text) {
        Duration d;
        try {
            d = ValueText.duration(text);
        } catch (NumberFormatException e) {
            throw new CliException(ExitCode.USAGE, "the timeout has a unit: 500ms, 5s");
        }
        if (d.toMillis() < 50 || d.toMinutes() > 1) {
            throw new CliException(ExitCode.USAGE, "the timeout must be 50ms to 1m");
        }
        return d;
    }
}
