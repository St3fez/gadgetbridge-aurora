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

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;

public class MT10GCalendarTest {
    private static final TimeZone ROME = TimeZone.getTimeZone("Europe/Rome");
    private static final ZoneId ROME_ID = ZoneId.of("Europe/Rome");

    private static long rome(final int y, final int mo, final int d, final int h, final int mi) {
        return ZonedDateTime.of(y, mo, d, h, mi, 0, 0, ROME_ID).toInstant().toEpochMilli();
    }

    private static byte[] event(final int id, final String title, final String place, final String note,
                                final long start, final long end, final boolean allDay, final List<Long> reminders) {
        return MT10GCalendar.eventPayload(id, title, place, note, start, end, allDay, reminders, ROME, 0x01020304L * 1000L);
    }

    private static String text(final byte[] payload, final int from, final int length) {
        int end = from;
        while (end < from + length && payload[end] != 0) {
            end++;
        }
        return new String(payload, from, end - from, StandardCharsets.UTF_8);
    }

    private static int le16(final byte[] b, final int at) {
        return (b[at] & 0xFF) | ((b[at + 1] & 0xFF) << 8);
    }

    @Test
    public void anEventIsExactlyTheSizeTheOfficialAppSent() {
        final byte[] p = event(7, "Dentist", "Via Roma", "Bring the card", rome(2026, 11, 24, 9, 30), rome(2026, 11, 24, 10, 15),
                false, Collections.<Long>emptyList());
        assertEquals(234, p.length);
    }

    @Test
    public void theIdTheTextsAndTheDatesAreWhereTheWatchReadsThem() {
        final byte[] p = event(0x1234, "Dentist", "Via Roma", "Bring the card", rome(2026, 11, 24, 9, 30), rome(2026, 11, 24, 10, 15),
                false, Collections.<Long>emptyList());
        assertEquals(0x1234, le16(p, 0));
        assertEquals("Dentist", text(p, 2, 50));
        assertEquals("Via Roma", text(p, 52, 50));
        assertEquals("Bring the card", text(p, 102, 100));
        assertArrayEquals(new byte[]{26, 11, 24}, Arrays.copyOfRange(p, 202, 205)); // year since 2000, month, day
        assertArrayEquals(new byte[]{26, 11, 24}, Arrays.copyOfRange(p, 205, 208));
        assertEquals(9 * 60 + 30, le16(p, 208)); // minutes since midnight, local time
        assertEquals(10 * 60 + 15, le16(p, 210));
        assertEquals(1, p[212]); // time zone in whole hours: Rome in November is UTC+1
        assertEquals(0, p[213]); // not all day, no alarm
    }

    @Test
    public void theDatesFollowTheLocalZoneNotUtc() {
        // 00:30 in Rome on the 25th is still the 24th in UTC
        final byte[] p = event(1, "Late", "", "", rome(2026, 11, 25, 0, 30), rome(2026, 11, 25, 1, 0), false, Collections.<Long>emptyList());
        assertArrayEquals(new byte[]{26, 11, 25}, Arrays.copyOfRange(p, 202, 205));
        assertEquals(30, le16(p, 208));
    }

    @Test
    public void anAllDayEventIsFlaggedAndKeepsItsOwnDate() {
        // all-day events are stored at midnight UTC; in a zone west of Greenwich that would be the day before
        final long midnightUtc = ZonedDateTime.of(2026, 12, 25, 0, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli();
        final byte[] p = MT10GCalendar.eventPayload(5, "Christmas", "", "", midnightUtc, midnightUtc + 86400000L, true,
                Collections.<Long>emptyList(), TimeZone.getTimeZone("America/New_York"), 0L);
        assertEquals(1, p[213] & 1);
        assertArrayEquals(new byte[]{26, 12, 25}, Arrays.copyOfRange(p, 202, 205));
        assertEquals(0, le16(p, 208));
    }

    @Test
    public void remindersAreMinutesBeforeTheStartAndTheAlarmBitIsSet() {
        final long start = rome(2026, 11, 24, 9, 30);
        final byte[] p = event(1, "Dentist", "", "", start, start + 3600000L, false,
                Arrays.asList(start - 15 * 60000L, start - 60 * 60000L));
        assertEquals(2, p[213] & 2);
        assertEquals(2, p[223]); // reminder count
        assertEquals(15, le16(p, 224));
        assertEquals(60, le16(p, 226));
        assertEquals(0xFFFF, le16(p, 228)); // unused slots are -1
        assertEquals(0xFFFF, le16(p, 232));
    }

    @Test
    public void noRemindersMeansNoAlarmAndEmptySlots() {
        final byte[] p = event(1, "x", "", "", rome(2026, 11, 24, 9, 30), rome(2026, 11, 24, 10, 0), false, Collections.<Long>emptyList());
        assertEquals(0, p[213] & 2);
        assertEquals(0, p[223]);
        assertEquals(0xFFFF, le16(p, 224));
    }

    @Test
    public void aReminderAfterTheStartIsIgnoredAndOnlyFiveAreKept() {
        final long start = rome(2026, 11, 24, 9, 30);
        final byte[] late = event(1, "x", "", "", start, start + 60000L, false, Collections.singletonList(start + 60000L));
        assertEquals(0, late[223]);
        final byte[] many = event(1, "x", "", "", start, start + 60000L, false,
                Arrays.asList(start - 60000L, start - 120000L, start - 180000L, start - 240000L, start - 300000L, start - 360000L, start - 420000L));
        assertEquals(5, many[223]);
    }

    @Test
    public void aLongTitleIsCutOnACharacterBoundary() {
        final StringBuilder title = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            title.append('è'); // 2 bytes each in UTF-8
        }
        final byte[] p = event(1, title.toString(), "", "", rome(2026, 11, 24, 9, 30), rome(2026, 11, 24, 10, 0), false,
                Collections.<Long>emptyList());
        final String kept = text(p, 2, 50);
        assertEquals(25, kept.length()); // 25 characters = 50 bytes, none split in half
        assertEquals(0, p[52]); // the next field was not overwritten
    }

    @Test
    public void theModifyTimeIsTheLowFourBytesOfTheSeconds() {
        final byte[] p = event(1, "x", "", "", rome(2026, 11, 24, 9, 30), rome(2026, 11, 24, 10, 0), false, Collections.<Long>emptyList());
        assertArrayEquals(new byte[]{4, 3, 2, 1}, Arrays.copyOfRange(p, 214, 218));
    }

    @Test
    public void theIdIsAlwaysSixteenBitsAndTheSameForTheSameEvent() {
        final int a = MT10GCalendar.eventId(123456789012L);
        assertTrue(a >= 0 && a <= 0xFFFF);
        assertEquals(a, MT10GCalendar.eventId(123456789012L));
        assertEquals(42, MT10GCalendar.eventId(42L));
    }

    @Test
    public void deletingListsTheCountAndTheIds() {
        assertArrayEquals(new byte[]{2, 0x34, 0x12, 7, 0}, MT10GCalendar.deletePayload(0x1234, 7));
        assertArrayEquals(new byte[]{99}, MT10GCalendar.deleteAllPayload());
    }

    @Test
    public void theEndOfASyncCarriesHowManyEventsThereAre() {
        assertArrayEquals(new byte[]{3}, MT10GCalendar.syncEndPayload(3));
        assertArrayEquals(new byte[]{(byte) 255}, MT10GCalendar.syncEndPayload(1000));
    }

    @Test
    public void onlyTheFourEventCommandsAreAllowed() {
        assertTrue(MT10GCommands.isAllowed(72, 8));
        assertTrue(MT10GCommands.isAllowed(72, 9));
        assertTrue(MT10GCommands.isAllowed(72, 10));
        assertTrue(MT10GCommands.isAllowed(72, 11));
        assertFalse(MT10GCommands.isAllowed(72, 2)); // the list request is not sent
        assertFalse(MT10GCommands.isAllowed(72, 6));
    }
}
