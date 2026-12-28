package com.monindo.protocol.s7comm.cli.command;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.s7comm.client.ReadPlan;
import com.monindo.protocol.s7comm.client.S7Client;
import com.monindo.protocol.s7comm.client.plus.S7PlusClient;
import com.monindo.protocol.s7comm.client.plus.SymbolPlan;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Each function of the clients is in {@code probe}, in {@code probe-write}, or left out for a reason. */
class ProbeCoverageTest {

    /** Checked by {@code probe}. */
    private static final List<String> PROBE = List.of(
            "S7Client.connect()", "S7Client.read(S7Address)", "S7Client.readAll(List)", "S7Client.read(ReadPlan)",
            "S7Client.readOctets(S7Area,int,int,int)", "S7Client.watch(List,Duration,WatchListener)",
            "S7Client.subscribe(List,Duration,WatchListener)", "S7Client.readStatusList(int,int)", "S7Client.identity()",
            "S7Client.cpuState()", "S7Client.protection()", "S7Client.readClock()", "S7Client.countBlocks()",
            "S7Client.listBlocks(BlockType)", "S7Client.blockInfo(BlockType,int)", "S7Client.uploadBlock(BlockType,int)",
            "S7Client.authenticate(char[])", "S7Client.endAuthentication()", "S7Client.statistics()",
            "S7Client.Builder.rackSlot(int,int)", "S7Client.Builder.connectionType(ConnectionType)",
            "S7Client.Builder.tsaps(Tsap,Tsap)", "S7Client.Builder.limits(ClientLimits)",
            "S7Client.Builder.rangeReads(boolean)", "S7Client.Builder.anomalyReports(boolean)",
            "S7Client.Builder.diagnostics(DiagnosticListener)", "S7Client.Builder.port(int)", "ReadPlan.of(Collection)",
            "S7PlusClient.connect()", "S7PlusClient.readCertificate()", "S7PlusClient.dataBlocks()", "S7PlusClient.browse()",
            "S7PlusClient.browse(String,int)", "S7PlusClient.symbols()", "S7PlusClient.symbols(String)",
            "S7PlusClient.symbol(String)", "S7PlusClient.read(String)", "S7PlusClient.read(Symbol)",
            "S7PlusClient.readAll(List)", "S7PlusClient.read(SymbolPlan)", "S7PlusClient.read(S7Address)",
            "S7PlusClient.subscribe(List,Duration,SymbolListener)", "S7PlusClient.cpuState()", "S7PlusClient.identity()",
            "S7PlusClient.readClock()", "S7PlusClient.statistics()", "S7PlusClient.Builder.port(int)",
            "S7PlusClient.Builder.trustCertificate(String)", "S7PlusClient.Builder.weakestSecurity(SessionSecurity)",
            "S7PlusClient.Builder.cpuPublicKey(String)", "S7PlusClient.Builder.credentials(String,char[])",
            "S7PlusClient.Builder.limits(PlusLimits)", "S7PlusClient.Builder.sendChecksums(boolean)",
            "S7PlusClient.Builder.diagnostics(DiagnosticListener)", "SymbolPlan.of(List)");

    /** Checked by {@code probe-write}: the value before goes back. */
    private static final List<String> WRITE = List.of(
            "S7Client.write(S7Address,S7Value)", "S7Client.writeAll(List)", "S7Client.writeVerified(S7Address,S7Value)",
            "S7Client.Builder.allowSplitWrites(boolean)", "S7PlusClient.write(String,S7Value)",
            "S7PlusClient.write(Symbol,S7Value)", "S7PlusClient.writeVerified(String,S7Value)",
            "S7PlusClient.writeVerified(Symbol,S7Value)", "S7PlusClient.write(S7Address,S7Value)",
            "S7PlusClient.writeVerified(S7Address,S7Value)", "S7PlusClient.Builder.allowSplitWrites(boolean)");

    /** Checked by {@code probe-write}, each with an option of its own. */
    private static final List<String> ACTIONS = List.of("S7Client.setClock(LocalDateTime)", "S7Client.stop()",
            "S7Client.warmRestart()", "S7Client.coldRestart()", "S7PlusClient.setClock(Instant)", "S7PlusClient.stop()",
            "S7PlusClient.start()");

    /** Left out, each group for one reason. */
    private static final List<List<String>> EXCLUDED = List.of(
            // The same request as another function that is checked.
            List.of("S7Client.read(String)", "S7Client.write(String,S7Value)", "S7Client.writeVerified(String,S7Value)",
                    "S7Client.watch(ReadPlan,Duration,WatchListener)", "S7Client.Builder.profile(DeviceProfile)",
                    "S7PlusClient.Builder.password(char[])", "ReadPlan.builder(Collection)"),
            // They send no request of their own, or concern this computer only.
            List.of("S7Client.builder(String)", "S7Client.isConnected()", "S7Client.disconnect()",
                    "S7Client.await(CompletionStage)", "S7Client.close()", "S7Client.Builder.build()",
                    "S7Client.Builder.addressResolver(AddressResolver)", "S7Client.Builder.threads(ClientThreads)",
                    "S7Client.Builder.callbackExecutor(Executor)", "S7Client.Builder.reconnectDelay(Duration,Duration)",
                    "S7Client.Builder.reconnectJitter(double)", "S7Client.Builder.textCharset(Charset)",
                    "ReadPlan.addresses()", "ReadPlan.maxGap()", "ReadPlan.maxBlock()", "ReadPlan.forgetRefusals()",
                    "S7PlusClient.builder(String)", "S7PlusClient.isConnected()", "S7PlusClient.disconnect()",
                    "S7PlusClient.close()", "S7PlusClient.forgetSymbols()", "S7PlusClient.Builder.build()",
                    "S7PlusClient.Builder.addressResolver(AddressResolver)", "S7PlusClient.Builder.threads(ClientThreads)",
                    "S7PlusClient.Builder.callbackExecutor(Executor)",
                    "S7PlusClient.Builder.reconnectDelay(Duration,Duration)",
                    "S7PlusClient.Builder.reconnectJitter(double)", "S7PlusClient.Builder.textCharset(Charset)",
                    "SymbolPlan.symbols()"),
            // They need an event that the check cannot cause.
            List.of("S7Client.Builder.onModeTransition(Consumer)", "S7PlusClient.Builder.onProgramChange(Consumer)"),
            // The command keeps the default of the library, so that each lost answer is visible.
            List.of("S7Client.Builder.retryReads(boolean)"),
            // The person confirms one certificate. An authority trusts others.
            List.of("S7PlusClient.Builder.trustStore(KeyStore)", "S7PlusClient.Builder.verifyHost(boolean)"),
            // A write could go to another variable, or put a value that a program does not expect.
            List.of("S7PlusClient.Builder.allowUncheckedWrites(boolean)",
                    "S7PlusClient.Builder.allowNonFiniteWrites(boolean)", "S7Client.Builder.allowNonFiniteWrites(boolean)"));

    @Test
    void everyFunctionOfTheClientsHasALevelOrAReason() {
        TreeSet<String> known = new TreeSet<>(PROBE);
        known.addAll(WRITE);
        known.addAll(ACTIONS);
        EXCLUDED.forEach(known::addAll);
        assertThat(known).hasSize(PROBE.size() + WRITE.size() + ACTIONS.size()
                + EXCLUDED.stream().mapToInt(List::size).sum());
        TreeSet<String> real = Stream.of(S7Client.class, S7Client.Builder.class, S7PlusClient.class,
                S7PlusClient.Builder.class, ReadPlan.class, SymbolPlan.class).flatMap(c -> Arrays.stream(c.getDeclaredMethods()))
                .filter(m -> Modifier.isPublic(m.getModifiers()) && !m.isSynthetic()).map(ProbeCoverageTest::name)
                .collect(Collectors.toCollection(TreeSet::new));
        assertThat(known).isEqualTo(real);
    }

    private static String name(Method m) {
        String c = m.getDeclaringClass().getName();
        return c.substring(c.lastIndexOf('.') + 1).replace('$', '.') + "." + m.getName()
                + Arrays.stream(m.getParameterTypes()).map(Class::getSimpleName).collect(Collectors.joining(",", "(", ")"));
    }
}
