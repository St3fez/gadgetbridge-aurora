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

import java.util.Locale;

/**
 * What the watch pushes while the realtime mode is on (the workout mode switches it on): the running totals of
 * the day as one 20-byte record (walking steps, running steps, calories, distance as a float, duration in
 * seconds, each little endian), and the sleep state. The official app answered every pushed record with a
 * single zero byte.
 */
public final class MT10GRealtime {
    /** The watch pushes the day's totals (77,2); the answer uses the same id. */
    public static final int ID_SPORT = 2;
    /** Asks for the sleep state (77,10); the watch answers with the same id. */
    public static final int ID_SLEEP = 10;

    private static final int RECORD_SIZE = 20;

    private MT10GRealtime() {
    }

    /** The totals of the day as the watch counts them. */
    public static final class SportTotals {
        public final int walkSteps;
        public final int runSteps;
        public final int calories;
        public final float distance;
        public final int durationSeconds;

        SportTotals(final int walkSteps, final int runSteps, final int calories, final float distance, final int durationSeconds) {
            this.walkSteps = walkSteps;
            this.runSteps = runSteps;
            this.calories = calories;
            this.distance = distance;
            this.durationSeconds = durationSeconds;
        }

        public int steps() {
            return walkSteps + runSteps;
        }

        /** The numbers only, to be written next to the raw bytes. */
        public String summary() {
            return String.format(Locale.ROOT, "steps=%d (walk %d, run %d) calories=%d distance=%.2f duration=%ds",
                    steps(), walkSteps, runSteps, calories, distance, durationSeconds);
        }
    }

    /** The totals of the last record in a block of whole 20-byte records, or null if the block is anything else. */
    @Nullable
    public static SportTotals sportTotals(@Nullable final byte[] item) {
        if (item == null || item.length == 0 || item.length % RECORD_SIZE != 0) {
            return null;
        }
        final int at = item.length - RECORD_SIZE;
        final int walk = le32(item, at);
        final int run = le32(item, at + 4);
        final int calories = le32(item, at + 8);
        if (walk < 0 || run < 0 || calories < 0) {
            return null;
        }
        return new SportTotals(walk, run, calories, Float.intBitsToFloat(le32(item, at + 12)), le32(item, at + 16));
    }

    /** The answer to a pushed record. */
    public static byte[] answer() {
        return new byte[]{0};
    }

    private static int le32(final byte[] b, final int at) {
        return (b[at] & 0xFF) | ((b[at + 1] & 0xFF) << 8) | ((b[at + 2] & 0xFF) << 16) | ((b[at + 3] & 0xFF) << 24);
    }
}
