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

public class MT10GWifiTest {
    /** What the watch sent on 2026-11-20 with another network name: [length][name][00]. */
    private static byte[] request(final String ssid) {
        final byte[] name = ssid.getBytes(StandardCharsets.UTF_8);
        final byte[] item = new byte[name.length + 2];
        item[0] = (byte) name.length;
        System.arraycopy(name, 0, item, 1, name.length);
        return item; // the last byte stays 0
    }

    // ---- the request from the watch ----------------------------------------------------------------

    @Test
    public void theNetworkNameIsReadFromTheLengthPrefixedItem() {
        assertEquals("HomeNet-1234", MT10GWifi.parseSsid(request("HomeNet-1234")));
    }

    @Test
    public void aNameWithSpacesInsideIsKeptWhole() {
        assertEquals("My Home Net", MT10GWifi.parseSsid(request("My Home Net")));
    }

    @Test
    public void anItemWithoutALengthPrefixFallsBackToTheTrimmedText() {
        assertEquals("Cafe", MT10GWifi.parseSsid(new byte[]{'C', 'a', 'f', 'e', 0}));
    }

    @Test
    public void aLengthLargerThanTheItemFallsBackToTheTrimmedText() {
        assertEquals("ab", MT10GWifi.parseSsid(new byte[]{20, 'a', 'b'}));
    }

    @Test
    public void anEmptyOrBlankItemHasNoName() {
        assertNull(MT10GWifi.parseSsid(null));
        assertNull(MT10GWifi.parseSsid(new byte[0]));
        assertNull(MT10GWifi.parseSsid(new byte[]{0, 0}));
        assertNull(MT10GWifi.parseSsid(new byte[]{1, ' '}));
    }

    // ---- the password ------------------------------------------------------------------------------

    @Test
    public void thePasswordRuleIsTheOneOfTheOfficialApp() {
        assertTrue(MT10GWifi.isValidPassword("abcdefgh")); // 8 is the shortest
        assertTrue(MT10GWifi.isValidPassword("A1!b2@c3#d4$"));
        assertTrue(MT10GWifi.isValidPassword("x".repeat(33))); // 33 is the longest
        assertFalse(MT10GWifi.isValidPassword("abcdefg")); // too short
        assertFalse(MT10GWifi.isValidPassword("x".repeat(34))); // too long
        assertFalse(MT10GWifi.isValidPassword("abcd efgh")); // no spaces
        assertFalse(MT10GWifi.isValidPassword("passwörd1")); // printable ASCII only
        assertFalse(MT10GWifi.isValidPassword(""));
        assertFalse(MT10GWifi.isValidPassword(null));
    }

    @Test
    public void theAnswerIsTheNameAndThePasswordEachWithItsLength() {
        final byte[] payload = MT10GWifi.passwordPayload("Net", "abcdefgh");
        assertArrayEquals(new byte[]{3, 'N', 'e', 't', 8, 'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h'}, payload);
    }

    @Test
    public void aNameWithNonAsciiCharactersIsSentAsUtf8() {
        final byte[] payload = MT10GWifi.passwordPayload("Café", "abcdefgh");
        assertEquals(5, payload[0]); // "Caf" and two bytes for the e with an accent
        assertEquals(8, payload[1 + 5]);
    }

    @Test(expected = IllegalArgumentException.class)
    public void anInvalidPasswordIsNeverSent() {
        MT10GWifi.passwordPayload("Net", "short");
    }

    @Test(expected = IllegalArgumentException.class)
    public void aNameLongerThan32BytesIsRejected() {
        MT10GWifi.passwordPayload("n".repeat(33), "abcdefgh");
    }

    @Test(expected = IllegalArgumentException.class)
    public void anEmptyNameIsRejected() {
        MT10GWifi.passwordPayload("", "abcdefgh");
    }

    // ---- hand-over from the notification to the device support ------------------------------------------

    @Test
    public void thePasswordIsHandedOverOnceAndThenForgotten() {
        MT10GWifi.offer("Net", "abcdefgh");
        final MT10GWifi.Pending first = MT10GWifi.take();
        assertNotNull(first);
        assertEquals("Net", first.ssid);
        assertEquals("abcdefgh", first.password);
        assertNull(MT10GWifi.take());
    }

    @Test
    public void aNewOfferReplacesTheOldOne() {
        MT10GWifi.offer("A", "abcdefgh");
        MT10GWifi.offer("B", "12345678");
        assertEquals("B", MT10GWifi.take().ssid);
        assertNull(MT10GWifi.take());
    }

    // ---- the command ---------------------------------------------------------------------------------

    @Test
    public void onlyTheAnswerWithThePasswordMayBeWritten() {
        assertTrue(MT10GCommands.isAllowed(112, 2));
        assertFalse(MT10GCommands.isAllowed(112, 1)); // the request comes from the watch
        assertFalse(MT10GCommands.isAllowed(112, 3));
    }
}
