package com.monindo.protocol.s7comm.cli.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.Question;
import com.monindo.protocol.s7comm.cli.Stop;
import com.monindo.protocol.s7comm.cli.config.Limits;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The operations of the page as jobs: limits, plans, stop and events. No CPU is necessary. */
@Timeout(30)
class JobsTest {

    @TempDir
    private static Path dir;

    private static Question question(String text) {
        return new Question(Question.Kind.CHANGE, text, List.of(new Question.Item("a", text, "x", 1L, 2L)), null);
    }

    private final SessionFiles files = new SessionFiles(dir, Jobs::random);
    private final Semaphore free = new Semaphore(0);
    private final AtomicInteger running = new AtomicInteger();
    private final AtomicInteger sent = new AtomicInteger();
    private final AtomicInteger sending = new AtomicInteger();
    private final AtomicInteger mostSending = new AtomicInteger();
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
    private final List<String> trace = new CopyOnWriteArrayList<>();
    private final Clock clock = new Clock() {
        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };
    private volatile String question = "write 1";
    private final Jobs jobs = new Jobs((args, change, confirmer, stop, out, err) -> {
        if (change) {
            if (!confirmer.ask(question(question)).orElse(false)) {
                err.println("s7: not confirmed. Nothing was sent.");
                return 5;
            }
            mostSending.accumulateAndGet(sending.incrementAndGet(), Math::max);
            free.acquireUninterruptibly();
            sending.decrementAndGet();
            sent.incrementAndGet();
            return 0;
        }
        running.incrementAndGet();
        try {
            free.acquire();
        } catch (InterruptedException e) {
            err.println("s7: interrupted");
            return 1;
        } finally {
            running.decrementAndGet();
        }
        out.println("{\"schema\": \"x\"}");
        return 0;
    }, UiSession.plain("1", dir), files, clock, trace::add);

    @AfterEach
    void stop() {
        free.release(1_000);
        jobs.close(Duration.ofSeconds(10));
    }

    private static Operations.Operation operation(String name) {
        return Operations.find(name).orElseThrow();
    }

    private String read(String cpu) throws IOException {
        return jobs.start(operation("info"), Map.of("cpu", cpu), 1L);
    }

    private String write() throws IOException {
        return jobs.start(operation("write"), Map.of("cpu", "a", "address", "x", "values", List.of("1")), 1L);
    }

    private Map<?, ?> job(String id) {
        return ((List<?>) jobs.list().get("jobs")).stream().map(j -> (Map<?, ?>) j).filter(j -> j.get("job").equals(id)).findFirst()
                .orElseThrow();
    }

    private static void await(BooleanSupplier what) throws InterruptedException {
        while (!what.getAsBoolean()) {
            Thread.sleep(5);
        }
    }

    private String planned() throws InterruptedException, IOException {
        String id = write();
        await(() -> job(id).get("state").equals("done"));
        return (String) job(id).get("plan");
    }

    @Test
    void theLimitsHoldAndEachJobRunsInTheEnd() throws Exception {
        for (int i = 0; i < Limits.UI_JOBS_CPU + 1; i++) {
            read("a");
        }
        await(() -> running.get() == Limits.UI_JOBS_CPU);
        String other = read("b");
        await(() -> job(other).get("state").equals("running")); // Another CPU does not wait for this one.
        for (int i = 0; i < 20; i++) {
            read("c" + i);
        }
        await(() -> running.get() == Limits.UI_JOBS);
        assertThat(jobs.list().toString()).contains("waiting");
        free.release(1_000);
        await(() -> ((List<?>) jobs.list().get("jobs")).stream().allMatch(j -> ((Map<?, ?>) j).get("state").equals("done")));
    }

    @Test
    void tooManyWaitingJobsAreRefused() {
        assertThatThrownBy(() -> {
            for (int i = 0; i < Limits.UI_JOBS + Limits.UI_WAITING + 1; i++) {
                read("c" + i);
            }
        }).isInstanceOf(Jobs.BusyException.class).hasMessageContaining("Nothing was sent");
    }

    @Test
    void aPlanIsSentOnceAndOneAtATime() throws Exception {
        String one = planned();
        String two = planned();
        assertThat(sent).hasValue(0);
        String first = jobs.send(one, 1L).orElseThrow();
        String second = jobs.send(two, 1L).orElseThrow();
        assertThat(jobs.send(one, 1L)).isEmpty();
        await(() -> sending.get() == 1);
        assertThat(job(second).get("state")).isEqualTo("waiting");
        assertThat(jobs.cancel(first)).isFalse(); // It is on its way.
        free.release(2);
        await(() -> sent.get() == 2);
        assertThat(mostSending).hasValue(1);
        await(() -> trace.stream().filter(l -> l.equals("ui: write: exit 0")).count() == 2);
    }

    @Test
    void anotherQuestionOrAnOldPlanSendsNothing() throws Exception {
        String plan = planned();
        question = "write 2";
        String id = jobs.send(plan, 1L).orElseThrow();
        await(() -> job(id).get("state").equals("done"));
        assertThat((String) job(id).get("error")).contains("not the one that you confirmed");
        String old = planned();
        now.updateAndGet(t -> t.plus(Jobs.PLAN_TTL).plusSeconds(1));
        assertThat(jobs.send(old, 1L)).isEmpty();
        String forgotten = planned();
        jobs.forget(forgotten);
        jobs.forget("unknown");
        assertThat(jobs.send(forgotten, 1L)).isEmpty();
        assertThat(jobs.send(null, 1L)).isEmpty();
        assertThat(sent).hasValue(0);
    }

    @Test
    void theNumberOfPlansIsLimited() throws Exception {
        for (int i = 0; i < Jobs.MAX_PLANS; i++) {
            assertThat(planned()).isNotNull();
        }
        assertThat(planned()).isNull();
    }

    @Test
    void aStoppedJobEndsAndAWaitingOneNeverStarts() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < Limits.UI_JOBS_CPU + 1; i++) {
            ids.add(read("a"));
        }
        String waiting = ids.get(Limits.UI_JOBS_CPU);
        assertThat(jobs.cancel(waiting)).isTrue();
        assertThat(job(waiting).get("state")).isEqualTo("cancelled");
        await(() -> running.get() == Limits.UI_JOBS_CPU);
        assertThat(jobs.cancel(ids.get(0))).isTrue();
        await(() -> job(ids.get(0)).get("state").equals("cancelled"));
        assertThat(jobs.cancel("unknown")).isFalse();
        assertThat(jobs.cancel(null)).isFalse();
        assertThat(jobs.result(ids.get(0))).isEmpty();
    }

    @Test
    void oldJobsAndEventsAreForgottenAndThePageKnowsIt() throws Exception {
        free.release(1_000);
        String first = read("a");
        await(() -> job(first).get("state").equals("done"));
        assertThat(jobs.result(first).orElseThrow()).contains("schema");
        for (int i = 0; i < Limits.UI_ENDED; i++) {
            String id = read("a");
            await(() -> job(id).get("state").equals("done"));
        }
        assertThat(jobs.result(first)).isEmpty();
        Map<String, Object> all = jobs.events(0, Duration.ZERO);
        assertThat(all).containsEntry("lost", false);
        assertThat((List<?>) all.get("events")).hasSize(3 * (Limits.UI_ENDED + 1)); // Waiting, running, done.
        assertThat((List<?>) jobs.events((Long) all.get("last"), Duration.ofMillis(5)).get("events")).isEmpty();
    }

    @Test
    void manyLinesPushTheOldEventsOut() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Jobs many = new Jobs((args, change, confirmer, stop, out, err) -> {
            for (int i = 0; i < Limits.UI_EVENTS + 10; i++) {
                out.println("{\"n\": " + i + "}");
            }
            out.println("no JSON");
            done.countDown();
            return 0;
        }, UiSession.plain("1", dir), files, clock, trace::add);
        many.start(operation("watch"), Map.of("cpu", "a", "addresses", List.of("x")), 1L);
        done.await();
        Map<String, Object> d = many.events(0, Duration.ZERO);
        assertThat(d).containsEntry("lost", true);
        assertThat((List<?>) d.get("events")).hasSize(Jobs.BATCH);
        many.close(Duration.ofSeconds(5));
    }

    @Test
    void aFailureGivesItsLikelyCausesAndNoOtherText() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Jobs failing = new Jobs(new UiServer.Runner() {

            @Override
            public int run(List<String> args, boolean change, com.monindo.protocol.s7comm.cli.Confirmer confirmer,
                    com.monindo.protocol.s7comm.cli.StopSignal stop, java.io.PrintWriter out, java.io.PrintWriter err) {
                return 0;
            }

            @Override
            public int run(List<String> args, boolean change, com.monindo.protocol.s7comm.cli.Confirmer confirmer,
                    com.monindo.protocol.s7comm.cli.StopSignal stop, java.io.PrintWriter out, java.io.PrintWriter err,
                    java.util.function.Consumer<List<String>> causes) {
                err.println("s7: the CPU refused");
                causes.accept(List.of("PUT_GET_OFF", "<b>text of a device</b>", "lower"));
                done.countDown();
                return 4;
            }
        }, UiSession.plain("1", dir), files, clock, trace::add);
        String id = failing.start(operation("info"), Map.of("cpu", "a"), 1L);
        done.await();
        await(() -> "done".equals(state(failing, id).get("state")));
        assertThat(state(failing, id).get("hints")).isEqualTo(List.of("PUT_GET_OFF"));
        failing.close(Duration.ofSeconds(5));
        // A runner that knows no cause gives an empty list.
        String plain = jobs.start(operation("info"), Map.of("cpu", "a"), 1L);
        assertThat(state(jobs, plain).get("hints")).isEqualTo(List.of());
    }

    @Test
    void theEndWaitsForAChangeThenInterrupts() throws Exception {
        String id = jobs.send(planned(), 1L).orElseThrow();
        await(() -> sending.get() == 1);
        jobs.close(Duration.ofMillis(50));
        assertThat(trace).anyMatch(l -> l.contains("did not end in"));
        assertThatThrownBy(() -> read("a")).isInstanceOf(Jobs.BusyException.class);
        free.release();
        await(() -> job(id).get("state").equals("done"));
        assertThat(sent).hasValue(1);
    }

    private Prepared prepared(String operation, Map<String, Object> given, UiSession session) throws IOException {
        return Prepared.of(operation(operation), given, "0".repeat(32), session, session.site(), files, (cpu, port) -> java.util.Optional.empty());
    }

    private static UiSession session(String profile) {
        OpenSite none = OpenSite.none(true, null);
        OpenSite open = new OpenSite(1, true, profile, profile, none.settings(), java.util.Set.of(), null, java.util.Optional.of("4s"), true,
                "start");
        return new UiSession(open, UiSession.plain("1", dir).sites(), "1", false, Map.of(),
                java.util.Optional.of(Path.of("/secret/ca.pem")), List.of(Path.of("/secret/line.json")), dir);
    }

    @Test
    void theCommandLineIsReadyToCopyAndTheStartGivesItsSettings() throws Exception {
        Map<String, Object> read = Map.of("cpu", "tank", "port", 102L, "names", List.of("\"My DB\".a", "it's"));
        assertThat(prepared("plus-read", read, UiSession.plain("1", dir)).line())
                .isEqualTo("s7 plus read --port=102 -- tank '\"My DB\".a' 'it'\\''s'");
        assertThat(prepared("plus-read", read, session("my plant")).line())
                .isEqualTo("s7 plus read '--site=my plant' --timeout=4s --port=102 -- tank '\"My DB\".a' 'it'\\''s'");
        assertThat(prepared("site", Map.of(), session("lab")).line()).isEqualTo("s7 site lab");
        assertThat(prepared("info", Map.of("cpu", "a"), session(null)).args()).contains("--timeout=4s", "--anomaly-reports");
        Prepared ca = prepared("plus-info", Map.of("cpu", "a", "authority", true), session(null));
        assertThat(ca.args()).contains("--ca=/secret/ca.pem");
        assertThatThrownBy(() -> prepared("plus-info", Map.of("cpu", "a", "authority", "/etc/x"), session(null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> prepared("plus-info", Map.of("cpu", "a", "authority", true), UiSession.plain("1", dir)))
                .hasMessageContaining("--ca");
    }

    @Test
    void aRequestNeverNamesAPath() throws Exception {
        assertThat(prepared("serve", Map.of("config", 0L), session(null)).args()).contains("/secret/line.json");
        assertThat(prepared("serve", Map.of("config", 0L), session(null)).line()).contains("line.json").doesNotContain("secret");
        for (Object config : new Object[] {1L, -1L, "/etc/passwd"}) {
            assertThatThrownBy(() -> prepared("serve", Map.of("config", config), session(null))).hasMessageContaining("--serve-config");
        }
        assertThatThrownBy(() -> prepared("site", Map.of("profile", "../x.json"), session(null))).hasMessageContaining("profile");
        assertThatThrownBy(() -> prepared("checkout", Map.of("plan", "/etc/passwd"), session(null))).hasMessageContaining("not kept");
        SessionFiles.Item plan = files.upload("../../a plan.json", new java.io.ByteArrayInputStream(new byte[] {'{', '}'}));
        assertThat(plan.name()).isEqualTo("a_plan.json");
        Prepared p = prepared("checkout", Map.of("plan", plan.id()), session(null));
        assertThat(p.args()).contains(plan.path().toString());
        assertThat(p.line()).contains("a_plan.json", "--report=checkout.md").doesNotContain(dir.toString());
        assertThat(prepared("survey", Map.of("snapshots", true), session(null)).places()).hasSize(1);
        assertThat(prepared("survey", Map.of("snapshots", false), session(null)).places()).isEmpty();
        files.close();
        assertThat(plan.path()).doesNotExist();
    }

    /** Runs one command that asks two times. */
    private Jobs asking(List<Object> answers, String name) {
        return new Jobs((args, change, confirmer, stop, out, err) -> {
            for (int i = 0; i < 2; i++) {
                answers.add(confirmer.ask(new Question(Question.Kind.CHANGE, "q" + i, List.of(), name)).orElse(false));
            }
            return 0;
        }, UiSession.plain("1", dir), files, clock, trace::add);
    }

    private static Map<?, ?> state(Jobs jobs, String id) {
        return ((List<?>) jobs.list().get("jobs")).stream().map(j -> (Map<?, ?>) j).filter(j -> j.get("job").equals(id)).findFirst()
                .orElseThrow();
    }

    @Test
    void aRunningCommandGetsTheAnswerToItsOwnQuestionOnly() throws Exception {
        List<Object> answers = new CopyOnWriteArrayList<>();
        Jobs many = asking(answers, "press");
        String id = many.start(operation("cpu"), Map.of("cpu", "press", "action", "stop"), 1L);
        await(() -> state(many, id).get("asking") != null);
        Object first = state(many, id).get("asking");
        String other = many.start(operation("undo"), Map.of(), 1L);
        assertThat(state(many, other).get("state")).isEqualTo("waiting"); // One change at a time.
        assertThat(many.answer(id, "wrong", true, "press")).isPresent();
        assertThat(many.answer(id, first, true, "tank").orElseThrow()).contains("press");
        assertThat(many.answer(id, first, true, null)).isPresent();
        assertThat(answers).isEmpty();
        assertThat(many.answer(id, first, true, "press")).isEmpty();
        await(() -> answers.size() == 1 && state(many, id).get("asking") != null);
        assertThat(many.answer(id, first, true, "press")).isPresent(); // The old question does not answer the new one.
        assertThat(many.cancel(id)).isTrue();
        await(() -> state(many, id).get("state").equals("cancelled"));
        assertThat(answers).containsExactly(true, false);
        many.close(Duration.ofSeconds(5));
        assertThat(state(many, other).get("state")).isEqualTo("cancelled");
    }

    @Test
    void aCommandThatListensFinishesItsWork() throws Exception {
        List<Object> done = new CopyOnWriteArrayList<>();
        Jobs many = new Jobs((args, change, confirmer, signal, out, err) -> {
            Console console = Console.of(out, err, false, confirmer, java.io.InputStream::nullInputStream, Map.of()).stoppedBy(signal);
            try (Stop stop = new Stop(console, Duration.ofSeconds(20), "stopping")) {
                confirmer.ask(question("go"));
                stop.hold();
                done.add("started");
                stop.pause(Duration.ofSeconds(20));
                done.add(Thread.currentThread().isInterrupted() ? "interrupted" : "put back");
                out.println("{\"report\": {\"notRestored\": [{}], \"alarms\": []}}");
                return 6;
            }
        }, UiSession.plain("1", dir), files, clock, trace::add);
        String id = many.start(operation("probe-write"), Map.of("cpu", "a"), 1L);
        await(() -> state(many, id).get("asking") != null);
        assertThat(many.answer(id, state(many, id).get("asking"), true, null)).isEmpty();
        await(() -> done.size() == 1);
        assertThat(many.cancel(id)).isTrue();
        await(() -> state(many, id).get("state").equals("cancelled"));
        assertThat(done).containsExactly("started", "put back");
        assertThat(state(many, id).get("attention")).isEqualTo(true);
        assertThat(many.log(id).orElseThrow()).contains("stopping");
        assertThat(many.read(id)).isTrue();
        assertThat(many.read(id)).isFalse();
        assertThat(state(many, id).get("attention")).isEqualTo(false);
        many.close(Duration.ofSeconds(5));
    }

    @Test
    void aBrowserGetsEachIntegerExactly() {
        assertThat(Jobs.exact(Map.of("a", List.of(9_007_199_254_740_993L, 5L), "b", true)).toString())
                .contains("9007199254740993", "5");
        assertThat(Jobs.exact(9_007_199_254_740_993L)).isEqualTo("9007199254740993");
        assertThat(Jobs.exact(9_007_199_254_740_992L)).isEqualTo(9_007_199_254_740_992L);
        assertThat(Jobs.exact(new java.math.BigInteger("18446744073709551615"))).isEqualTo("18446744073709551615");
    }

    @Test
    void aPlanThatAPersonStoppedNeedsAttentionOnlyWhenAValueIsNotBack() throws Exception {
        Map<String, Boolean> details = Map.of("the run was stopped", false, "not run: the run was stopped", false,
                "THE VALUE BEFORE IS NOT BACK in x, it was 1: no answer; the run was stopped", true, "no answer", true);
        for (Map.Entry<String, Boolean> d : details.entrySet()) {
            Jobs many = new Jobs((args, change, confirmer, signal, out, err) -> {
                confirmer.ask(question("go"));
                out.println("{\"steps\": [{\"result\": \"error\", \"detail\": \"" + d.getKey() + "\"}]}");
                return 6;
            }, UiSession.plain("1", dir), files, clock, trace::add);
            SessionFiles.Item plan = files.upload("p.json", new java.io.ByteArrayInputStream(new byte[] {'{', '}'}));
            String id = many.start(operation("checkout"), Map.of("plan", plan.id()), 1L);
            await(() -> state(many, id).get("asking") != null);
            assertThat(many.answer(id, state(many, id).get("asking"), true, null)).isEmpty();
            await(() -> state(many, id).get("state").equals("done"));
            assertThat(state(many, id).get("attention")).as(d.getKey()).isEqualTo(d.getValue());
            many.close(Duration.ofSeconds(5));
        }
    }

    private static OpenSite site(String name) {
        return new OpenSite(0, true, name, name, OpenSite.none(true, null).settings(), java.util.Set.of(), null, java.util.Optional.empty(),
                false, "start");
    }

    @Test
    void aTaskOnACpuKeepsTheSiteOpen() throws Exception {
        String id = read("a");
        await(() -> running.get() == 1);
        assertThat(jobs.open(site("b"), false, Duration.ofSeconds(5))).containsExactly(id);
        assertThat(jobs.site().name()).isNull();
        assertThat(jobs.open(site("b"), true, Duration.ofSeconds(5))).isEmpty();
        assertThat(job(id).get("state")).isEqualTo("cancelled");
        assertThat(jobs.site().name()).isEqualTo("b");
        // The request of a page that did not see the change.
        assertThatThrownBy(() -> read("a")).isInstanceOf(Jobs.SiteException.class).hasMessageContaining("Nothing was sent");
        assertThatThrownBy(() -> jobs.start(operation("info"), Map.of("cpu", "a"), null)).isInstanceOf(Jobs.SiteException.class);
        assertThat(job(jobs.start(operation("info"), Map.of("cpu", "a"), 2L)).get("site")).isEqualTo("b");
    }

    @Test
    void aPlanEndsWithItsSiteAndASentChangeIsNeverCut() throws Exception {
        String old = planned();
        assertThat(jobs.open(site("b"), false, Duration.ofSeconds(5))).isEmpty();
        assertThat(jobs.send(old, 2L)).isEmpty();
        assertThatThrownBy(() -> jobs.send(old, 1L)).isInstanceOf(Jobs.SiteException.class);
        assertThat(sent).hasValue(0);

        String id = jobs.start(operation("write"), Map.of("cpu", "a", "address", "x", "values", List.of("1")), 2L);
        await(() -> job(id).get("state").equals("done"));
        assertThat(job(id).get("planned")).isEqualTo("asks");
        String send = jobs.send(job(id).get("plan"), 2L).orElseThrow();
        assertThat(job(id).get("planned")).isEqualTo("sent");
        await(() -> sending.get() == 1);
        assertThat(jobs.open(site("c"), true, Duration.ofMillis(50))).containsExactly(send);
        assertThat(jobs.site().name()).isEqualTo("b");
        free.release();
        await(() -> job(send).get("state").equals("done"));
        assertThat(sent).hasValue(1);
        assertThat(jobs.open(site("c"), false, Duration.ofSeconds(5))).isEmpty();
    }

    @Test
    void beforeTheChoiceOfASiteNoTaskReachesACpu() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        UiSession plain = UiSession.plain("1", dir);
        try (Jobs none = new Jobs((args, change, confirmer, stop, out, err) -> {
            runs.incrementAndGet();
            return 0;
        }, new UiSession(OpenSite.none(false, null), plain.sites(), "1", false, Map.of(), java.util.Optional.empty(), List.of(), dir), files,
                clock, trace::add)) {
            for (Operations.Operation o : Operations.ALL) {
                if (o.reaches()) {
                    Map<String, Object> args = new java.util.HashMap<>();
                    o.args().stream().filter(a -> a.required() && !Operations.FILES.contains(a.name())).forEach(a -> args.put(a.name(),
                            a.kind() == com.monindo.protocol.s7comm.cli.args.Arguments.Kind.TEXTS ? List.of("x") : "x"));
                    if (o.args().stream().noneMatch(a -> a.required() && Operations.FILES.contains(a.name()))) {
                        assertThatThrownBy(() -> none.start(o, args, 1L)).as(o.name()).isInstanceOf(Jobs.SiteException.class);
                    }
                }
            }
            assertThat(runs).hasValue(0);
            none.start(operation("site"), Map.of("list", true), null);
            await(() -> runs.get() == 1);
        }
    }

    @Test
    void anUndoThatDoesNotEndWellStaysUntilThePersonReadIt() throws Exception {
        try (Jobs one = new Jobs((args, change, confirmer, stop, out, err) -> confirmer.ask(question("back")).orElse(false) ? 6 : 5,
                UiSession.plain("1", dir), files, clock, trace::add)) {
            String id = one.start(operation("undo"), Map.of(), 1L);
            await(() -> state(one, id).get("asking") != null);
            one.answer(id, state(one, id).get("asking"), true, state(one, id).get("question") instanceof Map<?, ?> q ? q.get("name") : null);
            await(() -> "done".equals(state(one, id).get("state")));
            assertThat(state(one, id).get("attention")).isEqualTo(true);
            assertThat(String.valueOf(state(one, id).get("agreed"))).contains("back");
            String no = one.start(operation("undo"), Map.of(), 1L);
            await(() -> state(one, no).get("asking") != null);
            one.answer(no, state(one, no).get("asking"), false, null);
            await(() -> "done".equals(state(one, no).get("state")));
            assertThat(state(one, no).get("attention")).isEqualTo(false);
        }
    }
}
