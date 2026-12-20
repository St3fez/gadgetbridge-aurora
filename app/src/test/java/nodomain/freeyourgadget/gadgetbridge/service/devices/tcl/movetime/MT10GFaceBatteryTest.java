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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The phone's battery level painted on the watch face picture. */
public class MT10GFaceBatteryTest {
    private static final long NOW = 1_800_000_000_000L;
    private static final long MINUTE = 60_000L;

    private static MT10GFaceOverlay.Info info(final int battery) {
        return MT10GFaceOverlay.info("MON 23 NOV", 280.15f, 800, battery);
    }

    @Test
    public void theLevelIsShownToTheNearestFiveSoItDoesNotFlickerWithEveryPercent() {
        assertEquals(75, MT10GFaceOverlay.roundBattery(73));
        assertEquals(70, MT10GFaceOverlay.roundBattery(72));
        assertEquals(100, MT10GFaceOverlay.roundBattery(98));
        assertEquals(0, MT10GFaceOverlay.roundBattery(2));
        assertEquals(5, MT10GFaceOverlay.roundBattery(3));
    }

    @Test
    public void anUnknownLevelStaysHiddenAndAnImpossibleOneIsClamped() {
        assertEquals(-1, MT10GFaceOverlay.roundBattery(-1));
        assertEquals(-1, MT10GFaceOverlay.roundBattery(-40));
        assertEquals(100, MT10GFaceOverlay.roundBattery(150));
    }

    @Test
    public void theInfoKeepsTheRoundedLevelAndAnInfoWithoutOneHasNone() {
        assertEquals(75, info(73).battery);
        assertTrue(info(73).hasBattery());
        assertFalse(info(-1).hasBattery());
        assertFalse(MT10GFaceOverlay.info("MON 23 NOV", 280.15f, 800).hasBattery());
    }

    @Test
    public void theTextIsThePercentOrNothing() {
        assertEquals("75%", MT10GFaceOverlay.batteryText(75));
        assertEquals("0%", MT10GFaceOverlay.batteryText(0));
        assertEquals("", MT10GFaceOverlay.batteryText(-1));
    }

    @Test
    public void theLevelSurvivesBeingSavedAndRead() {
        final MT10GFaceOverlay.Info parsed = MT10GFaceOverlay.Info.parse(info(75).serialize());
        assertNotNull(parsed);
        assertEquals(info(75), parsed);
        assertEquals(75, parsed.battery);
        final MT10GFaceOverlay.Info none = MT10GFaceOverlay.Info.parse(info(-1).serialize());
        assertNotNull(none);
        assertEquals(-1, none.battery);
    }

    @Test
    public void whatWasSavedBeforeTheBatteryExistedStillReads() {
        final MT10GFaceOverlay.Info old = MT10GFaceOverlay.Info.parse("MON 23 NOV|7°|CLEAR");
        assertNotNull(old);
        assertEquals(-1, old.battery);
        assertEquals("MON 23 NOV", old.date);
    }

    @Test
    public void theLevelIsPartOfWhetherTwoInfosAreTheSame() {
        assertNotEquals(info(75), info(70));
        assertEquals(info(75), info(73));
    }

    @Test
    public void aFivePointDropDoesNotCostATransfer() {
        assertFalse(MT10GFaceOverlay.shouldRefresh(info(80), NOW, info(75), NOW + 3 * 60 * MINUTE));
    }

    @Test
    public void aTenPointDropIsSentOnceAnHourHasPassed() {
        assertFalse(MT10GFaceOverlay.shouldRefresh(info(80), NOW, info(70), NOW + 30 * MINUTE));
        assertTrue(MT10GFaceOverlay.shouldRefresh(info(80), NOW, info(70), NOW + 61 * MINUTE));
    }

    @Test
    public void switchingTheBatteryOnOrOffIsSentAfterTenMinutes() {
        assertFalse(MT10GFaceOverlay.shouldRefresh(info(-1), NOW, info(75), NOW + 5 * MINUTE));
        assertTrue(MT10GFaceOverlay.shouldRefresh(info(-1), NOW, info(75), NOW + 11 * MINUTE));
        assertTrue(MT10GFaceOverlay.shouldRefresh(info(75), NOW, info(-1), NOW + 11 * MINUTE));
    }

    @Test
    public void theWatchOwnBatteryIsWhatIsShownUnlessThePhoneIsAskedFor() {
        assertEquals(MT10GFaceOverlay.BatterySource.WATCH, info(75).batterySource);
        final MT10GFaceOverlay.Info phone = MT10GFaceOverlay.info("MON 23 NOV", 280.15f, 800, 73, MT10GFaceOverlay.BatterySource.PHONE);
        assertEquals(MT10GFaceOverlay.BatterySource.PHONE, phone.batterySource);
        assertEquals(75, phone.battery);
    }

    @Test
    public void theSourceSurvivesBeingSavedAndRead() {
        final MT10GFaceOverlay.Info phone = MT10GFaceOverlay.info("MON 23 NOV", 280.15f, 800, 75, MT10GFaceOverlay.BatterySource.PHONE);
        final MT10GFaceOverlay.Info parsed = MT10GFaceOverlay.Info.parse(phone.serialize());
        assertNotNull(parsed);
        assertEquals(phone, parsed);
        assertEquals(MT10GFaceOverlay.BatterySource.PHONE, parsed.batterySource);
        assertEquals(MT10GFaceOverlay.BatterySource.WATCH, MT10GFaceOverlay.Info.parse(info(75).serialize()).batterySource);
    }

    @Test
    public void textSavedWhenOnlyThePhoneLevelWasPaintedReadsAsThePhone() {
        // the first version of this feature wrote four fields and always meant the phone
        final MT10GFaceOverlay.Info old = MT10GFaceOverlay.Info.parse("DOM 22 NOV|6°|CLOUDY|70");
        assertNotNull(old);
        assertEquals(70, old.battery);
        assertEquals(MT10GFaceOverlay.BatterySource.PHONE, old.batterySource);
    }

    @Test
    public void thesameLevelFromAnotherSourceIsAnotherPicture() {
        final MT10GFaceOverlay.Info phone = MT10GFaceOverlay.info("MON 23 NOV", 280.15f, 800, 75, MT10GFaceOverlay.BatterySource.PHONE);
        assertNotEquals(info(75), phone);
        assertFalse(MT10GFaceOverlay.shouldRefresh(info(75), NOW, phone, NOW + 5 * MINUTE));
        assertTrue(MT10GFaceOverlay.shouldRefresh(info(75), NOW, phone, NOW + 11 * MINUTE));
    }

    @Test
    public void withoutABatteryTheOldRulesAreUntouched() {
        assertFalse(MT10GFaceOverlay.shouldRefresh(info(-1), NOW, info(-1), NOW + 5 * 60 * MINUTE));
        final MT10GFaceOverlay.Info tomorrow = MT10GFaceOverlay.info("TUE 24 NOV", 280.15f, 800, -1);
        assertTrue(MT10GFaceOverlay.shouldRefresh(info(-1), NOW, tomorrow, NOW + 11 * MINUTE));
    }
}
