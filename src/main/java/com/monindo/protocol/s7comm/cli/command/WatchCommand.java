package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.client.ReadResult;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.WatchListener;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code s7 watch}. */
@Command(name = "watch", description = "Show the values, then each change. One line for each change; with json, one document "
        + "on each line.")
public final class WatchCommand extends CpuTarget {

    @Parameters(index = "1..*", arity = "1..*", paramLabel = "ADDRESS", description = "The addresses with their types, or their names in "
            + "the site profile.")
    private List<String> addresses;

    @Option(names = "--interval", description = "The time between two reads. Default: ${DEFAULT-VALUE}.",
            defaultValue = "1s")
    private String interval;

    @Option(names = "--for", paramLabel = "DURATION", description = "Stop after this time. Default: ${DEFAULT-VALUE}.",
            defaultValue = "1h")
    private String duration;

    @Option(names = "--count", description = "Stop after this number of changes. Default: no limit.",
            defaultValue = "0")
    private int count;

    @Option(names = "--subscribe", description = "Ask the CPU to send the changes, instead of reading. Only "
            + "some CPUs have this service, for example an S7-400, and only for data blocks. The interval is then "
            + "rounded up to 100ms.")
    private boolean subscribe;

    /** Makes the command. */
    public WatchCommand(Console console) {
        super(console);
    }

    static Duration parse(String option, String text) {
        try {
            Duration d = ValueText.duration(text);
            if (d.isPositive()) {
                return d;
            }
        } catch (NumberFormatException e) {
            // The message below says it.
        }
        throw new CliException(ExitCode.USAGE, option + " needs a duration with a unit, for example 500ms, 2s or 5m");
    }

    @Override
    int run(S7Client client) throws InterruptedException {
        List<S7Address> parsed = addresses.stream().map(this::address).toList();
        Duration every = parse("--interval", interval);
        Duration length = parse("--for", duration);
        await(client.connect()); // A wrong address stops the command here.
        CountDownLatch end = new CountDownLatch(count > 0 ? count : 1);
        Map<S7Address, String> names = new HashMap<>();
        for (int i = 0; i < parsed.size(); i++) {
            names.put(parsed.get(i), Addresses.name(target(), addresses.get(i)));
        }
        WatchListener listener = new WatchListener() {
            @Override
            public void changed(ReadResult r) {
                if (count > 0 && end.getCount() == 0) {
                    return;
                }
                line(names.get(r.address()), r);
                if (count > 0) {
                    end.countDown();
                }
            }

            @Override
            public void failed(S7Exception failure) {
                console().note().accept("s7: " + Text.oneLine(failure.getMessage()));
            }
        };
        if (subscribe) {
            try {
                await(client.subscribe(parsed, every, listener));
            } catch (S7Exception e) {
                console().note().accept("s7: not every CPU can send the changes: try without --subscribe");
                throw e;
            }
        } else {
            client.watch(parsed, every, listener);
        }
        boolean all = end.await(length.toMillis(), TimeUnit.MILLISECONDS);
        if (!all && count > 0) {
            console().note().accept("s7: the time is over before " + count + " changes");
        }
        return ExitCode.SUCCESS.code();
    }

    private void line(String name, ReadResult r) {
        String time = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
        if (json()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("time", time);
            m.putAll(Addresses.json(name, r));
            console().data().accept(Json.write(m, false) + System.lineSeparator());
        } else {
            console().data().accept(time + "  " + (name == null ? r.address() : name) + "  " + Text.escape(Addresses.text(r))
                    + System.lineSeparator());
        }
    }
}
