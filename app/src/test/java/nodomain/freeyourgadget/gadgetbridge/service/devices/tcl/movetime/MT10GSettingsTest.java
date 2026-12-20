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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class MT10GSettingsTest {
    /** The answer a real MT10G gave to GET_MAINCODE_VERSION on 2026-11-17. */
    private static final String REAL_VERSION =
            "MT10G-2CLCWE1@U1100000BL00@B10A8000D170419@M10BF000D170705@R10A8000D170419@S10BF000D170705@Q10BF000D170705@HW VER ERROR";

    @Test
    public void theBlockModeIsOnFlagStartAndEnd() {
        assertArrayEquals(new byte[]{1, 1, 22, 0, 6, 30}, MT10GSettings.blockMode(true, 22, 0, 6, 30));
        assertArrayEquals(new byte[]{1, 0, 22, 0, 6, 30}, MT10GSettings.blockMode(false, 22, 0, 6, 30));
    }

    @Test(expected = IllegalArgumentException.class)
    public void anHourAfterMidnightIsRejected() {
        MT10GSettings.blockMode(true, 24, 0, 6, 0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void aMinuteOverFiftyNineIsRejected() {
        MT10GSettings.blockMode(true, 22, 0, 6, 60);
    }

    @Test(expected = IllegalArgumentException.class)
    public void aNegativeTimeIsRejected() {
        MT10GSettings.blockMode(true, -1, 0, 6, 0);
    }

    @Test
    public void theRealVersionAnswerGivesModelAndMainCode() {
        final MT10GSettings.Version version = MT10GSettings.parseVersion(REAL_VERSION.getBytes(StandardCharsets.US_ASCII));
        assertNotNull(version);
        assertEquals("MT10G-2CLCWE1", version.model);
        assertEquals("10BF000D170705", version.mainCode);
    }

    @Test
    public void trailingZeroBytesOfTheAnswerAreIgnored() {
        final byte[] raw = (REAL_VERSION + "\0\0").getBytes(StandardCharsets.US_ASCII);
        assertEquals("10BF000D170705", MT10GSettings.parseVersion(raw).mainCode);
    }

    @Test
    public void somethingThatIsNotAVersionGivesNull() {
        assertNull(MT10GSettings.parseVersion(null));
        assertNull(MT10GSettings.parseVersion(new byte[0]));
        assertNull(MT10GSettings.parseVersion("hello".getBytes(StandardCharsets.US_ASCII)));
        assertNull(MT10GSettings.parseVersion("MT10G@U1@B2".getBytes(StandardCharsets.US_ASCII))); // no main code
    }

    @Test
    public void theSettingsAuroraSendsAreAllowed() {
        assertTrue(MT10GCommands.isAllowed(87, 14)); // block mode
        assertTrue(MT10GCommands.isAllowed(87, 114)); // version read
        assertTrue(MT10GCommands.isAllowed(87, 5)); // SET_PROFILE
        assertTrue(MT10GCommands.isAllowed(87, 10)); // SET_TARGET
        assertTrue(MT10GCommands.isAllowed(87, 134)); // music control switch
        assertTrue(MT10GCommands.isAllowed(87, 135)); // camera control switch
        assertTrue(MT10GCommands.isAllowed(87, 137)); // video control switch
        assertTrue(MT10GCommands.isAllowed(87, 152)); // SEND_WATCH_FACE_DATA: the face descriptor
    }

    @Test
    public void theDangerousOrUnknownSettingsStayForbidden() {
        assertFalse(MT10GCommands.isAllowed(87, 112)); // GET_UBOOT_VERSION: not needed
        assertFalse(MT10GCommands.isAllowed(87, 12)); // SYNC_SETTINGS_BLACK_LIGHT: range unknown
        assertFalse(MT10GCommands.isAllowed(87, 11)); // factory reset
        assertFalse(MT10GCommands.isAllowed(87, 132)); // SOS switch: would arm the SOS call
        assertFalse(MT10GCommands.isAllowed(87, 147)); // wallpaper removed
        assertFalse(MT10GCommands.isAllowed(87, 148)); // wallpaper colour
        assertFalse(MT10GCommands.isAllowed(87, 153)); // all watch face data
        // the type 1 (older watches) background commands and face selector are not part of the type 2 flow
        assertFalse(MT10GCommands.isAllowed(87, 144)); // wallpaper start
        assertFalse(MT10GCommands.isAllowed(87, 149)); // GET_WATCH_DATA
        assertFalse(MT10GCommands.isAllowed(87, 150)); // SET_WATCH_DATA
    }

    // ---- watch face descriptor (SEND_WATCH_FACE_DATA), the type 2 flow of the official app -----

    @Test
    public void theFaceDescriptorIsTwelveBytesEndingWithThePictureLength() {
        assertArrayEquals(new byte[]{3, 0, 2, (byte) 0xFF, 2, 0, 0, 0, (byte) 0xAC, 0x40, 0, 0},
                MT10GSettings.watchFaceData(3, 0, 16556));
        assertArrayEquals(new byte[]{0, 4, 2, (byte) 0xFF, 2, 0, 0, 0, 1, 0, 1, 0},
                MT10GSettings.watchFaceData(0, 4, 0x10001));
    }

    @Test(expected = IllegalArgumentException.class)
    public void aFaceTypeOverFiveIsRejected() {
        MT10GSettings.watchFaceData(6, 0, 100);
    }

    @Test(expected = IllegalArgumentException.class)
    public void aNegativeFaceTypeIsRejected() {
        MT10GSettings.watchFaceData(-1, 0, 100);
    }

    @Test(expected = IllegalArgumentException.class)
    public void aNeedleStyleOverFourIsRejected() {
        MT10GSettings.watchFaceData(0, 5, 100);
    }

    @Test(expected = IllegalArgumentException.class)
    public void anEmptyPictureIsRejected() {
        MT10GSettings.watchFaceData(0, 0, 0);
    }

    @Test
    public void aLookIsTheFaceTypeAndTheNeedleStyleSeparatedByAColon() {
        // face type 3 is the digital face, needle 3 its second dial (time and date); 0:1 is the classic with white hands
        assertArrayEquals(new int[]{3, 3}, MT10GSettings.look("3:3"));
        assertArrayEquals(new int[]{0, 1}, MT10GSettings.look("0:1"));
        assertArrayEquals(new int[]{0, 0}, MT10GSettings.look("0:0"));
        assertArrayEquals(new int[]{5, 4}, MT10GSettings.look(" 5:4 "));
    }

    @Test
    public void aMissingOrBrokenLookGivesTheDefaultBigDigitalFace() {
        assertArrayEquals(new int[]{3, 0}, MT10GSettings.look(null));
        assertArrayEquals(new int[]{3, 0}, MT10GSettings.look(""));
        assertArrayEquals(new int[]{3, 0}, MT10GSettings.look("3"));
        assertArrayEquals(new int[]{3, 0}, MT10GSettings.look("abc"));
        assertArrayEquals(new int[]{3, 0}, MT10GSettings.look("6:0")); // no such face type
        assertArrayEquals(new int[]{3, 0}, MT10GSettings.look("0:5")); // no such needle style
        assertArrayEquals(new int[]{3, 0}, MT10GSettings.look("-1:0"));
        assertArrayEquals(new int[]{3, 0}, MT10GSettings.look("1")); // the old setting value: face one
        assertEquals("3:0", MT10GSettings.DEFAULT_LOOK);
    }

    // ---- profile and goals ---------------------------------------------------------------------

    @Test
    public void theProfileIsSixteenBytesOfHeightWeightGenderAndAge() {
        assertArrayEquals(new byte[]{1, 0, 0, 0, (byte) 170, 0, 0, 0, 65, 0, 0, 0, 1, 38, 0, 0},
                MT10GSettings.profile(170, 65, true, 38));
        assertArrayEquals(new byte[]{1, 0, 0, 0, (byte) 160, 0, 0, 0, 50, 0, 0, 0, 0, 25, 0, 0},
                MT10GSettings.profile(160, 50, false, 25));
    }

    @Test
    public void aMissingHeightOrWeightGetsTheDefaultOfThatGender() {
        final byte[] man = MT10GSettings.profile(0, 0, true, 30);
        assertEquals(170, man[4] & 0xFF);
        assertEquals(70, man[8] & 0xFF);
        final byte[] woman = MT10GSettings.profile(-1, -5, false, 30);
        assertEquals(160, woman[4] & 0xFF);
        assertEquals(50, woman[8] & 0xFF);
    }

    @Test
    public void absurdValuesAreHeldInsideSaneLimits() {
        final byte[] tall = MT10GSettings.profile(400, 900, true, 300);
        assertEquals(250, tall[4] & 0xFF);
        assertEquals(250, tall[8] & 0xFF);
        assertEquals(120, tall[13] & 0xFF);
        assertEquals(1, MT10GSettings.profile(170, 70, true, 0)[13] & 0xFF);
        assertEquals(50, MT10GSettings.profile(10, 10, true, 30)[4] & 0xFF);
        assertEquals(20, MT10GSettings.profile(10, 10, true, 30)[8] & 0xFF);
    }

    @Test
    public void theTargetIsFiveLittleEndianNumbers() {
        // steps, calories, distance (m), active seconds, sleep seconds
        assertArrayEquals(new byte[]{0x40, 0x1F, 0, 0, (byte) 0xF4, 0x01, 0, 0, (byte) 0x88, 0x13, 0, 0,
                        0x10, 0x0E, 0, 0, (byte) 0x80, 0x70, 0, 0},
                MT10GSettings.target(8000, 8));
    }

    @Test
    public void aTargetOutsideTheLimitsFallsBackOrIsClamped() {
        assertEquals(10000, targetSteps(MT10GSettings.target(0, 8)));
        assertEquals(10000, targetSteps(MT10GSettings.target(-3, 8)));
        assertEquals(1000, targetSteps(MT10GSettings.target(5, 8)));
        assertEquals(100000, targetSteps(MT10GSettings.target(5000000, 8)));
        assertEquals(4 * 3600, targetSleepSeconds(MT10GSettings.target(8000, 1)));
        assertEquals(12 * 3600, targetSleepSeconds(MT10GSettings.target(8000, 30)));
        assertEquals(8 * 3600, targetSleepSeconds(MT10GSettings.target(8000, 0)));
    }

    private static int targetSteps(final byte[] t) {
        return (t[0] & 0xFF) | ((t[1] & 0xFF) << 8) | ((t[2] & 0xFF) << 16) | ((t[3] & 0xFF) << 24);
    }

    private static int targetSleepSeconds(final byte[] t) {
        return (t[16] & 0xFF) | ((t[17] & 0xFF) << 8) | ((t[18] & 0xFF) << 16) | ((t[19] & 0xFF) << 24);
    }

    @Test
    public void aFeatureSwitchIsOneByteOneOrZero() {
        assertArrayEquals(new byte[]{1}, MT10GSettings.featureSwitch(true));
        assertArrayEquals(new byte[]{0}, MT10GSettings.featureSwitch(false));
    }
}
