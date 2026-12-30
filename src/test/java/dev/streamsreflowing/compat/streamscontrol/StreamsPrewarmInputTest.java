package dev.streamsreflowing.compat.streamscontrol;

import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

import static dev.streamsreflowing.compat.streamscontrol.StreamsPrewarmConfig.*;
import static org.junit.jupiter.api.Assertions.*;

class StreamsPrewarmInputTest {
    @Test void missingSwitchesDefaultOnAndOnlyTrueEnablesAnExplicitSwitch() {
        Properties properties = new Properties();
        assertTrue(from(properties).enabled());
        assertTrue(from(properties).runtimeEnabled());
        for (String raw : List.of("0", "1", "", "  ", "yes", "invalid", "FALSE", " false ", " TrUe ", "true")) {
            boolean expected = raw.trim().equalsIgnoreCase("true");
            properties.clear();
            properties.setProperty("enabled", raw);
            assertEquals(expected, from(properties).enabled(), raw);
            assertTrue(from(properties).runtimeEnabled());
            properties.clear();
            properties.setProperty("runtimeEnabled", raw);
            assertEquals(expected, from(properties).runtimeEnabled(), raw);
            assertTrue(from(properties).enabled());
        }
    }

    @Test void scanIntervalAcceptsFourDigitsButNoSign() {
        assertEquals(4, SCAN_TICKS.inputLength());
        assertTrue(SCAN_TICKS.accepts("1200"));
        assertFalse(SCAN_TICKS.accepts("-20"));
        assertEquals(20, SCAN_TICKS.clamp(1));
        assertEquals(1200, SCAN_TICKS.clamp(1201));
    }

    @Test void heightAcceptsNegativeInputAndMatchesFileLimits() {
        assertEquals(4, RIVER_PLAN_Y.inputLength());
        assertTrue(RIVER_PLAN_Y.accepts(""));
        assertTrue(RIVER_PLAN_Y.accepts("-"));
        assertTrue(RIVER_PLAN_Y.accepts("-64"));
        assertTrue(RIVER_PLAN_Y.accepts("3200"));
        assertFalse(RIVER_PLAN_Y.accepts("1-4"));
        assertFalse(RIVER_PLAN_Y.accepts("--1"));
        assertEquals(-64, RIVER_PLAN_Y.clamp(-65));
        assertEquals(3200, RIVER_PLAN_Y.clamp(3201));
    }
}
