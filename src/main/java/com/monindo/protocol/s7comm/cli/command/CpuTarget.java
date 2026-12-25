package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.Delivery;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7ErrorException;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7SymbolException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.client.ReadResult;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.SymbolResult;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletionStage;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Parameters;

/** A command that talks to one CPU. */
abstract class CpuTarget extends BaseCommand {

    @Parameters(index = "0", paramLabel = "HOST", description = "The CPU: its IP address, its host name, or its name in the "
            + "site profile.")
    private String host;

    @Mixin
    private CpuOptions options;

    private Target target;

    CpuTarget(Console console) {
        super(console);
    }

    final String host() {
        return host;
    }

    /** The CPU of the command line. */
    final Target target() {
        if (target == null) {
            target = options.target(console(), host);
        }
        return target;
    }

    /** An address of the command line: a name of the site profile, or an address. */
    final S7Address address(String text) {
        return target().address(text);
    }

    /** Waits for a result, and gives the failure of the library itself. */
    static <T> T await(CompletionStage<T> stage) {
        return S7Client.await(stage);
    }

    /** Reads addresses. A CPU that does not answer, or that refuses a whole message, stops the command. */
    static List<ReadResult> readAll(S7Client client, List<S7Address> addresses) {
        List<ReadResult> results = await(client.readAll(addresses));
        for (ReadResult r : results) {
            r.failure().filter(e -> e.delivery() != Delivery.ANSWERED || e instanceof S7ErrorException).ifPresent(e -> {
                throw e;
            });
        }
        return results;
    }

    /** Reads variables, as {@link #readAll}. A name that the CPU does not have fails alone. */
    static List<SymbolResult> readNames(S7PlusClient client, List<String> names) {
        List<SymbolResult> results = await(client.readAll(names));
        for (SymbolResult r : results) {
            r.failure().filter(e -> e.delivery() != Delivery.ANSWERED && !(e instanceof S7SymbolException)).ifPresent(e -> {
                throw e;
            });
        }
        return results;
    }

    /** Does the work of the command with an open client. */
    abstract int run(S7Client client) throws IOException, InterruptedException;

    @Override
    public Integer call() throws IOException, InterruptedException {
        try (S7Client client = target().builder().build()) {
            return run(client);
        }
    }
}
