package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.monindo.protocol.s7comm.ConnectionClosedException;
import com.monindo.protocol.s7comm.CpuState;
import com.monindo.protocol.s7comm.Delivery;
import com.monindo.protocol.s7comm.InstallerHint;
import com.monindo.protocol.s7comm.ReturnCode;
import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7TimeoutException;
import com.monindo.protocol.s7comm.S7Value;
import com.monindo.protocol.s7comm.client.ClientLimits;
import com.monindo.protocol.s7comm.client.ReadPlan;
import com.monindo.protocol.s7comm.client.ReadResult;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.WriteNotVerifiedException;
import com.monindo.protocol.s7comm.server.AccessPolicy;
import com.monindo.protocol.s7comm.server.RequestDecision;
import com.monindo.protocol.s7comm.server.RequestEvent;
import com.monindo.protocol.s7comm.server.S7Memory;
import com.monindo.protocol.s7comm.server.S7Server;
import com.monindo.protocol.s7comm.server.ServerLimits;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The client of the library against its server, with a handler that plays the faults of a CPU. */
@Timeout(30)
class ClientAndServerTest {

    private static final List<S7Address> LIST = List.of(S7Address.parse("DB1.DBW0:INT"), S7Address.parse("DB1.DBW2:INT"),
            S7Address.parse("DB1.DBW4:INT"));
    private final S7Memory memory = S7Memory.builder().dataBlock(1, 1_000).build();
    private final List<RequestEvent> requests = new CopyOnWriteArrayList<>();
    private volatile Function<RequestEvent, RequestDecision> decide = e -> RequestDecision.proceed();
    private S7Server server;

    private S7Client open(ServerLimits limits) throws IOException {
        server = S7Server.builder(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0)).memory(memory).limits(limits)
                .policy(AccessPolicy.builder().allowDataBlock(1).build()).requestHandler(e -> {
                    requests.add(e);
                    return CompletableFuture.completedFuture(decide.apply(e));
                }, Duration.ofSeconds(1)).build();
        server.start();
        return client();
    }

    private S7Client client() {
        ClientLimits d = ClientLimits.defaults();
        return S7Client.builder("127.0.0.1").port(server.address().getPort())
                .reconnectDelay(Duration.ZERO, Duration.ZERO).limits(new ClientLimits(d.parallelJobs(),
                d.queuedJobs(), Duration.ofMillis(300), Duration.ofSeconds(2), d.pduLength(), d.answerOctets())).build();
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private static <T> T get(CompletionStage<T> stage) {
        return stage.toCompletableFuture().orTimeout(10, TimeUnit.SECONDS).join();
    }

    private static S7Exception failure(CompletionStage<?> stage) {
        return (S7Exception) catchThrowable(() -> get(stage)).getCause();
    }

    private static RequestDecision refuse(RequestEvent e, java.util.function.Predicate<S7Address> bad) {
        return RequestDecision.codes(e.addresses().stream().map(a -> bad.test(a) ? ReturnCode.INVALID_ADDRESS
                : ReturnCode.SUCCESS).toList());
    }

    @Test
    void oneAddressIsRefused() throws IOException {
        decide = e -> refuse(e, a -> a.start() == 2);
        try (S7Client client = open(ServerLimits.defaults())) {
            assertThat(get(client.readAll(LIST))).extracting(ReadResult::isSuccess).containsExactly(true, false, true);
        }
    }

    @Test
    void aBlockIsRefusedAndItsPartsAreNot() throws IOException {
        decide = e -> refuse(e, a -> a.octets() > 2);
        ReadPlan plan = ReadPlan.of(LIST);
        try (S7Client client = open(ServerLimits.defaults())) {
            assertThat(get(client.read(plan))).allMatch(ReadResult::isSuccess);
            assertThat(requests).hasSize(2);
            assertThat(get(client.read(plan))).allMatch(ReadResult::isSuccess);
            assertThat(requests).hasSize(3);
            assertThat(requests.get(2).addresses()).hasSize(3);
        }
    }

    @Test
    void putAndGetAreOff() throws IOException {
        decide = e -> RequestDecision.error(0x8104);
        try (S7Client client = open(ServerLimits.defaults())) {
            S7Exception e = failure(client.read(LIST.get(0)));
            assertThat(e.hints()).containsExactly(InstallerHint.PUT_GET_OFF);
            assertThat(e.delivery()).isEqualTo(Delivery.ANSWERED);
        }
    }

    @Test
    void theServerIsSilentOrClosesTheConnection() throws IOException {
        S7Value v = S7Value.int16(5);
        try (S7Client client = open(ServerLimits.defaults())) {
            decide = e -> RequestDecision.silence();
            S7Exception silent = failure(client.write(LIST.get(0), v));
            assertThat(silent).isInstanceOf(S7TimeoutException.class);
            assertThat(silent.delivery()).isEqualTo(Delivery.UNKNOWN);
            decide = e -> RequestDecision.close();
            S7Exception closed = failure(client.write(LIST.get(0), v));
            assertThat(closed).isInstanceOf(ConnectionClosedException.class);
            assertThat(closed.delivery()).isEqualTo(Delivery.UNKNOWN);
            decide = e -> e.kind() == RequestEvent.Kind.READ ? RequestDecision.close() : RequestDecision.proceed();
            assertThat(failure(client.writeVerified(LIST.get(0), v))).isInstanceOf(WriteNotVerifiedException.class);
            assertThat(memory.get(LIST.get(0))).isEqualTo(v);
            assertThat(requests).hasSize(4);
        }
    }

    @Test
    void theServerAnnouncesAStop() throws Exception {
        CompletableFuture<CpuState> seen = new CompletableFuture<>();
        open(ServerLimits.defaults()).close();
        try (S7Client client = S7Client.builder("127.0.0.1").port(server.address().getPort())
                .onModeTransition(e -> seen.complete(e.state())).build()) {
            get(client.connect());
            server.announce(CpuState.STOP);
            assertThat(get(seen)).isEqualTo(CpuState.STOP);
            assertThat(get(client.cpuState())).isEqualTo(CpuState.STOP);
        }
    }

    @Test
    void theMessageLengthAndTheConnectionsHaveALimit() throws IOException {
        ServerLimits d = ServerLimits.defaults();
        ServerLimits small = new ServerLimits(1, 1, d.parallelJobs(), 240, d.subscriptions(), d.handshakeTimeout(),
                d.idleTimeout(), d.partialTimeout());
        List<S7Address> reals = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            reals.add(S7Address.parse("DB1.DBD" + 4 * i + ":REAL"));
        }
        try (S7Client client = open(small); S7Client second = client()) {
            assertThat(get(client.connect()).pduLength()).isEqualTo(240);
            assertThat(get(client.read(ReadPlan.of(reals)))).allMatch(ReadResult::isSuccess);
            assertThat(requests).hasSize(2);
            assertThat(failure(second.read(LIST.get(0))).delivery()).isEqualTo(Delivery.NOT_SENT);
            assertThat(requests).hasSize(2);
        }
    }
}
