package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.Dirs;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.config.SiteProfile;
import com.monindo.protocol.s7comm.cli.output.Table;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;

/** {@code s7 doctor}: checks of this computer, and of the way to each CPU of the site profile. */
@Command(name = "doctor", description = "Check the settings of this computer, the site profile, and the connection to each "
        + "CPU of the profile. It reads and changes nothing in a CPU.")
public final class DoctorCommand extends BaseCommand {

    /** The first Java with the functions that the password of recent firmware needs. */
    private static final int PASSWORD_JAVA = 25;

    @Mixin
    private CpuOptions options;

    private final Table table = new Table("CHECK", "RESULT", "DETAIL");
    private final List<Object> checks = new ArrayList<>();
    private int failed;

    /** Makes the command. */
    public DoctorCommand(Console console) {
        super(console);
    }

    private void check(String name, Supplier<String> run) {
        String detail;
        boolean ok = true;
        S7Exception why = null;
        try {
            detail = run.get();
        } catch (CliException | S7Exception | IllegalArgumentException e) {
            ok = false;
            why = e instanceof S7Exception s ? s : null;
            detail = e.getMessage();
            failed++;
        }
        table.row(name, ok ? "ok" : "fail", detail);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("check", name);
        m.put("ok", ok);
        m.put("detail", detail);
        if (why != null) {
            m.put("class", why.failureClass().name());
            m.put("hints", why.hints().stream().map(Enum::name).toList());
        }
        checks.add(m);
    }

    private static String state(Path dir) {
        try {
            SecureFiles.directories(dir);
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, dir + ": " + SecureFiles.reason(e));
        }
        if (!Files.isWritable(dir)) {
            throw new CliException(ExitCode.INTERNAL, dir + " is not writable: a change needs its audit trail there");
        }
        return dir.toString();
    }

    private static String java() {
        int version = Runtime.version().feature();
        return version + (version >= PASSWORD_JAVA ? "" : "; a password of an S7-1500 from firmware V3.1 or an S7-1200 from "
                + "V4.7 needs Java 25");
    }

    @Override
    public Integer call() {
        Dirs dirs = Dirs.of(console());
        check("java", DoctorCommand::java);
        check("state directory", () -> state(dirs.state()));
        check("configuration directory", () -> dirs.config() + (Files.isDirectory(dirs.config()) ? "" : " (not made yet)"));
        List<SiteProfile> found = new ArrayList<>();
        check("site profile", () -> {
            Optional<SiteProfile> p = options.profile(console());
            p.ifPresent(found::add);
            return p.map(x -> x.name() + ", " + x.cpus().size() + " CPU(s)").orElse("none; give --site, set S7_SITE, or choose one with 's7 site use'");
        });
        if (!found.isEmpty()) {
            check("changes", () -> SafetyGate.lock(console(), false, Optional.of(found.get(0)))
                    .map(r -> "refused, because " + r).orElse("asked before each one"));
            try (Connections all = new Connections(console(), options)) {
                for (String cpu : found.get(0).cpus().keySet()) {
                    check(cpu + " by address", () -> "PDU of " + CpuTarget.await(all.classic(cpu).client().connect())
                            .pduLength() + " octets");
                    if (all.usable(cpu)) {
                        check(cpu + " by name", () -> "session " + PlusSession.word(all.named(cpu).target().plus()
                                .security()));
                    }
                }
            }
        }
        Map<String, Object> d = document("doctor");
        d.put("checks", checks);
        emit(table, d);
        return code(failed, checks.size());
    }
}
