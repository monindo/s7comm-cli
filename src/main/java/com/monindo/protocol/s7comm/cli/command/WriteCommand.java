package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.MalformedMessageException;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.ReadResult;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.WriteNotVerifiedException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code s7 write}. */
@Command(name = "write", description = "Write one address. It reads the value before, asks for a confirmation, writes, and "
        + "reads the value again. A negative value goes after --.")
public final class WriteCommand extends ChangeCommand {

    @Parameters(index = "1", paramLabel = "ADDRESS", description = "The address with its type, for example DB1.DBW8:INT, or its "
            + "name in the site profile.")
    private String address;

    @Parameters(index = "2..*", arity = "1..*", paramLabel = "VALUE", description = "The value; one for each element of an "
            + "array.")
    private List<String> values;

    /** Makes the command. */
    public WriteCommand(Console console) {
        super(console);
    }

    /**
     * The value in the CPU. Octets that are not a value of the type are no reason to stop: the write can repair them. Any
     * other failure stops the command.
     */
    private static ReadResult current(S7Client client, S7Address a) {
        ReadResult r = readAll(client, List.of(a)).get(0);
        if (!r.isSuccess() && !(r.failure().orElseThrow() instanceof MalformedMessageException)) {
            throw r.failure().orElseThrow();
        }
        return r;
    }

    private static String text(ReadResult r) {
        return r.isSuccess() ? ValueText.text(r.address(), r.value()) : "(not a valid " + r.address().type() + ")";
    }

    private static Object json(ReadResult r) {
        return r.isSuccess() ? ValueText.json(r.address(), r.value()) : null;
    }

    @Override
    int run(S7Client client) {
        S7Address a = address(address);
        S7Value value = ValueText.parse(a, values);
        ReadResult before = current(client, a);
        String change = "write " + a + ", value " + ValueText.text(a, value) + ", value before " + text(before);
        AtomicReference<S7Value> after = new AtomicReference<>();
        AtomicReference<WriteNotVerifiedException> other = new AtomicReference<>();
        // The CPU confirmed a write that is not verified: for the audit trail, it is done.
        if (!change("write", new SafetyGate.Change(change, a, null, json(before), ValueText.json(a, value)),
                () -> client.writeVerified(a, value).thenAccept(after::set).exceptionallyCompose(failure -> {
                    if (failure.getCause() instanceof WriteNotVerifiedException e) {
                        other.set(e);
                        e.readBack().ifPresent(after::set);
                        return CompletableFuture.completedFuture(null);
                    }
                    return CompletableFuture.failedFuture(failure.getCause());
                }))) {
            return ExitCode.SUCCESS.code();
        }
        if (other.get() != null && other.get().readBackOctets().isEmpty()) {
            throw other.get();
        }
        S7Value held = after.get();
        Map<String, Object> d = document("write");
        d.put("host", host());
        d.put("address", a.toString());
        d.put("before", json(before));
        d.put("sent", ValueText.json(a, value));
        d.put("after", held == null ? null : ValueText.json(a, held));
        d.put("verified", other.get() == null);
        emit(new Table("ADDRESS", "BEFORE", "SENT", "AFTER").row(a, text(before), ValueText.text(a, value),
                held == null ? "(not a valid " + a.type() + ")" : ValueText.text(a, held)), d);
        if (other.get() != null) {
            console().note().accept("s7: the value after the write is another one: the program of the CPU can have "
                    + "changed it");
        }
        return ExitCode.SUCCESS.code();
    }
}
