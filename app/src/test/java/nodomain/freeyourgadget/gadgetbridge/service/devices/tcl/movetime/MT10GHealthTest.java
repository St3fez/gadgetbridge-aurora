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

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.TimeZone;

public class MT10GHealthTest {
    private static final TimeZone ROME = TimeZone.getTimeZone("Europe/Rome");
    private static final LocalDateTime EPOCH_2000 = LocalDateTime.of(2000, 1, 1, 0, 0, 0);
    /** The phone's clock in the tests: 2026-11-17 22:00 in Rome. */
    private static final long NOW = ZonedDateTime.of(2026, 11, 17, 22, 0, 0, 0, ZoneId.of("Europe/Rome"))
            .toInstant().toEpochMilli();

    /**
     * What the watch stamps on a record made at the given Rome time: the seconds since 2000-01-01 00:00 UTC.
     * (Measured on the real watch on 2026-11-18: a measurement made at 15:15 in Rome carried 14:15.)
     */
    private static long watchSeconds(final int y, final int mo, final int d, final int h, final int mi) {
        final LocalDateTime utc = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, ZoneId.of("Europe/Rome"))
                .withZoneSameInstant(ZoneId.of("UTC")).toLocalDateTime();
        return Duration.between(EPOCH_2000, utc).getSeconds();
    }

    @Test
    public void theWatchStampsRecordsInUtcSoTheTimeZoneDoesNotShiftThem() {
        final int t = (int) watchSeconds(2026, 11, 18, 15, 15); // 14:15 UTC
        final byte[] item = measurementBlock(new int[][]{{t, 68, 0}});
        final long expected = ZonedDateTime.of(2026, 11, 18, 14, 15, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli();
        final long now = expected + 60000;
        assertEquals(expected, MT10GHealth.heartRates(item, ROME, now).get(0).timestampMillis);
        // the same bytes read on a phone in New York or Tokyo are the same moment
        assertEquals(expected, MT10GHealth.heartRates(item, TimeZone.getTimeZone("America/New_York"), now).get(0).timestampMillis);
        assertEquals(expected, MT10GHealth.heartRates(item, TimeZone.getTimeZone("Asia/Tokyo"), now).get(0).timestampMillis);
    }

    @Test
    public void aZoneWithAFractionalOffsetAddsOnlyTheFractionLikeTheOfficialApp() {
        final int t = (int) watchSeconds(2026, 11, 18, 15, 15);
        final byte[] item = measurementBlock(new int[][]{{t, 68, 0}});
        final long utc = ZonedDateTime.of(2026, 11, 18, 14, 15, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli();
        final long now = utc + 3600000L * 12;
        // India is UTC+5:30: the official app added the 30 minutes and nothing else
        assertEquals(utc + 30 * 60000L,
                MT10GHealth.heartRates(item, TimeZone.getTimeZone("Asia/Kolkata"), now).get(0).timestampMillis);
    }

    private static void putRecord(final byte[] b, final int offset, final long seconds,
                                  final int min, final int max, final int avg) {
        b[offset] = (byte) seconds;
        b[offset + 1] = (byte) (seconds >> 8);
        b[offset + 2] = (byte) (seconds >> 16);
        b[offset + 3] = (byte) (seconds >> 24);
        b[offset + 4] = (byte) min;
        b[offset + 5] = (byte) max;
        b[offset + 6] = (byte) avg;
        b[offset + 7] = 0;
    }

    private static byte[] block(final long... seconds) {
        final byte[] b = new byte[2 + 8 * seconds.length];
        b[0] = MT10GHealth.TYPE_HEART_RATE;
        for (int i = 0; i < seconds.length; i++) {
            putRecord(b, 2 + 8 * i, seconds[i], 60, 90, 72);
        }
        return b;
    }

    @Test
    public void theDataTypeIsTheFirstTwoBytesLittleEndian() {
        assertEquals(7, MT10GHealth.dataType(new byte[]{7, 0, 1, 2}));
        assertEquals(265, MT10GHealth.dataType(new byte[]{0x09, 0x01}));
        assertEquals(-1, MT10GHealth.dataType(new byte[]{7}));
        assertEquals(-1, MT10GHealth.dataType(null));
    }

    @Test
    public void aRecordBecomesAMinuteWithMinMaxAndAverage() {
        final byte[] item = block(watchSeconds(2026, 11, 17, 21, 0));
        final List<MT10GHealth.HeartRate> records = MT10GHealth.heartRates(item, ROME, NOW);

        assertEquals(1, records.size());
        // 21:00 in Rome in November is 20:00 UTC
        final long expected = ZonedDateTime.of(2026, 11, 17, 21, 0, 0, 0, ZoneId.of("Europe/Rome"))
                .toInstant().toEpochMilli();
        assertEquals(expected, records.get(0).timestampMillis);
        assertEquals(60, records.get(0).min);
        assertEquals(90, records.get(0).max);
        assertEquals(72, records.get(0).average);
    }

    @Test
    public void severalRecordsKeepTheirOrder() {
        final byte[] item = block(watchSeconds(2026, 11, 17, 20, 58), watchSeconds(2026, 11, 17, 20, 59),
                watchSeconds(2026, 11, 17, 21, 0));
        final List<MT10GHealth.HeartRate> records = MT10GHealth.heartRates(item, ROME, NOW);
        assertEquals(3, records.size());
        assertTrue(records.get(0).timestampMillis < records.get(1).timestampMillis);
        assertTrue(records.get(1).timestampMillis < records.get(2).timestampMillis);
    }

    @Test
    public void aRecordTheWatchLeftEmptyIsSkipped() {
        final byte[] item = new byte[2 + 16];
        item[0] = MT10GHealth.TYPE_HEART_RATE;
        putRecord(item, 2, watchSeconds(2026, 11, 17, 20, 0), 0, 0, 0);
        putRecord(item, 10, watchSeconds(2026, 11, 17, 20, 1), 60, 80, 0); // no average
        assertTrue(MT10GHealth.heartRates(item, ROME, NOW).isEmpty());
    }

    @Test
    public void aTruncatedLastRecordIsIgnored() {
        final byte[] full = block(watchSeconds(2026, 11, 17, 20, 0), watchSeconds(2026, 11, 17, 20, 1));
        final byte[] cut = java.util.Arrays.copyOf(full, full.length - 3);
        assertEquals(1, MT10GHealth.heartRates(cut, ROME, NOW).size());
    }

    @Test
    public void otherDataTypesGiveNoHeartRate() {
        final byte[] item = block(watchSeconds(2026, 11, 17, 20, 0));
        item[0] = MT10GHealth.TYPE_SPORT;
        assertTrue(MT10GHealth.heartRates(item, ROME, NOW).isEmpty());
        assertTrue(MT10GHealth.heartRates(null, ROME, NOW).isEmpty());
        assertTrue(MT10GHealth.heartRates(new byte[]{7, 0}, ROME, NOW).isEmpty());
    }

    @Test
    public void datesBeforeTheWatchExistedOrInTheFutureAreDropped() {
        final byte[] item = block(0, // year 2000
                watchSeconds(2016, 12, 31, 12, 0),
                watchSeconds(2026, 11, 19, 12, 0), // more than a day after the phone's clock
                watchSeconds(2026, 11, 18, 12, 0)); // tomorrow noon is within a day: kept
        final List<MT10GHealth.HeartRate> records = MT10GHealth.heartRates(item, ROME, NOW);
        assertEquals(1, records.size());
    }

    // ---- single measurements (data type 2): what the heart rate screen of the watch records ------

    private static byte[] measurementBlock(final int[][] secondsBpmFlag) {
        // each entry: {seconds, bpm, flag}
        final byte[] b = new byte[2 + 8 * secondsBpmFlag.length];
        b[0] = MT10GHealth.TYPE_HEART_MEASUREMENT;
        for (int i = 0; i < secondsBpmFlag.length; i++) {
            putRecord(b, 2 + 8 * i, secondsBpmFlag[i][0], secondsBpmFlag[i][1], 0, 0);
            b[2 + 8 * i + 7] = (byte) secondsBpmFlag[i][2];
        }
        return b;
    }

    @Test
    public void aMeasurementRecordIsOneBeatsPerMinuteValueAtItsTime() {
        final int t = (int) watchSeconds(2026, 11, 17, 21, 30);
        final List<MT10GHealth.HeartRate> records =
                MT10GHealth.heartRates(measurementBlock(new int[][]{{t, 74, 0}}), ROME, NOW);

        assertEquals(1, records.size());
        final long expected = ZonedDateTime.of(2026, 11, 17, 21, 30, 0, 0, ZoneId.of("Europe/Rome"))
                .toInstant().toEpochMilli();
        assertEquals(expected, records.get(0).timestampMillis);
        assertEquals(74, records.get(0).average);
        assertEquals(74, records.get(0).min);
        assertEquals(74, records.get(0).max);
    }

    @Test
    public void manualAndContinuousMeasurementsAreBothKept() {
        final int t = (int) watchSeconds(2026, 11, 17, 21, 30);
        final List<MT10GHealth.HeartRate> records = MT10GHealth.heartRates(
                measurementBlock(new int[][]{{t, 70, 0}, {t + 60, 71, 1}}), ROME, NOW);
        assertEquals(2, records.size());
        assertEquals(70, records.get(0).average);
        assertEquals(71, records.get(1).average);
    }

    @Test
    public void measurementsThatFailedOrAreImpossibleAreDropped() {
        final int t = (int) watchSeconds(2026, 11, 17, 21, 30);
        final List<MT10GHealth.HeartRate> records = MT10GHealth.heartRates(measurementBlock(new int[][]{
                {t, 0, 0}, {t + 1, 29, 0}, {t + 2, 251, 0}, {t + 3, 255, 0}, {t + 4, 30, 0}, {t + 5, 250, 0}}), ROME, NOW);
        assertEquals(2, records.size());
        assertEquals(30, records.get(0).average);
        assertEquals(250, records.get(1).average);
    }

    @Test
    public void measurementDatesAreCheckedLikeTheContinuousOnes() {
        final List<MT10GHealth.HeartRate> records = MT10GHealth.heartRates(measurementBlock(new int[][]{
                {0, 70, 0},
                {(int) watchSeconds(2016, 12, 31, 12, 0), 70, 0},
                {(int) watchSeconds(2026, 11, 19, 12, 0), 70, 0},
                {(int) watchSeconds(2026, 11, 17, 12, 0), 70, 0}}), ROME, NOW);
        assertEquals(1, records.size());
    }

    @Test
    public void aTruncatedLastMeasurementIsIgnored() {
        final int t = (int) watchSeconds(2026, 11, 17, 21, 30);
        final byte[] full = measurementBlock(new int[][]{{t, 70, 0}, {t + 60, 71, 0}});
        final byte[] cut = java.util.Arrays.copyOf(full, full.length - 4);
        assertEquals(1, MT10GHealth.heartRates(cut, ROME, NOW).size());
    }

    // ---- what is decoded and what is kept raw ------------------------------------------------------

    @Test
    public void onlyHeartRateTypesAreDecoded() {
        assertTrue(MT10GHealth.isDecoded(MT10GHealth.TYPE_HEART_RATE));
        assertTrue(MT10GHealth.isDecoded(MT10GHealth.TYPE_HEART_MEASUREMENT));
        assertFalse(MT10GHealth.isDecoded(MT10GHealth.TYPE_SPORT));
        assertFalse(MT10GHealth.isDecoded(0));
        assertFalse(MT10GHealth.isDecoded(4));
        assertFalse(MT10GHealth.isDecoded(5));
        assertFalse(MT10GHealth.isDecoded(6));
        assertFalse(MT10GHealth.isDecoded(9));
        assertFalse(MT10GHealth.isDecoded(-1));
    }

    @Test
    public void aRawLineHasTheTimeTheTypeAndTheBytesInHex() {
        assertEquals("1234 type=5 05 00 ab ff\n",
                MT10GHealth.rawLine(1234L, new byte[]{5, 0, (byte) 0xAB, (byte) 0xFF}));
    }

    @Test
    public void aLabelledRawLineNamesWhereTheBytesCameFromInsteadOfADataType() {
        // the realtime workout blocks have no type in their first bytes, so the label replaces "type=N"
        assertEquals("1234 workout 05 00 ab ff\n",
                MT10GHealth.rawLine(1234L, "workout", new byte[]{5, 0, (byte) 0xAB, (byte) 0xFF}));
    }

    @Test
    public void aRawLineOfAnUnreadableBlockSaysSo() {
        assertEquals("99 type=-1 07\n", MT10GHealth.rawLine(99L, new byte[]{7}));
        assertEquals("99 type=-1 \n", MT10GHealth.rawLine(99L, new byte[0]));
    }

    @Test
    public void theSyncRequestCarriesTheLastIndex() {
        assertArrayEquals(new byte[]{0, 0, 0, 0}, MT10GHealth.syncBegin(0));
        assertArrayEquals(new byte[]{0, 0, 2, 1}, MT10GHealth.syncBegin(0x0102));
    }

    @Test
    public void everyBlockIsAnsweredWithItsType() {
        assertArrayEquals(new byte[]{7, 0}, MT10GHealth.syncAck(new byte[]{7, 0, 9, 9, 9}));
        assertArrayEquals(new byte[]{9, 0}, MT10GHealth.syncAck(new byte[]{9, 0, 1}));
    }

    @Test
    public void theAnswerToStepRecordsAlsoCarriesAnIndex() {
        assertArrayEquals(new byte[]{1, 0, 0, 0}, MT10GHealth.syncAck(new byte[]{1, 0, 5, 5}));
    }

    @Test
    public void onlyTheSyncRequestAndItsAnswerAreAllowedForHealth() {
        assertTrue(MT10GCommands.isAllowed(77, 32));
        assertTrue(MT10GCommands.isAllowed(77, 33));
        assertTrue(MT10GCommands.isAllowed(77, 3)); // SET_SYNC: allowed since the workout mode (see MT10GWorkoutTest)
        assertFalse(MT10GCommands.isAllowed(77, 255)); // SET_SLEEP_HABITS
        assertFalse(MT10GCommands.isAllowed(77, 35));
        assertFalse(MT10GCommands.isAllowed(77, 36));
    }
}
