package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.output.Table;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 site}. */
@Command(name = "site", description = "Check a site profile, and show its CPUs and addresses. Without a profile: list the "
        + "profiles. It connects to nothing.")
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
        Optional<SiteProfile> profile = list ? Optional.empty() : CpuOptions.profile(console(), name);
        if (profile.isEmpty()) {
            return list();
        }
        SiteProfile p = profile.get();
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
            m.put("addresses", addresses);
            m.put("variables", variables);
            cpus.add(m);
        });
        Map<String, Object> d = document("site");
        d.put("site", p.name());
        d.put("readOnly", p.readOnly());
        d.put("cpus", cpus);
        d.put("agentWrites", p.agentWrites());
        emit(table, d);
        return ExitCode.SUCCESS.code();
    }

    private Integer list() throws IOException {
        Dirs dirs = Dirs.of(console());
        List<String> names = SiteProfile.names(dirs);
        Table table = new Table("PROFILE");
        names.forEach(table::row);
        if (names.isEmpty()) {
            console().note().accept("s7: no profile in " + dirs.sites());
        }
        Map<String, Object> d = document("sites");
        d.put("directory", dirs.sites().toString());
        d.put("sites", names);
        emit(table, d);
        return ExitCode.SUCCESS.code();
    }
}
