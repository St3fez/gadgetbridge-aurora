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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** What the watch pushes while the realtime mode is on: the day's steps and calories, and the sleep state. */
public class MT10GRealtimeTest {
    /** One 20-byte record: walking steps, running steps, calories, distance (float), duration. */
    private static byte[] record(final int walk, final int run, final int calories, final float distance, final int duration) {
        final ByteBuffer b = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(walk).putInt(run).putInt(calories).putFloat(distance).putInt(duration);
        return b.array();
    }

    @Test
    public void aRecordGivesTheDaysTotals() {
        final MT10GRealtime.SportTotals totals = MT10GRealtime.sportTotals(record(1234, 56, 78, 2.5f, 600));
        assertNotNull(totals);
        assertEquals(1234, totals.walkSteps);
        assertEquals(56, totals.runSteps);
        assertEquals(1290, totals.steps());
        assertEquals(78, totals.calories);
        assertEquals(2.5f, totals.distance, 0.0001f);
        assertEquals(600, totals.durationSeconds);
    }

    @Test
    public void severalRecordsGiveTheLastOne() {
        final byte[] both = new byte[40];
        System.arraycopy(record(10, 0, 1, 0.1f, 5), 0, both, 0, 20);
        System.arraycopy(record(20, 0, 2, 0.2f, 9), 0, both, 20, 20);
        final MT10GRealtime.SportTotals totals = MT10GRealtime.sportTotals(both);
        assertNotNull(totals);
        assertEquals(20, totals.walkSteps);
    }

    @Test
    public void aBlockThatIsNotWholeRecordsIsRefused() {
        assertNull(MT10GRealtime.sportTotals(null));
        assertNull(MT10GRealtime.sportTotals(new byte[0]));
        assertNull(MT10GRealtime.sportTotals(new byte[19]));
        assertNull(MT10GRealtime.sportTotals(new byte[21]));
    }

    @Test
    public void aNegativeCountIsNotATotal() {
        assertNull(MT10GRealtime.sportTotals(record(-5, 0, 0, 0f, 0)));
    }

    @Test
    public void theWatchIsAnsweredWithASingleZero() {
        assertArrayEquals(new byte[]{0}, MT10GRealtime.answer());
    }

    @Test
    public void aSummaryNamesTheNumbersWithoutTheRawBytes() {
        assertEquals("steps=1290 (walk 1234, run 56) calories=78 distance=2.50 duration=600s",
                MT10GRealtime.sportTotals(record(1234, 56, 78, 2.5f, 600)).summary());
    }

    @Test
    public void theRealtimeCommandsAreAllowedForTheWorkoutMode() {
        assertTrue(MT10GCommands.isAllowed(77, 2)); // the answer to each pushed record
        assertTrue(MT10GCommands.isAllowed(77, 10)); // the request for the sleep state
    }
}
