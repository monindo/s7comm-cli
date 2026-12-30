package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.output.Table;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 site}. */
@Command(name = "site", description = "Check a site profile, and show its CPUs and addresses. Without a profile: list the "
        + "profiles. The subcommands list, show, make, change and delete profiles, and set the default one. It connects to nothing.")
public final class SiteCommand extends BaseCommand {

    @Parameters(index = "0", arity = "0..1", paramLabel = "PROFILE", description = "The profile: its name, or the path of a "
            + "JSON file. Default: S7_SITE.")
    private String name;

    @Option(names = "--list", description = "List the profiles, also with S7_SITE in the environment.")
    private boolean list;

    /** Makes the command. */
    public SiteCommand(Console console) {
        super(console);
    }

    @Override
    public Integer call() throws IOException {
        if (list && name != null) {
            throw new CliException(ExitCode.USAGE, "--list goes without the name of a profile");
        }
        Optional<SiteProfile> profile = list ? Optional.empty() : CpuOptions.given(console(), name);
        if (profile.isEmpty()) {
            SiteCommands.ListSites all = new SiteCommands.ListSites(console());
            all.like(this);
            return all.call();
        }
        show(this, profile.get());
        return ExitCode.SUCCESS.code();
    }

    /** Writes a profile that is valid. */
    static void show(BaseCommand command, SiteProfile p) {
        Table table = new Table("CPU", "NAME", "ADDRESS OR VARIABLE", "AGENT");
        List<Object> cpus = new ArrayList<>();
        p.cpus().forEach((cpu, c) -> {
            table.row(cpu, "", c.host());
            List<Object> addresses = new ArrayList<>();
            c.addresses().forEach((n, a) -> {
                table.row(cpu, n, a, p.agentMayWrite(cpu, a) ? "write" : "read");
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", n);
                m.put("address", a.toString());
                m.put("agentMayWrite", p.agentMayWrite(cpu, a));
                addresses.add(m);
            });
            List<Object> variables = new ArrayList<>();
            c.plus().variables().forEach((n, v) -> {
                table.row(cpu, n, v, p.agentMayWrite(cpu, v) ? "write" : "read");
                variables.add(Map.of("name", n, "variable", v, "agentMayWrite", p.agentMayWrite(cpu, v)));
            });
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", cpu);
            m.put("host", c.host());
            m.put("byName", c.plus().usable());
            m.put("port", c.port().orElse(null));
            m.put("rack", c.rack().orElse(null));
            m.put("slot", c.slot().orElse(null));
            m.put("type", c.type().map(t -> t.name().toLowerCase(Locale.ROOT)).orElse(null));
            m.put("tsaps", c.tsaps().orElse(null));
            m.put("timeout", c.timeout().orElse(null));
            m.put("user", c.plus().user().orElse(null));
            m.put("addresses", addresses);
            m.put("variables", variables);
            cpus.add(m);
        });
        Map<String, Object> d = document("site");
        d.put("site", p.name());
        d.put("description", p.settings().description().orElse(null));
        d.put("timeout", p.settings().timeout().orElse(null));
        d.put("anomalyReports", p.settings().anomalyReports());
        d.put("readOnly", p.readOnly());
        d.put("cpus", cpus);
        d.put("agentWrites", p.agentWrites());
        command.emit(table, d);
    }
}
