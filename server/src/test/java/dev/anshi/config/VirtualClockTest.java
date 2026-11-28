package dev.anshi.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VirtualClockTest {

    @Test
    void advanceMovesInstantAndLocalTime() {
        VirtualClock clock = new VirtualClock(Instant.parse("2026-01-01T00:00:00Z"), ClockConfig.ZONE);
        assertEquals(LocalDateTime.parse("2026-01-01T08:00"), clock.nowLocal());

        clock.advance(Duration.ofMinutes(90));
        assertEquals(LocalDateTime.parse("2026-01-01T09:30"), clock.nowLocal());
    }

    @Test
    void setToJumpsToNewMoment() {
        VirtualClock clock = new VirtualClock(Instant.parse("2026-01-01T00:00:00Z"), ClockConfig.ZONE);
        clock.setTo(Instant.parse("2026-03-15T12:00:00Z"));
        assertEquals(Instant.parse("2026-03-15T12:00:00Z"), clock.instant());
        assertEquals(LocalDateTime.parse("2026-03-15T20:00"), clock.nowLocal());
    }

    @Test
    void zoneIsProjectZone() {
        VirtualClock clock = new VirtualClock(Instant.EPOCH, ClockConfig.ZONE);
        assertEquals(ClockConfig.ZONE, clock.getZone());
    }
}
