package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.ReturnCode;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.diagnostics.DiagnosticEvent;
import com.monindo.protocol.s7comm.diagnostics.Statistics;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/** The memory and the server of a simulated CPU, for one protocol. Thread-safe. */
interface Cpu extends AutoCloseable {

    /** The longest time of a decision, less than the usual timeout of clients. */
    Duration DECISION = Duration.ofSeconds(2);

    /** Decides the writes of clients, and hears about them. */
    interface Gate {

        /**
         * Decides one write.
         *
         * @param client  the client
         * @param what    what it writes, for a person
         * @param why     why the values do not permit it, or empty
         * @param touched the values that it changes
         * @param line    more members for the audit file
         */
        ReturnCode decide(InetSocketAddress client, String what, Optional<String> why, List<ServeConfig.Item> touched,
                Map<String, Object> line);

        /** Hears about one value after the write: the members of its line in the output. */
        void stored(InetSocketAddress client, ServeConfig.Item item, Map<String, Object> line);
    }

    /** Changes a value. */
    void set(Place place, S7Value value);

    /** The current value. */
    S7Value get(Place place);

    /** The place whose value the file of the kept values has. */
    Place kept(Place place);

    /** Listens, and gives the lines about it for a person. */
    List<String> start(Gate gate, Consumer<DiagnosticEvent> events) throws IOException;

    /** The address that the server listens on. */
    InetSocketAddress address();

    /** The counters of the server. */
    Statistics statistics();

    @Override
    void close();
}
