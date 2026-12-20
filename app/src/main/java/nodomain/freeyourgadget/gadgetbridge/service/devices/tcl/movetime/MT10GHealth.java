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

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/** The history the watch pushes when asked to synchronise: continuous heart rate records. */
public final class MT10GHealth {
    /** Data type of the continuous heart rate records. */
    public static final int TYPE_HEART_RATE = 7;
    /** Data type of the step/sport records (the acknowledgement of this one carries an index). */
    public static final int TYPE_SPORT = 1;

    /** Data type of the single beats-per-minute measurements. */
    public static final int TYPE_HEART_MEASUREMENT = 2;

    /** Beats per minute outside this range are a failed measurement, not a heart rate. */
    private static final int MIN_BPM = 30;
    private static final int MAX_BPM = 250;

    /** Whether Aurora stores the blocks of this type; the others are kept raw so nothing is lost. */
    public static boolean isDecoded(final int type) {
        return type == TYPE_HEART_RATE || type == TYPE_HEART_MEASUREMENT;
    }

    /** One line for the raw log: the time, the data type and the bytes of the block in hex. */
    public static String rawLine(final long nowMillis, @Nullable final byte[] item) {
        return rawLine(nowMillis, "type=" + dataType(item), item);
    }

    /** Like {@link #rawLine(long, byte[])} for bytes that carry no data type, named by {@code label} instead. */
    public static String rawLine(final long nowMillis, final String label, @Nullable final byte[] item) {
        final StringBuilder line = new StringBuilder();
        line.append(nowMillis).append(' ').append(label).append(' ');
        if (item != null) {
            for (int i = 0; i < item.length; i++) {
                if (i > 0) {
                    line.append(' ');
                }
                line.append(String.format("%02x", item[i] & 0xFF));
            }
        }
        return line.append('\n').toString();
    }

    private static final int RECORD_SIZE = 8;
    private static final int RECORD_READ = 7;
    private static final long EPOCH_2000_MILLIS = 946684800000L;
    /** 2017-01-01 UTC: the watch is from 2017, so anything older is a misread. */
    private static final long EARLIEST_MILLIS = 1483228800000L;
    private static final long DAY_MILLIS = 86400000L;
    private static final long HOUR_MILLIS = 3600000L;

    /** Beats per minute inside the range a heart can have; anything else is a failed measurement. */
    static boolean plausibleBpm(final int bpm) {
        return bpm >= MIN_BPM && bpm <= MAX_BPM;
    }

    /** A record time that is not before the watch existed and not more than a day ahead of the phone. */
    static boolean plausibleTime(final long timestampMillis, final long nowMillis) {
        return timestampMillis >= EARLIEST_MILLIS && timestampMillis <= nowMillis + DAY_MILLIS;
    }

    /** One heart rate record: a minute of the day with the lowest, highest and average beats per minute. */
    public static final class HeartRate {
        public final long timestampMillis;
        public final int min;
        public final int max;
        public final int average;

        HeartRate(final long timestampMillis, final int min, final int max, final int average) {
            this.timestampMillis = timestampMillis;
            this.min = min;
            this.max = max;
            this.average = average;
        }
    }

    private MT10GHealth() {
    }

    /** The data type in the first two bytes (little endian) of a pushed record block, or -1. */
    public static int dataType(@Nullable final byte[] item) {
        if (item == null || item.length < 2) {
            return -1;
        }
        return ((item[1] & 0xFF) << 8) | (item[0] & 0xFF);
    }

    /**
     * Heart rate records of a pushed block (empty for other types). Records the watch left empty, and
     * ones dated before the watch existed or more than a day after {@code nowMillis}, are dropped.
     */
    public static List<HeartRate> heartRates(@Nullable final byte[] item, final TimeZone zone, final long nowMillis) {
        final List<HeartRate> out = new ArrayList<>();
        final int type = dataType(item);
        if (type != TYPE_HEART_RATE && type != TYPE_HEART_MEASUREMENT) {
            return out;
        }
        // after the type: records of 8 bytes, the last one's final byte is not read
        for (int i = 2; i + RECORD_READ <= item.length; i += RECORD_SIZE) {
            final long seconds = (item[i] & 0xFFL) | ((item[i + 1] & 0xFFL) << 8)
                    | ((item[i + 2] & 0xFFL) << 16) | ((item[i + 3] & 0xFFL) << 24);
            final int min;
            final int max;
            final int average;
            if (type == TYPE_HEART_RATE) {
                min = item[i + 4] & 0xFF;
                max = item[i + 5] & 0xFF;
                average = item[i + 6] & 0xFF;
                if (min == 0 || max == 0 || average == 0) {
                    continue;
                }
            } else {
                // a single measurement: the beats per minute are the byte after the time
                final int bpm = item[i + 4] & 0xFF;
                if (!plausibleBpm(bpm)) {
                    continue;
                }
                min = bpm;
                max = bpm;
                average = bpm;
            }
            final long timestamp = toUtcMillis(seconds, zone, nowMillis);
            if (!plausibleTime(timestamp, nowMillis)) {
                continue;
            }
            out.add(new HeartRate(timestamp, min, max, average));
        }
        return out;
    }

    /**
     * The watch stamps records with seconds since 2000-01-01 00:00 UTC (measured on the real watch: a
     * measurement made at 15:15 in Rome carried 14:15). Like the official app, only the part of the zone
     * offset that is not a whole hour is added.
     */
    static long toUtcMillis(final long watchSeconds, final TimeZone zone, final long nowMillis) {
        final long offset = zone.getOffset(nowMillis);
        final long fraction = offset - (offset / HOUR_MILLIS) * HOUR_MILLIS;
        return EPOCH_2000_MILLIS + watchSeconds * 1000L + fraction;
    }

    /** The request that makes the watch push everything after {@code lastIndex} of the step records. */
    public static byte[] syncBegin(final int lastIndex) {
        return new byte[]{0, 0, (byte) lastIndex, (byte) (lastIndex >> 8)};
    }

    /** The answer that makes the watch send the next block: the type of the block it just sent. */
    public static byte[] syncAck(final byte[] item) {
        if (dataType(item) < 0) {
            return new byte[0];
        }
        if (dataType(item) == TYPE_SPORT) {
            return new byte[]{item[0], item[1], 0, 0};
        }
        return new byte[]{item[0], item[1]};
    }
}
