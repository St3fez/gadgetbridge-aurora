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

import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * Calendar events for the watch, which keeps its own list and vibrates for the reminders. One event is a fixed
 * block of 234 bytes: id (2), title (50), place (50), notes (100), start date and end date (year since 2000,
 * month, day), start and end minute of the day (2 each), time zone in hours, flags, modify time (4), repeat rule
 * (5), number of reminders, and five reminder slots (2 each, minutes before the start, 0xFFFF when unused).
 */
public final class MT10GCalendar {
    public static final int CLASS_CALENDAR = 72;
    /** Adds an event the watch does not know yet. */
    public static final int ID_ADD = 8;
    /** Replaces an event the watch already has (same id). */
    public static final int ID_UPDATE = 9;
    /** Closes a round of changes; carries how many events the phone has. */
    public static final int ID_SYNC_END = 10;
    /** Removes events: a count and the ids, or the single byte 99 for all of them. */
    public static final int ID_DELETE = 11;

    public static final int PAYLOAD_SIZE = 234;
    private static final int MAX_REMINDERS = 5;
    private static final int NO_REMINDER = 0xFFFF;
    private static final int DELETE_ALL = 99;

    private MT10GCalendar() {
    }

    /** The watch only has 16 bits for an event id, so the phone's id is folded into them. */
    public static int eventId(final long id) {
        return (int) (id ^ (id >>> 16) ^ (id >>> 32) ^ (id >>> 48)) & 0xFFFF;
    }

    /**
     * One event as the watch wants it. Dates and minutes are local; an all-day event keeps the date it is stored
     * with (midnight UTC) so that it does not slip to the day before west of Greenwich. {@code reminderTimes} are
     * absolute times in milliseconds, as Gadgetbridge hands them over; only those at or before the start count.
     */
    public static byte[] eventPayload(final int id, @Nullable final String title, @Nullable final String place,
                                      @Nullable final String notes, final long startMillis, final long endMillis,
                                      final boolean allDay, @Nullable final List<Long> reminderTimes,
                                      final TimeZone zone, final long modifiedMillis) {
        final byte[] p = new byte[PAYLOAD_SIZE];
        putLe16(p, 0, id);
        putText(p, 2, 50, title);
        putText(p, 52, 50, place);
        putText(p, 102, 100, notes);

        final TimeZone dateZone = allDay ? TimeZone.getTimeZone("UTC") : zone;
        putDate(p, 202, startMillis, dateZone);
        putDate(p, 205, endMillis, dateZone);
        putLe16(p, 208, allDay ? 0 : minuteOfDay(startMillis, zone));
        putLe16(p, 210, allDay ? 0 : minuteOfDay(endMillis, zone));
        p[212] = (byte) (zone.getOffset(startMillis) / 3600000);

        int reminders = 0;
        for (int i = 0; i < MAX_REMINDERS; i++) {
            putLe16(p, 224 + 2 * i, NO_REMINDER);
        }
        if (reminderTimes != null) {
            for (final Long time : reminderTimes) {
                if (reminders == MAX_REMINDERS || time == null || time > startMillis) {
                    continue;
                }
                final long minutes = (startMillis - time) / 60000L;
                if (minutes < NO_REMINDER) {
                    putLe16(p, 224 + 2 * reminders, (int) minutes);
                    reminders++;
                }
            }
        }
        p[213] = (byte) ((allDay ? 1 : 0) | (reminders > 0 ? 2 : 0));
        final long seconds = modifiedMillis / 1000L;
        for (int i = 0; i < 4; i++) {
            p[214 + i] = (byte) (seconds >> (8 * i));
        }
        // 218..222: repeat rule, left empty: the phone sends every coming occurrence as its own event
        p[223] = (byte) reminders;
        return p;
    }

    /** The ids of the events to remove: the count, then each id (little endian). */
    public static byte[] deletePayload(final int... ids) {
        final byte[] p = new byte[1 + 2 * ids.length];
        p[0] = (byte) ids.length;
        for (int i = 0; i < ids.length; i++) {
            putLe16(p, 1 + 2 * i, ids[i]);
        }
        return p;
    }

    public static byte[] deleteAllPayload() {
        return new byte[]{DELETE_ALL};
    }

    public static byte[] syncEndPayload(final int eventCount) {
        return new byte[]{(byte) Math.max(0, Math.min(255, eventCount))};
    }

    private static void putLe16(final byte[] b, final int at, final int value) {
        b[at] = (byte) value;
        b[at + 1] = (byte) (value >> 8);
    }

    private static void putDate(final byte[] b, final int at, final long millis, final TimeZone zone) {
        final Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(millis);
        b[at] = (byte) (c.get(Calendar.YEAR) - 2000);
        b[at + 1] = (byte) (c.get(Calendar.MONTH) + 1);
        b[at + 2] = (byte) c.get(Calendar.DAY_OF_MONTH);
    }

    private static int minuteOfDay(final long millis, final TimeZone zone) {
        final Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(millis);
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    /** Writes the text as UTF-8, cut so that no character is split and nothing runs into the next field. */
    private static void putText(final byte[] dst, final int at, final int max, @Nullable final String text) {
        if (text == null) {
            return;
        }
        int used = 0;
        for (int i = 0; i < text.length(); ) {
            final int codePoint = text.codePointAt(i);
            final byte[] bytes = new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8);
            if (used + bytes.length > max) {
                break;
            }
            System.arraycopy(bytes, 0, dst, at + used, bytes.length);
            used += bytes.length;
            i += Character.charCount(codePoint);
        }
    }
}
