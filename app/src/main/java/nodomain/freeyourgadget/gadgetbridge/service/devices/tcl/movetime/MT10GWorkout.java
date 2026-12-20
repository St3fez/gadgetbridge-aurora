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
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The workout mode: while it is on the watch is switched to realtime synchronisation and asked for its workout
 * data every {@link #POLL_INTERVAL_MS}. Realtime workout records carry the heart rate (minimum, maximum, average)
 * next to the distance, like the continuous heart rate records of the history sync.
 */
public final class MT10GWorkout {
    /** How often the watch is asked for the realtime workout data while the workout mode is on. */
    public static final long POLL_INTERVAL_MS = 30 * 1000L;

    /** A workout mode nobody switched off ends by itself, so the watch does not stay in realtime mode for good. */
    public static final long MAX_DURATION_MS = 3 * 60 * 60 * 1000L;

    /** One realtime workout record: time, steps, calories, distance, speed, duration, then the heart rate. */
    private static final int RECORD_SIZE = 28;
    private static final int OFFSET_MIN = 24;
    private static final int OFFSET_MAX = 25;
    private static final int OFFSET_AVERAGE = 26;

    /** Watch address to the moment the workout mode was switched on. */
    private static final Map<String, Long> STARTED = new ConcurrentHashMap<>();

    private MT10GWorkout() {
    }

    /** The payload of the realtime switch (SET_SYNC): 1 sends data as it happens, 0 goes back to the normal mode. */
    public static byte[] realtimeSwitch(final boolean on) {
        return new byte[]{(byte) (on ? 1 : 0)};
    }

    /**
     * Heart rate records of a realtime workout block. Records without a minimum, maximum and average (the
     * official app needs all three), with an impossible rate or with an implausible date are dropped.
     */
    public static List<MT10GHealth.HeartRate> heartRates(@Nullable final byte[] item, final TimeZone zone, final long nowMillis) {
        final List<MT10GHealth.HeartRate> out = new ArrayList<>();
        if (item == null) {
            return out;
        }
        for (int i = 0; i + RECORD_SIZE <= item.length; i += RECORD_SIZE) {
            final int min = item[i + OFFSET_MIN] & 0xFF;
            final int max = item[i + OFFSET_MAX] & 0xFF;
            final int average = item[i + OFFSET_AVERAGE] & 0xFF;
            if (min == 0 || max == 0 || average == 0 || !MT10GHealth.plausibleBpm(average)) {
                continue;
            }
            final long seconds = (item[i] & 0xFFL) | ((item[i + 1] & 0xFFL) << 8)
                    | ((item[i + 2] & 0xFFL) << 16) | ((item[i + 3] & 0xFFL) << 24);
            final long timestamp = MT10GHealth.toUtcMillis(seconds, zone, nowMillis);
            if (!MT10GHealth.plausibleTime(timestamp, nowMillis)) {
                continue;
            }
            out.add(new MT10GHealth.HeartRate(timestamp, min, max, average));
        }
        return out;
    }

    /** The records in time order, keeping one only when at least {@code intervalMillis} passed since the last one kept. */
    public static List<MT10GHealth.HeartRate> thin(final List<MT10GHealth.HeartRate> records, final long intervalMillis) {
        final List<MT10GHealth.HeartRate> sorted = new ArrayList<>(records);
        Collections.sort(sorted, Comparator.comparingLong(r -> r.timestampMillis));
        final List<MT10GHealth.HeartRate> out = new ArrayList<>();
        long lastKept = Long.MIN_VALUE;
        for (final MT10GHealth.HeartRate record : sorted) {
            if (out.isEmpty() || record.timestampMillis - lastKept >= intervalMillis) {
                out.add(record);
                lastKept = record.timestampMillis;
            }
        }
        return out;
    }

    // ---- state: shared with the button on the device card -------------------------------------------------

    public static void begin(final String address, final long nowMillis) {
        STARTED.put(address, nowMillis);
    }

    public static void end(final String address) {
        STARTED.remove(address);
    }

    public static boolean isActive(final String address, final long nowMillis) {
        final Long started = STARTED.get(address);
        return started != null && nowMillis - started < MAX_DURATION_MS;
    }
}
