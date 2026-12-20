/*  Copyright (C) 2026 Aurora contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.tcl.movetime;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

public class MT10GWorkoutTest {
    private static final TimeZone ROME = TimeZone.getTimeZone("Europe/Rome");
    private static final long EPOCH_2000_MILLIS = 946684800000L;
    /** 2026-11-22 21:30 UTC, the phone's clock in the tests. */
    private static final long NOW = ZonedDateTime.of(2026, 11, 22, 21, 30, 0, 0, ZoneId.of("UTC"))
            .toInstant().toEpochMilli();
    private static final long NOW_WATCH_SECONDS = (NOW - EPOCH_2000_MILLIS) / 1000L;

    /** One realtime workout record of the watch: 28 bytes, the heart rate (min, max, average) at 24..26. */
    private static byte[] record(final long seconds, final int min, final int max, final int avg) {
        final byte[] b = new byte[28];
        b[0] = (byte) seconds;
        b[1] = (byte) (seconds >> 8);
        b[2] = (byte) (seconds >> 16);
        b[3] = (byte) (seconds >> 24);
        b[24] = (byte) min;
        b[25] = (byte) max;
        b[26] = (byte) avg;
        return b;
    }

    private static byte[] concat(final byte[]... parts) {
        int length = 0;
        for (final byte[] part : parts) {
            length += part.length;
        }
        final byte[] out = new byte[length];
        int at = 0;
        for (final byte[] part : parts) {
            System.arraycopy(part, 0, out, at, part.length);
            at += part.length;
        }
        return out;
    }

    @Test
    public void theRealtimeSwitchIsASingleByte() {
        assertArrayEquals(new byte[]{1}, MT10GWorkout.realtimeSwitch(true));
        assertArrayEquals(new byte[]{0}, MT10GWorkout.realtimeSwitch(false));
    }

    @Test
    public void aRealtimeRecordGivesItsAverageHeartRateAtTheWatchTime() {
        final byte[] item = record(NOW_WATCH_SECONDS - 60, 90, 120, 105);
        final List<MT10GHealth.HeartRate> rates = MT10GWorkout.heartRates(item, ROME, NOW);
        assertEquals(1, rates.size());
        assertEquals(105, rates.get(0).average);
        assertEquals(90, rates.get(0).min);
        assertEquals(120, rates.get(0).max);
        assertEquals(NOW - 60000L, rates.get(0).timestampMillis);
    }

    @Test
    public void severalRecordsInOneBlockAreAllRead() {
        final byte[] item = concat(record(NOW_WATCH_SECONDS - 60, 90, 120, 105), record(NOW_WATCH_SECONDS - 30, 95, 125, 110));
        final List<MT10GHealth.HeartRate> rates = MT10GWorkout.heartRates(item, ROME, NOW);
        assertEquals(2, rates.size());
        assertEquals(110, rates.get(1).average);
    }

    @Test
    public void aRecordWithoutAHeartRateIsSkipped() {
        // the official app needs min, max and average all above zero before it keeps a record
        assertTrue(MT10GWorkout.heartRates(record(NOW_WATCH_SECONDS, 0, 120, 105), ROME, NOW).isEmpty());
        assertTrue(MT10GWorkout.heartRates(record(NOW_WATCH_SECONDS, 90, 0, 105), ROME, NOW).isEmpty());
        assertTrue(MT10GWorkout.heartRates(record(NOW_WATCH_SECONDS, 90, 120, 0), ROME, NOW).isEmpty());
    }

    @Test
    public void anImpossibleAverageIsNotAHeartRate() {
        assertTrue(MT10GWorkout.heartRates(record(NOW_WATCH_SECONDS, 20, 25, 25), ROME, NOW).isEmpty());
    }

    @Test
    public void aTruncatedOrMissingBlockGivesNothing() {
        assertTrue(MT10GWorkout.heartRates(null, ROME, NOW).isEmpty());
        assertTrue(MT10GWorkout.heartRates(new byte[27], ROME, NOW).isEmpty());
    }

    @Test
    public void aRecordDatedInTheFarFutureIsDropped() {
        final byte[] item = record(NOW_WATCH_SECONDS + 3 * 86400L, 90, 120, 105);
        assertTrue(MT10GWorkout.heartRates(item, ROME, NOW).isEmpty());
    }

    private static List<MT10GHealth.HeartRate> ratesAt(final long... secondsAfterStart) {
        final List<MT10GHealth.HeartRate> out = new ArrayList<>();
        for (final long s : secondsAfterStart) {
            out.addAll(MT10GWorkout.heartRates(record(NOW_WATCH_SECONDS - 600 + s, 90, 120, 100 + (int) s % 50), ROME, NOW));
        }
        return out;
    }

    @Test
    public void thinningKeepsOneSamplePerThirtySeconds() {
        final List<MT10GHealth.HeartRate> thinned = MT10GWorkout.thin(ratesAt(0, 10, 20, 30, 45, 60, 61), 30000L);
        assertEquals(3, thinned.size());
        assertEquals(NOW - 600000L, thinned.get(0).timestampMillis);
        assertEquals(NOW - 570000L, thinned.get(1).timestampMillis);
        assertEquals(NOW - 540000L, thinned.get(2).timestampMillis);
    }

    @Test
    public void thinningPutsTheRecordsInTimeOrder() {
        final List<MT10GHealth.HeartRate> thinned = MT10GWorkout.thin(ratesAt(60, 0, 30), 30000L);
        assertEquals(3, thinned.size());
        assertTrue(thinned.get(0).timestampMillis < thinned.get(1).timestampMillis);
        assertTrue(thinned.get(1).timestampMillis < thinned.get(2).timestampMillis);
    }

    @Test
    public void aWorkoutIsActiveFromItsStartUntilItIsStopped() {
        final String watch = "AA:BB:CC:DD:EE:01";
        assertFalse(MT10GWorkout.isActive(watch, NOW));
        MT10GWorkout.begin(watch, NOW);
        assertTrue(MT10GWorkout.isActive(watch, NOW + 60000L));
        assertFalse(MT10GWorkout.isActive("AA:BB:CC:DD:EE:02", NOW + 60000L)); // another watch is not affected
        MT10GWorkout.end(watch);
        assertFalse(MT10GWorkout.isActive(watch, NOW + 60000L));
    }

    @Test
    public void aForgottenWorkoutEndsByItself() {
        final String watch = "AA:BB:CC:DD:EE:03";
        MT10GWorkout.begin(watch, NOW);
        assertTrue(MT10GWorkout.isActive(watch, NOW + MT10GWorkout.MAX_DURATION_MS - 1));
        assertFalse(MT10GWorkout.isActive(watch, NOW + MT10GWorkout.MAX_DURATION_MS));
        MT10GWorkout.end(watch);
    }

    @Test
    public void theWatchIsAskedForNewDataEveryThirtySeconds() {
        assertEquals(30000L, MT10GWorkout.POLL_INTERVAL_MS);
    }

    @Test
    public void onlyTheRealtimeSwitchAndTheWorkoutRequestAreNewlyAllowed() {
        assertTrue(MT10GCommands.isAllowed(77, 3)); // SET_SYNC: the realtime switch
        assertTrue(MT10GCommands.isAllowed(77, 11)); // the realtime workout data
        assertTrue(MT10GCommands.isAllowed(77, 32)); // still the history sync
        assertFalse(MT10GCommands.isAllowed(77, 255)); // SET_SLEEP_HABITS
        assertFalse(MT10GCommands.isAllowed(77, 35));
        assertFalse(MT10GCommands.isAllowed(77, 5)); // the phone does not feed its own step history to the watch
        assertFalse(MT10GCommands.isAllowed(77, 1));
    }
}
