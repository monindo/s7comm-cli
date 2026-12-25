package com.monindo.protocol.s7comm.cli.config;

import java.time.Duration;
import java.util.List;

/** The limits of the command. A limit that is reached is reported. {@link #ROWS} is what {@code s7 describe} shows. */
public final class Limits {

    /** The size of the audit trail before it starts a new file. */
    public static final long AUDIT_OCTETS = 10L << 20;
    /** The number of old files of the audit trail. */
    public static final int AUDIT_FILES = 5;
    /** The size of a site profile, a checkout plan or a configuration of {@code serve}. */
    public static final int MAX_CONFIG_BYTES = 1 << 20;
    /** The most steps of one checkout plan. */
    public static final int CHECKOUT_STEPS = 500;
    /** The longest time that a checkout step waits for a value. */
    public static final Duration CHECKOUT_WAIT = Duration.ofMinutes(1);
    /** The most CPUs of one survey. */
    public static final int SURVEY_CPUS = 256;
    /** The most values of one configuration of {@code serve}. */
    public static final int SERVE_VALUES = 1_000;
    /** The most octets that a source of {@code serve} gives. */
    public static final int MAX_SOURCE_BYTES = 64 << 10;
    /** The shortest period of a source. */
    public static final Duration SOURCE_PERIOD = Duration.ofSeconds(1);
    /** The longest time for the answer of an HTTP source. */
    public static final Duration SOURCE_TIMEOUT = Duration.ofSeconds(50);
    /** The most blocks of addresses in one list. */
    public static final int NETWORKS = 32;

    /**
     * One limit.
     *
     * @param item  what is limited
     * @param value the value, or the default
     * @param range what an option or a key can give; empty when the limit is fixed
     */
    public record Row(String item, String value, String range) {
    }

    /** The limits, in the order of the reference page. */
    public static final List<Row> ROWS = List.of(
            new Row("--timeout", "3s, or 5s with plus", "50ms to 1m"),
            new Row("size of a site profile, a checkout plan or a serve configuration", "1 MiB", ""),
            new Row("size of a snapshot file", "64 MiB", ""),
            new Row("size of the audit trail before a new file", "10 MiB, and 5 old files", ""),
            new Row("CPUs of one survey", "256", ""),
            new Row("steps of one checkout plan", "500", ""),
            new Row("within, in a checkout step", "0s", "0s to 1m"),
            new Row("values of one serve configuration", "1000", ""),
            new Row("every, in a serve source", "10s", "1s or more"),
            new Row("timeout, in a serve source", "5s", "1ms to 50s"),
            new Row("output of a serve source", "64 KiB", ""),
            new Row("entries of allowFrom, and of --metrics-allow-from", "32", ""),
            new Row("mcp: result before it goes to a file", "256 KiB", ""));

    private Limits() {
    }
}
