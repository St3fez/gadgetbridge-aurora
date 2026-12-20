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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Data items of the MT10G commands that Aurora sends. Framing is done by {@link MT10GFrame}. */
public final class MT10GPayloads {
    private static final int NAME_LENGTH = 32;
    private static final int MAX_TITLE = 64;
    private static final int MAX_TEXT = 240;

    private MT10GPayloads() {
    }

    /** LOGIN (86,2): user name padded to 32 bytes, then 1. */
    public static byte[] login(final String user) {
        final byte[] out = new byte[NAME_LENGTH + 1];
        copyPadded(user, out, 0);
        out[NAME_LENGTH] = 1;
        return out;
    }

    /** BIND (86,1): user name and phone name, each padded to 32 bytes, then 1. */
    public static byte[] bind(final String user, final String phoneName) {
        final byte[] out = new byte[2 * NAME_LENGTH + 1];
        copyPadded(user, out, 0);
        copyPadded(phoneName, out, NAME_LENGTH);
        out[2 * NAME_LENGTH] = 1;
        return out;
    }

    /** SET_TIME (87,4): date, time, timezone hours, flags (24 h), then (12 h + offset) in minutes, LE. */
    public static byte[] time(final int year, final int month, final int day,
                              final int hour, final int minute, final int second,
                              final int tzOffsetSeconds) {
        final int offsetMinutes = 12 * 60 + tzOffsetSeconds / 60;
        return new byte[]{
                (byte) (year - 2000), (byte) month, (byte) day,
                (byte) hour, (byte) minute, (byte) second,
                (byte) (tzOffsetSeconds / 3600), 0,
                (byte) (offsetMinutes & 0xFF), (byte) ((offsetMinutes >> 8) & 0xFF)};
    }

    /** SEND_POSTED_NOTIFICATIONS (81,128). Type 7 = SMS, 1 = missed call (the two seen on the watch). */
    public static byte[] notification(final int type, final int year, final int month, final int day,
                                      final int hour, final int minute, final int second,
                                      final String title, final String text) {
        final byte[] t = limit(title.getBytes(StandardCharsets.UTF_8), MAX_TITLE);
        final byte[] x = limit(text.getBytes(StandardCharsets.UTF_8), MAX_TEXT);
        final byte[] out = new byte[5 + 6 + 1 + t.length + 2 + x.length];
        int i = 0;
        out[i++] = 1;
        out[i++] = (byte) type;
        out[i++] = 0;
        out[i++] = 0;
        out[i++] = 6;
        out[i++] = (byte) (year - 2000);
        out[i++] = (byte) month;
        out[i++] = (byte) day;
        out[i++] = (byte) hour;
        out[i++] = (byte) minute;
        out[i++] = (byte) second;
        out[i++] = (byte) t.length;
        System.arraycopy(t, 0, out, i, t.length);
        i += t.length;
        out[i++] = (byte) (x.length & 0xFF);
        out[i++] = (byte) ((x.length >> 8) & 0xFF);
        System.arraycopy(x, 0, out, i, x.length);
        return out;
    }

    /** SEND_STATUS_NOTIFICATIONS (81,131): which notification types the watch may show. */
    public static byte[] enabledNotificationTypes(final int... types) {
        final byte[] out = new byte[3 + 2 * types.length];
        out[0] = 89;
        out[1] = (byte) types.length;
        out[2] = (byte) types.length;
        for (int i = 0; i < types.length; i++) {
            out[3 + 2 * i] = (byte) types[i];
            out[4 + 2 * i] = 1;
        }
        return out;
    }

    private static void copyPadded(final String s, final byte[] dest, final int offset) {
        final byte[] b = s.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(b, 0, dest, offset, Math.min(b.length, NAME_LENGTH));
    }

    private static byte[] limit(final byte[] b, final int max) {
        return b.length <= max ? b : Arrays.copyOf(b, max);
    }
}
