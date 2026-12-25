package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.Symbol;
import java.util.List;
import java.util.concurrent.CompletionStage;

/** One value of a CPU, by address or by name. */
interface Point {

    /** The CPU. */
    Target target();

    /** The address, or the name of the variable. */
    String label();

    /** The number of elements. */
    int count();

    /** The value in the CPU. */
    S7Value read();

    /** The value of some words. */
    S7Value parse(List<String> words);

    /** The request that writes a value. Only {@link SafetyGate#send} may ask for it. */
    CompletionStage<Void> write(S7Value value);

    /** The change that writes a value. */
    SafetyGate.Change change(S7Value before, S7Value value);

    /** The text of a change. */
    default String text(S7Value before, S7Value value) {
        return "write " + label() + ", value " + ValueText.text(count(), value) + ", value before "
                + ValueText.text(count(), before);
    }

    /** The point of a name or an address of a CPU. */
    static Point of(Connections all, String cpu, String what, boolean byName) {
        if (!byName) {
            Connections.Classic c = all.classic(cpu);
            return new AddressPoint(c.target(), c.client(), c.target().address(what));
        }
        Connections.Named n = all.named(cpu);
        String variable = n.variables().getOrDefault(what, what);
        return new NamePoint(n.target(), n.client(), Snapshot.symbol(n.client(), variable).orElseThrow(
                () -> new CliException(ExitCode.USAGE, Text.oneLine(cpu) + " has no variable " + Text.oneLine(variable))));
    }
}

/** A value by address. */
record AddressPoint(Target target, S7Client client, S7Address address) implements Point {

    @Override
    public String label() {
        return address.toString();
    }

    @Override
    public int count() {
        return address.count();
    }

    @Override
    public S7Value read() {
        return CpuTarget.await(client.read(address));
    }

    @Override
    public S7Value parse(List<String> words) {
        return ValueText.parse(address, words);
    }

    @Override
    public CompletionStage<Void> write(S7Value value) {
        return client.write(address, value);
    }

    @Override
    public SafetyGate.Change change(S7Value before, S7Value value) {
        return new SafetyGate.Change(text(before, value), address, null, ValueText.json(address, before),
                ValueText.json(address, value));
    }
}

/** A value by name, over S7comm-plus. */
record NamePoint(Target target, S7PlusClient client, Symbol symbol) implements Point {

    @Override
    public String label() {
        return symbol.name();
    }

    @Override
    public int count() {
        return symbol.count();
    }

    @Override
    public S7Value read() {
        return CpuTarget.await(client.read(symbol.name()));
    }

    @Override
    public S7Value parse(List<String> words) {
        return ValueText.parse(symbol.name(), symbol.type(), symbol.count(), words);
    }

    @Override
    public CompletionStage<Void> write(S7Value value) {
        return client.write(symbol, value); // With another type now, the client writes nothing.
    }

    @Override
    public SafetyGate.Change change(S7Value before, S7Value value) {
        return new SafetyGate.Change(text(before, value), null, symbol, ValueText.json(count(), before),
                ValueText.json(count(), value));
    }
}
