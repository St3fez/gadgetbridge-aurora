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
import java.util.List;

/**
 * Golden vectors are real frames captured on 2026-11-17 from a TCL MOVETIME MT10G
 * (frames the watch accepted), so these tests pin the exact wire format.
 */
public class MT10GProtocolTest {

    private static byte[] hex(String s) {
        final String clean = s.replace(" ", "");
        final byte[] out = new byte[clean.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(clean.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    private static String zeros(int n) {
        return "00".repeat(n);
    }

    // ---- CRC ----------------------------------------------------------------------------------

    @Test
    public void crcIsCrc16ArcOverClassIdAndPayload() {
        assertEquals(0xB691, MT10GFrame.crc16(hex("57 08 00 00")));
    }

    // ---- building frames ----------------------------------------------------------------------

    @Test
    public void commandWithoutDataCarriesAnEmptyWrappedPayload() {
        // GET_BATTERY_LEVEL (87,8), sequence 11
        assertArrayEquals(hex("baab0c000000040001000000000091b60b0057080000"),
                MT10GFrame.build(11, 87, 8, null));
    }

    @Test
    public void commandWithoutDataUsesTheCommandIdInHeaderAndCrc() {
        // GET_HW_VERSION (87,122), sequence 12
        assertArrayEquals(hex("baab0c000000040001000000000031ad0c00577a0000"),
                MT10GFrame.build(12, 87, 122, null));
    }

    @Test
    public void ackFrameHasAckFlagNoPayloadAndNoCrc() {
        assertArrayEquals(hex("baab0a0000000400010000000100000002005708"),
                MT10GFrame.buildAck(2, 87, 8));
    }

    @Test
    public void loginFrameWrapsThirtyThreeBytePayload() {
        final byte[] expected = hex("baab2d0000000400010000000000e4f964005602" + "2100"
                + "6f70656e7761746368" + zeros(23) + "01");
        assertArrayEquals(expected, MT10GFrame.build(100, 86, 2, MT10GPayloads.login("openwatch")));
    }

    @Test
    public void bindFrameCarriesUserAndPhoneName() {
        final byte[] expected = hex("baab4d0000000400010000000000cdde5a005601" + "4100"
                + "6f70656e7761746368" + zeros(23)
                + "4f70656e57617463682d5043" + zeros(20) + "01");
        assertArrayEquals(expected,
                MT10GFrame.build(90, 86, 1, MT10GPayloads.bind("openwatch", "OpenWatch-PC")));
    }

    @Test
    public void longNamesAreCutToThirtyTwoBytes() {
        final byte[] payload = MT10GPayloads.login("x".repeat(40));
        assertEquals(33, payload.length);
        assertEquals('x', payload[31]);
        assertEquals(1, payload[32]);
    }

    // ---- payload builders ---------------------------------------------------------------------

    @Test
    public void timePayloadIsDateTimeThenTimezoneHoursFlagsAndOffsetMinutes() {
        // 2026-11-17 21:14:58 at UTC+1
        assertArrayEquals(hex("1a0b11150e3a01000c03"),
                MT10GPayloads.time(2026, 11, 17, 21, 14, 58, 3600));
    }

    @Test
    public void timePayloadHandlesNegativeTimezone() {
        // UTC-5 -> hours byte 0xFB, (12-5)*60 = 420 = 0x01A4
        final byte[] p = MT10GPayloads.time(2026, 1, 2, 3, 4, 5, -5 * 3600);
        assertEquals((byte) 0xFB, p[6]);
        assertEquals((byte) 0xA4, p[8]);
        assertEquals((byte) 0x01, p[9]);
    }

    @Test
    public void notificationPayloadLayoutMatchesWhatTheWatchShowed() {
        // type 7 (SMS), 2026-11-17 21:27:38
        assertArrayEquals(
                hex("01070000061a0b11151b26067469706f20371600646f706f206162696c6974617a696f6e652074697069"),
                MT10GPayloads.notification(7, 2026, 11, 17, 21, 27, 38, "tipo 7", "dopo abilitazione tipi"));
    }

    @Test
    public void notificationTitleAndTextAreLimited() {
        final byte[] p = MT10GPayloads.notification(7, 2026, 1, 1, 0, 0, 0,
                "t".repeat(100), "x".repeat(500));
        // 1 type + 1 kind + 2 zero + 1 stamp len + 6 stamp + 1 title len + 64 title + 2 text len + 240 text
        assertEquals(5 + 6 + 1 + 64 + 2 + 240, p.length);
        assertEquals(64, p[11] & 0xFF);
        assertEquals(240, (p[12 + 64] & 0xFF) | ((p[13 + 64] & 0xFF) << 8));
    }

    @Test
    public void notificationUsesUtf8Bytes() {
        final byte[] p = MT10GPayloads.notification(7, 2026, 1, 1, 0, 0, 0, "è", "ok");
        assertEquals(2, p[11]); // "è" is two bytes in UTF-8
        assertArrayEquals("è".getBytes(StandardCharsets.UTF_8), new byte[]{p[12], p[13]});
    }

    @Test
    public void notificationStatusListsEveryEnabledType() {
        assertArrayEquals(
                hex("5913130101020103010401050106010701080109010a010b010c010d010e010f011001110112011301"),
                MT10GPayloads.enabledNotificationTypes(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19));
    }

    // ---- command allow-list -------------------------------------------------------------------

    @Test
    public void everyCommandAuroraSendsIsOnTheAllowList() {
        assertTrue(MT10GCommands.isAllowed(MT10GCommands.CLASS_ACCOUNT, MT10GCommands.ID_BIND));
        assertTrue(MT10GCommands.isAllowed(MT10GCommands.CLASS_ACCOUNT, MT10GCommands.ID_LOGIN));
        assertTrue(MT10GCommands.isAllowed(MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_SET_TIME));
        assertTrue(MT10GCommands.isAllowed(MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_BATTERY));
        assertTrue(MT10GCommands.isAllowed(MT10GCommands.CLASS_NOTIFICATION, MT10GCommands.ID_NOTIFICATION_POST));
        assertTrue(MT10GCommands.isAllowed(MT10GCommands.CLASS_NOTIFICATION, MT10GCommands.ID_NOTIFICATION_STATUS));
    }

    @Test
    public void everyWeatherCommandIsOnTheAllowList() {
        for (int id = MT10GCommands.ID_WEATHER_LOCATION; id <= MT10GCommands.ID_WEATHER_LOCATION_KEY; id++) {
            assertTrue("weather id " + id, MT10GCommands.isAllowed(MT10GCommands.CLASS_WEATHER, id));
        }
    }

    @Test
    public void weatherIdsOutsideTheKnownRangeAreNotAllowed() {
        assertFalse(MT10GCommands.isAllowed(MT10GCommands.CLASS_WEATHER, 0));
        assertFalse(MT10GCommands.isAllowed(MT10GCommands.CLASS_WEATHER, 8));
    }

    @Test
    public void firmwareUpdateCommandsAreNeverAllowed() {
        for (int id = 1; id <= 6; id++) { // OTA_START .. OTA_FORMAT_FLAG
            assertFalse("OTA command (33," + id + ")", MT10GCommands.isAllowed(33, id));
        }
    }

    @Test
    public void factoryResetAndUnbindAreNotAllowed() {
        assertFalse(MT10GCommands.isAllowed(87, 11)); // SYNC_SETTINGS_FACTORY_RESET
        assertFalse(MT10GCommands.isAllowed(86, 4)); // UNBIND
        assertFalse(MT10GCommands.isAllowed(86, 5)); // FORCE_UNBIND
    }

    @Test
    public void onlyTheWallpaperTransferCommandsOfTheWatchFaceAreAllowed() {
        // type 2 flow of the official app: face descriptor, the picture in chunks, end
        assertTrue(MT10GCommands.isAllowed(MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_WATCH_FACE_DATA));
        assertTrue(MT10GCommands.isAllowed(MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_WALLPAPER_DATA));
        assertTrue(MT10GCommands.isAllowed(MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_WALLPAPER_END));
        assertFalse(MT10GCommands.isAllowed(MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_WALLPAPER_START));
        assertFalse(MT10GCommands.isAllowed(87, 147)); // SEND_WALLPAPER_REMOVED
        assertFalse(MT10GCommands.isAllowed(87, 148)); // SEND_WALLPAPER_COLOR_DATA
        assertFalse(MT10GCommands.isAllowed(87, 153)); // SEND_ALL_WATCH_FACE_DATA
    }

    @Test
    public void memoryDumpAndFilesystemCommandsAreNotAllowed() {
        assertFalse(MT10GCommands.isAllowed(65, 16)); // MEMORY_DUMP_START
        assertFalse(MT10GCommands.isAllowed(65, 17)); // MEMORY_DUMP_DATA
        assertFalse(MT10GCommands.isAllowed(65, 18)); // MEMORY_DUMP_END
        assertFalse(MT10GCommands.isAllowed(65, 32)); // BAND_FS_START
    }

    @Test
    public void unknownCommandsAreNotAllowed() {
        assertFalse(MT10GCommands.isAllowed(0, 0));
        assertFalse(MT10GCommands.isAllowed(255, 255));
    }

    // ---- parsing (bytes copied from the capture log) -----------------------------------------

    /** Watch acknowledging seq 11 of GET_BATTERY_LEVEL, no error. */
    private static final String ACK_SEQ11_OK = "ba ab 0a 00 00 00 01 00 04 00 00 00 01 00 00 00 0b 00 57 08";
    /** Watch acknowledging seq 1 with the error flag set (what it did to my first malformed frames). */
    private static final String ACK_SEQ1_ERR = "ba ab 0a 00 00 00 01 00 04 00 00 00 01 01 00 00 01 00 57 08";
    /** Header of the watch's battery data frame (payload length field = 0x10 -> 6 payload bytes). */
    private static final String BATTERY_DATA_HEADER = "ba ab 10 00 00 00 01 00 04 00 00 00 00 00 cc 6d 05 00 57 08";
    /** Header of the watch's maincode-version data frame (length field 0x83 -> 121 payload bytes). */
    private static final String VERSION_DATA_HEADER = "ba ab 83 00 00 00 01 00 04 00 00 00 00 00 ed f4 06 00 57 72";

    @Test
    public void parsesAnAckAcceptedByTheWatch() {
        final MT10GFrame.Parsed p = MT10GFrame.parse(hex(ACK_SEQ11_OK));
        assertNotNull(p);
        assertTrue(p.ack);
        assertFalse(p.error);
        assertEquals(11, p.seq);
        assertEquals(87, p.cls);
        assertEquals(8, p.id);
    }

    @Test
    public void parsesAnAckWithTheErrorFlag() {
        final MT10GFrame.Parsed p = MT10GFrame.parse(hex(ACK_SEQ1_ERR));
        assertNotNull(p);
        assertTrue(p.ack);
        assertTrue(p.error);
    }

    @Test
    public void rejectsFramesWithWrongMagicOrTooShort() {
        assertNull(MT10GFrame.parse(hex("0102030405")));
        assertNull(MT10GFrame.parse(hex("aa bb " + ACK_SEQ11_OK.substring(6))));
    }

    @Test
    public void parsesDataPayloadIntoItems() {
        // GET_BATTERY_LEVEL reply from the watch: one item "06 00 01 64" (last byte = level 100)
        final MT10GFrame.Parsed p = MT10GFrame.parse(hex(BATTERY_DATA_HEADER + "04 00 06 00 01 64"));
        assertNotNull(p);
        assertFalse(p.ack);
        assertEquals(87, p.cls);
        assertEquals(8, p.id);
        final List<byte[]> items = p.items();
        assertEquals(1, items.size());
        assertArrayEquals(hex("06 00 01 64"), items.get(0));
    }

    // ---- reassembling 20-byte notification chunks --------------------------------------------

    @Test
    public void reassemblerJoinsHeaderAndPayloadSentInSeparateChunks() {
        final MT10GFrame.Reassembler r = new MT10GFrame.Reassembler();
        assertTrue(r.feed(hex(BATTERY_DATA_HEADER)).isEmpty());
        final List<byte[]> out = r.feed(hex("04 00 06 00 01 64"));
        assertEquals(1, out.size());
        assertArrayEquals(hex(BATTERY_DATA_HEADER + "04 00 06 00 01 64"), out.get(0));
    }

    @Test
    public void reassemblerJoinsALongVersionReplySplitInTwentyByteChunks() {
        final String text = "MT10G-2CLCWE1@U1100000BL00@B10A8000D170419@M10BF000D170705"
                + "@R10A8000D170419@S10BF000D170705@Q10BF000D170705@HW VER ERROR";
        final byte[] body = text.getBytes(StandardCharsets.US_ASCII);
        assertEquals(119, body.length); // the item length the watch announced (0x77)
        final byte[] frame = new byte[20 + 2 + body.length];
        System.arraycopy(hex(VERSION_DATA_HEADER), 0, frame, 0, 20);
        frame[20] = (byte) body.length;
        frame[21] = 0;
        System.arraycopy(body, 0, frame, 22, body.length);

        final MT10GFrame.Reassembler r = new MT10GFrame.Reassembler();
        byte[] done = null;
        for (int i = 0; i < frame.length; i += 20) {
            final byte[] chunk = java.util.Arrays.copyOfRange(frame, i, Math.min(frame.length, i + 20));
            final List<byte[]> out = r.feed(chunk);
            if (!out.isEmpty()) {
                assertEquals(1, out.size());
                done = out.get(0);
            }
        }
        assertNotNull(done);
        final MT10GFrame.Parsed p = MT10GFrame.parse(done);
        assertNotNull(p);
        assertEquals(1, p.items().size());
        assertEquals(text, new String(p.items().get(0), StandardCharsets.US_ASCII));
    }

    @Test
    public void reassemblerSkipsGarbageBeforeTheMagicBytes() {
        final MT10GFrame.Reassembler r = new MT10GFrame.Reassembler();
        final List<byte[]> out = r.feed(hex("01 02 " + ACK_SEQ11_OK));
        assertEquals(1, out.size());
        assertEquals(20, out.get(0).length);
    }

    @Test
    public void reassemblerRecoversWhenTheLengthFieldIsAbsurd() {
        // A corrupted header claiming a ~65 KB payload must not stall the stream forever:
        // the following valid ack has to come out.
        final MT10GFrame.Reassembler r = new MT10GFrame.Reassembler();
        final List<byte[]> out = r.feed(hex("ba ab ff ff 00 00 01 00 04 00 00 00 00 00 00 00 01 00 57 08 " + ACK_SEQ11_OK));
        assertEquals(1, out.size());
        assertEquals(11, MT10GFrame.parse(out.get(0)).seq);
    }

    @Test
    public void reassemblerReturnsTwoFramesArrivingTogether() {
        final MT10GFrame.Reassembler r = new MT10GFrame.Reassembler();
        assertEquals(2, r.feed(hex(ACK_SEQ11_OK + ACK_SEQ1_ERR)).size());
    }
}
