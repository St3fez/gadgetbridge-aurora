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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public class MT10GControlsTest {
    private static MT10GControls.Request decode(final int cls, final int id) {
        return MT10GControls.decode(cls, id, new byte[]{0});
    }

    private static String repeat(final String s, final int n) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    @Test
    public void musicKeysOfTheWatchBecomeRequests() {
        assertEquals(MT10GControls.Request.MEDIA_PLAY, decode(75, 2));
        assertEquals(MT10GControls.Request.MEDIA_PAUSE, decode(75, 3));
        assertEquals(MT10GControls.Request.MEDIA_PAUSE, decode(75, 4)); // stop
        assertEquals(MT10GControls.Request.MEDIA_NEXT, decode(75, 5));
        assertEquals(MT10GControls.Request.MEDIA_PREVIOUS, decode(75, 6));
        assertEquals(MT10GControls.Request.MEDIA_VOLUME_UP, decode(75, 7));
        assertEquals(MT10GControls.Request.MEDIA_VOLUME_DOWN, decode(75, 8));
    }

    @Test
    public void theMusicScreenOpensWithAOneAndClosesWithAnythingElse() {
        assertEquals(MT10GControls.Request.MEDIA_OPEN, MT10GControls.decode(75, 1, new byte[]{1}));
        assertEquals(MT10GControls.Request.MEDIA_CLOSE, MT10GControls.decode(75, 1, new byte[]{0}));
        assertEquals(MT10GControls.Request.MEDIA_CLOSE, MT10GControls.decode(75, 1, new byte[0]));
        assertEquals(MT10GControls.Request.MEDIA_CLOSE, MT10GControls.decode(75, 1, null));
    }

    @Test
    public void callButtonsFindMyPhoneAndCameraAreRecognised() {
        assertEquals(MT10GControls.Request.CALL_SILENCE, decode(80, 1));
        assertEquals(MT10GControls.Request.CALL_REJECT, decode(80, 2));
        assertEquals(MT10GControls.Request.FIND_PHONE_START, decode(82, 1));
        assertEquals(MT10GControls.Request.FIND_PHONE_STOP, decode(82, 3));
        assertEquals(MT10GControls.Request.CAMERA_OPEN, decode(74, 1));
        assertEquals(MT10GControls.Request.CAMERA_SHOOT, decode(74, 2));
        assertEquals(MT10GControls.Request.CAMERA_EXIT, decode(74, 3));
    }

    @Test
    public void anythingElseIsNotARequest() {
        assertNull(decode(75, 100)); // what Aurora sends, not what the watch asks
        assertNull(decode(80, 103));
        assertNull(decode(96, 1)); // weather is handled elsewhere
        assertNull(decode(0, 0));
    }

    @Test
    public void musicInfoIsArtistThenTitleEachWithALengthByte() {
        final byte[] info = MT10GControls.musicInfo("Daft Punk", "One More Time");
        final byte[] expected = new byte[2 + 9 + 13];
        expected[0] = 9;
        System.arraycopy("Daft Punk".getBytes(StandardCharsets.UTF_8), 0, expected, 1, 9);
        expected[10] = 13;
        System.arraycopy("One More Time".getBytes(StandardCharsets.UTF_8), 0, expected, 11, 13);
        assertArrayEquals(expected, info);
    }

    @Test
    public void musicInfoWithoutArtistStartsWithAZeroLength() {
        assertArrayEquals(new byte[]{0, 2, 'H', 'i'}, MT10GControls.musicInfo(null, "Hi"));
        assertArrayEquals(new byte[]{2, 'D', 'J', 0}, MT10GControls.musicInfo("DJ", null));
        assertArrayEquals(new byte[]{0, 0}, MT10GControls.musicInfo(null, null));
    }

    @Test
    public void longMusicTextIsCutAtSixtyBytes() {
        final byte[] info = MT10GControls.musicInfo(repeat("a", 100), "x");
        assertEquals(60, info[0]);
        assertEquals(1 + 60 + 1 + 1, info.length);
    }

    @Test
    public void musicTextIsNeverCutInTheMiddleOfACharacter() {
        // 1 + 19 euro signs of 3 bytes = 58 bytes; a 20th euro sign would reach 61
        final String text = "a" + repeat("€", 30);
        final byte[] info = MT10GControls.musicInfo(text, null);
        assertEquals(58, info[0]);
        final byte[] sent = Arrays.copyOfRange(info, 1, 1 + 58);
        assertEquals("a" + repeat("€", 19), new String(sent, StandardCharsets.UTF_8));
    }

    @Test
    public void playStateIsOneByte() {
        assertArrayEquals(new byte[]{1}, MT10GControls.playState(true));
        assertArrayEquals(new byte[]{0}, MT10GControls.playState(false));
    }

    @Test
    public void theCallerIsTheNameAsUtf8() {
        assertArrayEquals("Mario Rossi".getBytes(StandardCharsets.UTF_8), MT10GControls.caller("Mario Rossi"));
        assertArrayEquals(new byte[0], MT10GControls.caller(null));
    }

    @Test
    public void aLongCallerNameIsCutOnACharacterBoundary() {
        final byte[] caller = MT10GControls.caller(repeat("è", 40)); // 2 bytes each
        assertEquals(32, caller.length);
        assertEquals(repeat("è", 16), new String(caller, StandardCharsets.UTF_8));
    }

    @Test
    public void onlyWhatAuroraSendsIsAllowedToBeWritten() {
        assertTrue(MT10GCommands.isAllowed(75, 100));
        assertTrue(MT10GCommands.isAllowed(75, 101));
        assertTrue(MT10GCommands.isAllowed(80, 100));
        assertTrue(MT10GCommands.isAllowed(80, 101));
        assertTrue(MT10GCommands.isAllowed(80, 103));
        assertTrue(MT10GCommands.isAllowed(82, 6));
        assertTrue(MT10GCommands.isAllowed(82, 8));
        assertTrue(MT10GCommands.isAllowed(74, 100));
        assertTrue(MT10GCommands.isAllowed(74, 101));
        assertTrue(MT10GCommands.isAllowed(74, 102));
        assertTrue(MT10GCommands.isAllowed(74, 103));
    }

    @Test
    public void whatTheWatchSendsIsNeverWrittenBack() {
        assertFalse(MT10GCommands.isAllowed(75, 2));
        assertFalse(MT10GCommands.isAllowed(80, 2));
        assertFalse(MT10GCommands.isAllowed(82, 1));
        assertFalse(MT10GCommands.isAllowed(74, 2));
        assertFalse(MT10GCommands.isAllowed(83, 1)); // SOS call
        assertFalse(MT10GCommands.isAllowed(80, 108)); // saving contacts
    }
}
