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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class MT10GProbeTest {
    private static byte[] fsStartReply(final int status, final int size) {
        return new byte[]{(byte) status, (byte) size, (byte) (size >> 8), (byte) (size >> 16), (byte) (size >> 24)};
    }

    private static byte[] filled(final int length, final int value) {
        final byte[] out = new byte[length];
        Arrays.fill(out, (byte) value);
        return out;
    }

    // ---- what may be sent ------------------------------------------------------------------------

    @Test
    public void onlyTheReadingCommandsAreOnTheProbeList() {
        assertTrue(MT10GProbe.isProbeAllowed(65, 32)); // band file system: start, data request, end
        assertTrue(MT10GProbe.isProbeAllowed(65, 33));
        assertTrue(MT10GProbe.isProbeAllowed(65, 34));
        for (final int id : new int[]{1, 2, 7, 8}) { // factory: echo, rom, serial number, read flag
            assertTrue(MT10GProbe.isProbeAllowed(66, id));
        }
    }

    @Test
    public void writesTestsMemoryDumpAndUpdatesAreNotOnTheProbeList() {
        assertFalse(MT10GProbe.isProbeAllowed(66, 3)); // test on band (manual): starts a test
        assertFalse(MT10GProbe.isProbeAllowed(66, 4));
        assertFalse(MT10GProbe.isProbeAllowed(66, 5));
        assertFalse(MT10GProbe.isProbeAllowed(66, 6)); // write flag
        assertFalse(MT10GProbe.isProbeAllowed(66, 9)); // write failure code
        assertFalse(MT10GProbe.isProbeAllowed(65, 16)); // memory dump
        assertFalse(MT10GProbe.isProbeAllowed(65, 17));
        assertFalse(MT10GProbe.isProbeAllowed(33, 1)); // firmware update
        assertFalse(MT10GProbe.isProbeAllowed(87, 11)); // factory reset
    }

    @Test
    public void theProbeCommandsAreNotInTheNormalAllowList() {
        assertFalse(MT10GCommands.isAllowed(65, 32));
        assertFalse(MT10GCommands.isAllowed(66, 7));
        assertFalse(MT10GCommands.isAllowed(66, 3));
    }

    // ---- the manual factory test: the one command that starts something on the watch ---------------------

    @Test
    public void onlyTheManualTestStartIsOnTheTestList() {
        assertTrue(MT10GProbe.isTestAllowed(66, 3)); // test on band, manual (driven by the watch screen)
        assertFalse(MT10GProbe.isTestAllowed(66, 4)); // the automatic test runs by itself and may write results
        assertFalse(MT10GProbe.isTestAllowed(66, 5)); // the test driven by the phone
        assertFalse(MT10GProbe.isTestAllowed(66, 6)); // write flag
        assertFalse(MT10GProbe.isTestAllowed(66, 9)); // write failure code
        assertFalse(MT10GProbe.isTestAllowed(66, 8)); // the reads are on the probe list, not here
        assertFalse(MT10GProbe.isTestAllowed(65, 16));
        assertFalse(MT10GProbe.isTestAllowed(87, 11));
    }

    @Test
    public void theManualTestReadsTheFlagFirstThenStartsTheTest() {
        final MT10GProbe probe = new MT10GProbe();
        final List<MT10GProbe.Step> first = probe.startFactoryTest();
        assertEquals(1, first.size());
        assertEquals(66, first.get(0).cls);
        assertEquals(8, first.get(0).id); // read flag, before

        final List<MT10GProbe.Step> second = probe.onFrame(66, 8, new byte[]{1});
        assertEquals(1, second.size());
        assertEquals(66, second.get(0).cls);
        assertEquals(3, second.get(0).id);
        assertNull(second.get(0).data);
        assertTrue(probe.factoryLog().contains("flag before"));
        assertTrue(probe.factoryLog().contains("01"));
        assertFalse(probe.isFinished());
    }

    @Test
    public void ifTheFlagIsNotAnsweredTheTestStartsAnyway() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startFactoryTest();
        final List<MT10GProbe.Step> steps = probe.onTimeout();
        assertEquals(3, steps.get(0).id);
        assertTrue(probe.factoryLog().contains("flag before"));
        assertTrue(probe.factoryLog().toLowerCase().contains("no answer"));
    }

    @Test
    public void afterTheStartOnlyListensAndKeepsEveryFactoryFrame() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startFactoryTest();
        probe.onFrame(66, 8, new byte[]{1});
        assertTrue(probe.onFrame(66, 3, new byte[]{0}).isEmpty()); // the watch's answer to the start
        assertTrue(probe.onFrame(66, 10, new byte[]{1, 2}).isEmpty()); // data the watch pushes
        assertTrue(probe.factoryLog().contains("66/3"));
        assertTrue(probe.factoryLog().contains("66/10"));
        assertFalse(probe.isFinished());
        assertTrue(probe.onTimeout().isEmpty()); // the listening window is over
        assertTrue(probe.isFinished());
        assertTrue(probe.isSuccess());
    }

    @Test
    public void theTimeoutsFitEachPhase() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startBandFs();
        assertEquals(20000L, probe.timeoutMillis());
        probe.startFactory();
        assertEquals(4000L, probe.timeoutMillis());
        probe.startFactoryTest();
        assertEquals(4000L, probe.timeoutMillis()); // waiting for the flag
        probe.onFrame(66, 8, new byte[]{1});
        assertEquals(15000L, probe.timeoutMillis()); // listening after the start
    }

    @Test
    public void abortingTheManualTestSendsNothing() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startFactoryTest();
        probe.onFrame(66, 8, new byte[]{1});
        assertTrue(probe.abort("stop").isEmpty());
        assertTrue(probe.isFinished());
    }

    // ---- the band file system read ----------------------------------------------------------------

    @Test
    public void theFileSystemReadStartsWithAnEmptyStartCommand() {
        final MT10GProbe probe = new MT10GProbe();
        final List<MT10GProbe.Step> steps = probe.startBandFs();
        assertEquals(1, steps.size());
        assertEquals(65, steps.get(0).cls);
        assertEquals(32, steps.get(0).id);
        assertNull(steps.get(0).data);
        assertTrue(probe.isActive());
    }

    @Test
    public void aGoodStartReplyAsksForTheDataFromOffsetZero() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startBandFs();
        final List<MT10GProbe.Step> steps = probe.onFrame(65, 32, fsStartReply(0, 1000));
        assertEquals(1, steps.size());
        assertEquals(33, steps.get(0).id);
        assertArrayEquals(new byte[]{0, 0, 0, 0}, steps.get(0).data);
        assertEquals(1000, probe.expectedBytes());
    }

    @Test
    public void everyDataBlockIsKeptAndTheNextOffsetIsAskedUntilTheEndThenTheEndIsSent() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startBandFs();
        probe.onFrame(65, 32, fsStartReply(0, 1000));
        final List<MT10GProbe.Step> second = probe.onFrame(65, 33, filled(600, 0xA1));
        assertEquals(1, second.size());
        assertEquals(33, second.get(0).id);
        assertArrayEquals(new byte[]{(byte) 0x58, 0x02, 0, 0}, second.get(0).data); // 600 little endian
        assertFalse(probe.isFinished());

        final List<MT10GProbe.Step> last = probe.onFrame(65, 33, filled(400, 0xB2));
        assertEquals(1, last.size());
        assertEquals(34, last.get(0).id); // the end command
        assertTrue(probe.isFinished());
        assertTrue(probe.isSuccess());
        assertEquals(1000, probe.bandFsBytes().length);
        assertEquals((byte) 0xA1, probe.bandFsBytes()[0]);
        assertEquals((byte) 0xB2, probe.bandFsBytes()[999]);
    }

    @Test
    public void aRefusedStartIsReportedByNameAndNothingMoreIsSent() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startBandFs();
        final List<MT10GProbe.Step> steps = probe.onFrame(65, 32, fsStartReply(2, 0));
        assertTrue(steps.isEmpty());
        assertTrue(probe.isFinished());
        assertFalse(probe.isSuccess());
        assertEquals("GET_NOT_ENABLE", probe.failure());
    }

    @Test
    public void everyStatusCodeHasAName() {
        assertEquals("OK", MT10GProbe.statusName(0));
        assertEquals("KO", MT10GProbe.statusName(1));
        assertEquals("GET_NOT_ENABLE", MT10GProbe.statusName(2));
        assertEquals("DIR_READ_ERR", MT10GProbe.statusName(3));
        assertEquals("FILE_READ_ERR", MT10GProbe.statusName(4));
        assertEquals("MALLOC_ERR", MT10GProbe.statusName(5));
        assertEquals("ERR_MAX", MT10GProbe.statusName(6));
        assertEquals("UNKNOWN(9)", MT10GProbe.statusName(9));
    }

    @Test
    public void aZeroSizeIsAFailure() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startBandFs();
        assertTrue(probe.onFrame(65, 32, fsStartReply(0, 0)).isEmpty());
        assertTrue(probe.isFinished());
        assertFalse(probe.isSuccess());
    }

    @Test
    public void aBigFileIsReadOnlyUpToTheCapThenTheEndIsSent() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startBandFs();
        probe.onFrame(65, 32, fsStartReply(0, 50_000_000));
        assertEquals(MT10GProbe.MAX_FS_BYTES, probe.expectedBytes());
        // a single block that reaches the cap
        final List<MT10GProbe.Step> steps = probe.onFrame(65, 33, filled(MT10GProbe.MAX_FS_BYTES, 1));
        assertEquals(34, steps.get(0).id);
        assertTrue(probe.isSuccess());
        assertEquals(MT10GProbe.MAX_FS_BYTES, probe.bandFsBytes().length);
    }

    @Test
    public void anEmptyDataBlockStopsTheReadAndSendsTheEnd() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startBandFs();
        probe.onFrame(65, 32, fsStartReply(0, 1000));
        final List<MT10GProbe.Step> steps = probe.onFrame(65, 33, new byte[0]);
        assertEquals(34, steps.get(0).id);
        assertTrue(probe.isFinished());
        assertFalse(probe.isSuccess());
    }

    @Test
    public void abortingSendsTheEndOnlyWhenTheWatchWasToldToStart() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startBandFs();
        final List<MT10GProbe.Step> steps = probe.abort("timeout");
        assertEquals(1, steps.size());
        assertEquals(34, steps.get(0).id);
        assertEquals("timeout", probe.failure());
        assertTrue(probe.isFinished());
        assertTrue(new MT10GProbe().abort("x").isEmpty()); // nothing was started
    }

    @Test
    public void framesOfOtherCommandsAreIgnoredWhileReading() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startBandFs();
        assertTrue(probe.onFrame(87, 8, new byte[]{1}).isEmpty());
        assertFalse(probe.isFinished());
    }

    // ---- the factory interface reads ------------------------------------------------------------------

    @Test
    public void theFactoryReadsGoOneAtATimeInOrder() {
        final MT10GProbe probe = new MT10GProbe();
        final List<MT10GProbe.Step> first = probe.startFactory();
        assertEquals(1, first.size());
        assertEquals(66, first.get(0).cls);
        assertEquals(1, first.get(0).id);
        assertNull(first.get(0).data);

        List<MT10GProbe.Step> next = probe.onFrame(66, 1, new byte[]{0x41, 0x42});
        assertEquals(2, next.get(0).id);
        next = probe.onFrame(66, 2, new byte[]{1});
        assertEquals(7, next.get(0).id);
        next = probe.onFrame(66, 7, new byte[]{9});
        assertEquals(8, next.get(0).id);
        assertFalse(probe.isFinished());
        next = probe.onFrame(66, 8, new byte[]{0});
        assertTrue(next.isEmpty());
        assertTrue(probe.isFinished());
        assertTrue(probe.isSuccess());
    }

    @Test
    public void theFactoryLogShowsEveryAnswerInHex() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startFactory();
        probe.onFrame(66, 1, new byte[]{0x41, (byte) 0xFF});
        assertTrue(probe.factoryLog().contains("66/1"));
        assertTrue(probe.factoryLog().contains("41 ff"));
    }

    @Test
    public void aSilentCommandIsSkippedAfterATimeout() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startFactory();
        final List<MT10GProbe.Step> next = probe.onTimeout(); // the watch never answered 66/1
        assertEquals(2, next.get(0).id);
        assertTrue(probe.factoryLog().contains("66/1"));
        assertTrue(probe.factoryLog().toLowerCase().contains("no answer"));
    }

    @Test
    public void anAnswerToAnotherFactoryCommandDoesNotAdvance() {
        final MT10GProbe probe = new MT10GProbe();
        probe.startFactory();
        assertTrue(probe.onFrame(66, 7, new byte[]{1}).isEmpty());
        assertFalse(probe.isFinished());
    }
}
