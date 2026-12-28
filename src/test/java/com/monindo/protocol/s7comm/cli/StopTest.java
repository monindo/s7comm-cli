package com.monindo.protocol.s7comm.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The end of a process waits for a command that must put values back. */
@Timeout(20)
class StopTest {

    private final List<String> notes = new CopyOnWriteArrayList<>();

    @Test
    void beforeTheWorkTheProcessEndsAtOnce() {
        try (Stop stop = new Stop(notes::add, Duration.ofSeconds(10), "stopping")) {
            assertThat(stop.pause(Duration.ofMillis(1))).isFalse();
            stop.request();
            assertThat(stop.requested()).isTrue();
            assertThat(stop.pause(Duration.ofSeconds(10))).isTrue();
        }
        assertThat(notes).isEmpty();
    }

    @Test
    void duringTheWorkTheProcessWaits() throws Exception {
        Thread end;
        try (Stop stop = new Stop(notes::add, Duration.ofSeconds(10), "stopping")) {
            stop.hold();
            end = new Thread(stop::request);
            end.start();
            assertThat(stop.pause(Duration.ofSeconds(10))).isTrue();
            assertThat(end.isAlive()).isTrue();
        }
        end.join();
        assertThat(notes).containsExactly("stopping");
    }

    @Test
    void theWaitHasALimit() {
        try (Stop stop = new Stop(notes::add, Duration.ofMillis(10), "stopping")) {
            stop.hold();
            stop.request();
        }
        assertThat(notes).hasSize(2).last().asString().contains("stopped before the command finished");
    }
}
