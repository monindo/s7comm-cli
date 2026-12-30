package com.monindo.protocol.s7comm.cli.config;

import com.monindo.protocol.s7comm.ConnectionType;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.SessionSecurity;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A site profile: the CPUs of a plant, with their connection settings and the names of their addresses. The file is JSON.
 * An unknown key is a mistake, and stops the command.
 *
 * @param name     the name of the profile
 * @param readOnly whether every change is refused
 * @param cpus     the CPUs, by name
 * @param writable what an agent may write
 * @param writableVariables the variables that an agent may write, over S7comm-plus
 * @param settings what the profile says about itself, and the settings for all its CPUs
 */
public record SiteProfile(String name, boolean readOnly, Map<String, Cpu> cpus, List<Writable> writable,
        List<WritableVariable> writableVariables, Settings settings) {

    /** The schema of the file. */
    public static final String SCHEMA = "s7comm-site/1";
    private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,63}");

    /** The most characters of a description. */
    public static final int DESCRIPTION = 200;

    /**
     * What a profile says about itself, and the settings for all its CPUs.
     *
     * @param description    one line for a person, or empty
     * @param timeout        the time to wait for an answer, of each CPU without its own
     * @param anomalyReports whether to print a report when a CPU answers against the protocol
     */
    public record Settings(Optional<String> description, Optional<String> timeout, boolean anomalyReports) {
    }

    /**
     * One CPU. A setting that is empty has the default of the command.
     *
     * @param host      the IP address or the name of the host
     * @param port      the TCP port
     * @param rack      the rack
     * @param slot      the slot
     * @param type      the kind of connection
     * @param tsaps     the two TSAPs
     * @param timeout   the time to wait for an answer
     * @param plus      the settings of S7comm-plus
     * @param addresses the addresses, by name
     */
    public record Cpu(String host, Optional<Integer> port, Optional<Integer> rack, Optional<Integer> slot,
            Optional<ConnectionType> type, Optional<String> tsaps, Optional<String> timeout,
            Plus plus, Map<String, S7Address> addresses) {

        /** Copies the addresses. They stay in the order of the file. */
        public Cpu {
            addresses = Collections.unmodifiableMap(new LinkedHashMap<>(addresses));
        }
    }

    /**
     * The settings of S7comm-plus for one CPU.
     *
     * @param certificate     the SHA-256 of the certificate
     * @param weakestSecurity the weakest protection that a session may have
     * @param publicKey       the public key of a CPU without TLS
     * @param user            the user
     * @param variables       the names of variables in the CPU, by the name in the profile
     */
    public record Plus(Optional<String> certificate, Optional<SessionSecurity> weakestSecurity, Optional<String> publicKey,
            Optional<String> user, Map<String, String> variables) {

        /** Copies the names. They stay in the order of the file. */
        public Plus {
            variables = Collections.unmodifiableMap(new LinkedHashMap<>(variables));
        }

        /** Whether the profile says how to trust this CPU: without it, no command by name can open a session. */
        public boolean usable() {
            return certificate.isPresent() || weakestSecurity.filter(s -> s != SessionSecurity.TLS).isPresent();
        }
    }

    /**
     * One variable that an agent may write.
     *
     * @param cpu  the name of the CPU
     * @param text the variable as the file gives it: a name of the profile, or the name in the CPU
     * @param name the name in the CPU
     */
    public record WritableVariable(String cpu, String text, String name) {
    }

    /**
     * One address that an agent may write.
     *
     * @param cpu     the name of the CPU
     * @param text    the address as the file gives it: a name or an address
     * @param address the address
     */
    public record Writable(String cpu, String text, S7Address address) {
    }

    /** Copies the lists. They stay in the order of the file. */
    public SiteProfile {
        cpus = Collections.unmodifiableMap(new LinkedHashMap<>(cpus));
        writable = List.copyOf(writable);
        writableVariables = List.copyOf(writableVariables);
    }

    /** Whether an agent may write this address of this CPU. */
    public boolean agentMayWrite(String cpu, S7Address address) {
        return writable.stream().anyMatch(w -> w.cpu().equals(cpu) && w.address().equals(address));
    }

    /** What an agent may write, as the file gives it. */
    public List<String> agentWrites() {
        return Stream.concat(writable.stream().map(w -> w.cpu() + " " + w.text()),
                writableVariables.stream().map(w -> w.cpu() + " " + w.text())).toList();
    }

    /** Whether an agent may write this variable of this CPU. The name is the one that the CPU gives. */
    public boolean agentMayWrite(String cpu, String variable) {
        return writableVariables.stream().anyMatch(w -> w.cpu().equals(cpu) && w.name().equals(variable));
    }

    /**
     * Reads a profile.
     *
     * @param dirs the directories
     * @param site the name of a profile of {@link Dirs#sites()}, or the path of a file, with a separator or {@code .json}
     */
    public static SiteProfile load(Dirs dirs, String site) {
        boolean path = site.endsWith(".json") || site.contains("/") || site.contains("\\");
        if (!path && !NAME.matcher(site).matches()) {
            throw new CliException(ExitCode.USAGE, "not the name of a site profile: " + Text.oneLine(site));
        }
        Path file = path ? Path.of(site) : dirs.sites().resolve(site + ".json");
        String text;
        try {
            text = SecureFiles.read(file, Limits.MAX_CONFIG_BYTES);
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, "the site profile " + Text.oneLine(file.toString())
                    + " cannot be read: " + SecureFiles.reason(e));
        }
        String base = String.valueOf(file.getFileName());
        String name = base.endsWith(".json") ? base.substring(0, base.length() - 5) : base;
        try {
            return parse(name, text);
        } catch (JsonException | IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, "the site profile " + Text.oneLine(file.toString()) + ": "
                    + Text.oneLine(e.getMessage()));
        }
    }

    /** The names of the profiles in {@link Dirs#sites()}. */
    public static List<String> names(Dirs dirs) throws IOException {
        List<String> names = new ArrayList<>();
        if (Files.isDirectory(dirs.sites())) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(dirs.sites(), "*.json")) {
                files.forEach(f -> names.add(String.valueOf(f.getFileName()).replaceFirst("\\.json$", "")));
            }
        }
        Collections.sort(names);
        return names;
    }

    static SiteProfile parse(String name, String text) throws JsonException {
        Fields f = new Fields("", JsonReader.readObject(text));
        f.schema(SCHEMA);
        boolean readOnly = f.flag("readOnly", false);
        Settings settings = new Settings(f.text("description").map(SiteProfile::description), f.text("timeout").map(t ->
                timeout("timeout", t)), f.flag("anomalyReports", false));
        Map<String, Cpu> cpus = new LinkedHashMap<>();
        f.object("cpus").ifPresent(m -> m.all((cpu, value) -> cpus.put(name(m.path(), cpu), cpu(value))));
        List<Writable> writable = new ArrayList<>();
        List<WritableVariable> variables = new ArrayList<>();
        f.object("mcp").ifPresent(m -> {
            for (String entry : m.texts("writable")) {
                writable.add(writable(cpus, entry));
            }
            for (String entry : m.texts("writableVariables")) {
                String[] words = words(cpus, entry, "mcp.writableVariables needs the name of a CPU, a space, and the name of a "
                        + "variable: ");
                variables.add(new WritableVariable(words[0], words[1], cpus.get(words[0]).plus().variables()
                        .getOrDefault(words[1], words[1])));
            }
            m.end();
        });
        f.end();
        return new SiteProfile(name, readOnly, cpus, writable, variables, settings);
    }

    /**
     * Checks a name of a file of the command.
     *
     * @param path where the name is
     * @param name the name
     * @return the name
     * @throws IllegalArgumentException if it is not a name
     */
    public static String name(String path, String name) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException(path + ": a name starts with a letter, then letters, digits, _ . and -, 64 "
                    + "characters at most: " + name);
        }
        return name;
    }

    private static String description(String text) {
        if (text.length() > DESCRIPTION || text.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("description must be one line, " + DESCRIPTION + " characters at most");
        }
        return text;
    }

    /**
     * Checks a time to wait for an answer.
     *
     * @throws IllegalArgumentException if it is not 50ms to 1m
     */
    public static String timeout(String path, String text) {
        Duration d;
        try {
            d = ValueText.duration(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(path + " has a unit: 500ms, 5s", e);
        }
        if (d.compareTo(Limits.TIMEOUT_MIN) < 0 || d.compareTo(Limits.TIMEOUT_MAX) > 0) {
            throw new IllegalArgumentException(path + " must be 50ms to 1m");
        }
        return text;
    }

    private static Cpu cpu(Fields f) {
        String host = f.need("host");
        Map<String, S7Address> addresses = new LinkedHashMap<>();
        f.object("addresses").ifPresent(m -> {
            for (String key : m.keys()) {
                name(m.path(), key);
                if (address(key).isPresent()) {
                    throw new IllegalArgumentException(m.path() + ": a name must not be an address: " + key);
                }
                String text = m.text(key).orElse("");
                addresses.put(key, address(text).orElseThrow(() -> new IllegalArgumentException(m.path() + "." + key
                        + ": not an address: " + text)));
            }
        });
        Cpu cpu = new Cpu(host, f.integer("port", 0, 0xFFFF), f.integer("rack", 0, 0xFFFF), f.integer("slot", 0, 0xFFFF), f.text("type").map(t -> {
            try {
                return ConnectionType.valueOf(t.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(f.path() + ".type must be pg, op or basic", e);
            }
        }), f.text("tsaps"), f.text("timeout"), plus(f), addresses);
        f.end();
        return cpu;
    }

    private static Plus plus(Fields f) {
        Map<String, String> variables = new LinkedHashMap<>();
        f.object("variables").ifPresent(m -> {
            for (String key : m.keys()) {
                variables.put(name(m.path(), key), m.text(key).filter(t -> !t.isBlank()).orElseThrow(
                        () -> new IllegalArgumentException(m.path() + "." + key + ": the name of a variable is missing")));
            }
        });
        return new Plus(f.text("certificate").map(c -> {
            if (!c.replace(":", "").matches("[0-9A-Fa-f]{64}")) {
                throw new IllegalArgumentException(f.path() + ".certificate must be a SHA-256, 64 hexadecimal digits");
            }
            return c;
        }), f.text("weakestSecurity").map(t -> switch (t) {
            case "tls" -> SessionSecurity.TLS;
            case "session-key" -> SessionSecurity.SESSION_KEY;
            case "none" -> SessionSecurity.NONE;
            default -> throw new IllegalArgumentException(f.path() + ".weakestSecurity must be tls, session-key or none");
        }), f.text("publicKey"), f.text("user"), variables);
    }

    private static Optional<S7Address> address(String text) {
        try {
            return Optional.of(S7Address.parse(text));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static String[] words(Map<String, Cpu> cpus, String entry, String rule) {
        String[] words = entry.split(" ", 2);
        if (!cpus.containsKey(words[0]) || words.length < 2 || words[1].isBlank()) {
            throw new IllegalArgumentException(rule + entry);
        }
        return words;
    }

    private static Writable writable(Map<String, Cpu> cpus, String entry) {
        String[] words = words(cpus, entry, "mcp.writable needs the name of a CPU, a space, and an address or its name: ");
        S7Address a = cpus.get(words[0]).addresses().get(words[1]);
        return new Writable(words[0], words[1], a != null ? a : address(words[1]).orElseThrow(
                () -> new IllegalArgumentException("mcp.writable: not an address, nor the name of one: " + entry)));
    }
}
