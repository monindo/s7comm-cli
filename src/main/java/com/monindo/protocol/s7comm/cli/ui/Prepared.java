package com.monindo.protocol.s7comm.cli.ui;

import com.monindo.protocol.s7comm.cli.args.Arguments;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * One request of the page as the arguments of a command. The page gives identifiers and numbers in place of files, and this class
 * puts the paths of the server there. Immutable.
 *
 * @param cpu    the CPU of the request, or {@code null}
 * @param args   the arguments of the command
 * @param line   the same command for a terminal, with names in place of paths
 * @param places the files and directories that the command writes
 */
record Prepared(String cpu, List<String> args, String line, List<Path> places) {

    private static final Pattern PLAIN = Pattern.compile("[A-Za-z0-9_./:=@%+,-]+");
    private static final Pattern PROFILE = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,63}");

    /** Copies the lists. */
    Prepared {
        args = List.copyOf(args);
        places = List.copyOf(places);
    }

    /**
     * Checks a request and prepares its command.
     *
     * @param operation the operation
     * @param given     the arguments of the request, or {@code null}
     * @param job       the identifier of the job
     * @param session   the settings of the start
     * @param site      the open site
     * @param files     the files of the run
     * @param trusted   gives the certificate that the person trusts for a CPU
     * @throws IllegalArgumentException if an argument is not valid
     */
    static Prepared of(Operations.Operation operation, Object given, String job, UiSession session, OpenSite site,
            SessionFiles files, Trust trusted) throws IOException {
        if (given != null && !(given instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("the arguments must be an object");
        }
        Map<Object, Object> real = new HashMap<>(given == null ? Map.of() : (Map<?, ?>) given);
        String cpu = real.get("cpu") instanceof String s ? s : null;
        List<Operations.Output> outputs = operation.outputs().stream()
                .filter(o -> o.only().isEmpty() || Boolean.TRUE.equals(real.get(o.only()))).toList();
        operation.outputs().forEach(o -> real.remove(o.only()));
        session(operation, cpu, real, session, site, trusted);
        Map<Object, Object> shown = new HashMap<>(real);
        for (String name : Operations.FILES) {
            if (real.containsKey(name)) {
                SessionFiles.Item f = files.find(real.get(name)).orElseThrow(() -> new IllegalArgumentException("'" + name
                        + "': this file is not kept any more: choose it again"));
                real.put(name, f.path().toString());
                shown.put(name, f.name());
            }
        }
        if (real.containsKey(Operations.CONFIG)) {
            if (!(real.get(Operations.CONFIG) instanceof Long n) || n < 0 || n >= session.configs().size()) {
                throw new IllegalArgumentException("'config': give the number of a configuration of --serve-config");
            }
            Path config = session.configs().get(n.intValue());
            real.put(Operations.CONFIG, config.toString());
            shown.put(Operations.CONFIG, String.valueOf(config.getFileName()));
        }
        if (real.get(Operations.PROFILE) != null && !(real.get(Operations.PROFILE) instanceof String p
                && PROFILE.matcher(p).matches())) {
            throw new IllegalArgumentException("'profile': give the name of a site profile");
        }
        List<String> realOut = new ArrayList<>();
        List<String> shownOut = new ArrayList<>();
        List<Path> places = new ArrayList<>();
        for (Operations.Output o : outputs) {
            Path place = o.kept() ? files.kept().resolve(job.substring(0, 12) + "-" + o.name())
                    : o.name().isEmpty() ? files.directory(job).resolve("files") : files.directory(job).resolve(o.name());
            places.add(place);
            realOut.add(o.option().isEmpty() ? place.toString() : o.option() + "=" + place);
            String name = o.name().isEmpty() ? "snapshots" : o.name();
            shownOut.add(o.option().isEmpty() ? name : o.option() + "=" + name);
        }
        return new Prepared(cpu, line(operation, real, realOut, true), text(operation, line(operation, shown, shownOut, false),
                site.profile(), real.containsKey(Operations.PROFILE)), places);
    }

    /** Gives the certificate that the person trusts for a CPU. */
    @FunctionalInterface
    interface Trust {
        Optional<String> of(String cpu, Object port);
    }

    /** Adds what the start of the page and the person fixed, where the request does not say it. */
    private static void session(Operations.Operation operation, String cpu, Map<Object, Object> real, UiSession session,
            OpenSite site, Trust trusted) {
        if (operation.knows("timeout")) {
            site.timeout().ifPresent(t -> real.putIfAbsent("timeout", t));
        }
        if (operation.knows("anomalyReports") && site.reports()) {
            real.putIfAbsent("anomalyReports", true);
        }
        Object authority = real.remove(Operations.AUTHORITY);
        if (authority != null) {
            if (!Boolean.TRUE.equals(authority) || !operation.knows(Operations.AUTHORITY) || session.authority().isEmpty()) {
                throw new IllegalArgumentException("'authority': the page was started without --ca");
            }
            real.put(Operations.AUTHORITY, session.authority().get().toString());
        } else if (operation.knows(Operations.AUTHORITY) && !real.containsKey(Operations.CERTIFICATE) && cpu != null) {
            trusted.of(cpu, real.get("port")).ifPresent(c -> real.put(Operations.CERTIFICATE, c));
        }
    }

    private static List<String> line(Operations.Operation o, Map<Object, Object> given, List<String> outputs, boolean format) {
        Arguments.Call call = Arguments.call(o.name(), o.args(), given);
        List<String> options = new ArrayList<>(o.fixed());
        options.addAll(call.options());
        List<String> positionals = new ArrayList<>(call.positionals());
        for (String out : outputs) {
            (out.startsWith("--") ? options : positionals).add(out);
        }
        List<String> all = Arguments.commandLine(o.command(), new Arguments.Call(options, positionals), "json");
        if (!format || o.format() == Operations.Format.TEXT || o.format() == Operations.Format.DOCUMENT) {
            all.remove("--output=json");
        }
        return all;
    }

    /** The command line that does the same in a terminal, for a person who wants to copy it. */
    static String text(Operations.Operation operation, List<String> args, String profile, boolean named) {
        List<String> all = new ArrayList<>(args);
        if (profile != null && operation.name().equals("site")) {
            if (!named && !all.contains("--list")) {
                all.add(profile);
            }
        } else if (profile != null && (operation.knows("timeout") || operation.name().equals("undo"))) {
            all.add(operation.command().size(), "--site=" + profile);
        }
        StringBuilder sb = new StringBuilder("s7");
        for (String a : all) {
            String quoted = "'" + a.replace("'", "'\\''") + "'";
            sb.append(' ').append(PLAIN.matcher(a).matches() ? a : quoted);
        }
        return sb.toString();
    }
}
