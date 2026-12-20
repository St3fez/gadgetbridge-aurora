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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Locale;
import java.util.TimeZone;

public class MT10GFaceOverlayTest {
    private static final long MINUTE = 60_000L;
    /** 2026-11-18 12:00:00 in Rome (CET, UTC+1) = 11:00 UTC. */
    private static final long NOON_ROME = 1794999600000L;

    // ---- the date line -------------------------------------------------------------------------

    @Test
    public void theDateLineIsTheShortWeekdayTheDayAndTheShortMonthInCapitals() {
        assertEquals("MER 18 NOV", MT10GFaceOverlay.dateLine(NOON_ROME, TimeZone.getTimeZone("Europe/Rome"), Locale.ITALY));
    }

    @Test
    public void theDateLineFollowsTheTimeZoneNotTheServerOne() {
        // 23:30 UTC on the 18th is already the 19th in Rome
        final long lateUtc = NOON_ROME + 12L * 60 * MINUTE + 30 * MINUTE;
        assertEquals("GIO 19 NOV", MT10GFaceOverlay.dateLine(lateUtc, TimeZone.getTimeZone("Europe/Rome"), Locale.ITALY));
        assertEquals("MER 18 NOV", MT10GFaceOverlay.dateLine(lateUtc, TimeZone.getTimeZone("UTC"), Locale.ITALY));
    }

    // ---- the temperature -----------------------------------------------------------------------

    @Test
    public void theTemperatureIsRoundedCelsiusWithADegreeSign() {
        assertEquals("7°", MT10GFaceOverlay.temperature(280.4f));   // 7.25 C
        assertEquals("8°", MT10GFaceOverlay.temperature(281.15f));  // 8.0 C
        assertEquals("0°", MT10GFaceOverlay.temperature(273.15f));
        assertEquals("-3°", MT10GFaceOverlay.temperature(270.15f));
        assertEquals("31°", MT10GFaceOverlay.temperature(304.4f));  // 31.25 C
    }

    @Test
    public void aTemperatureThatIsNotThereGivesNoText() {
        assertEquals("", MT10GFaceOverlay.temperature(0f)); // Gadgetbridge's "no value" is 0 K
    }

    // ---- the sky -------------------------------------------------------------------------------

    @Test
    public void openWeatherMapCodesBecomeASimpleSky() {
        assertEquals(MT10GFaceOverlay.Sky.STORM, MT10GFaceOverlay.sky(211));
        assertEquals(MT10GFaceOverlay.Sky.RAIN, MT10GFaceOverlay.sky(301));
        assertEquals(MT10GFaceOverlay.Sky.RAIN, MT10GFaceOverlay.sky(502));
        assertEquals(MT10GFaceOverlay.Sky.SNOW, MT10GFaceOverlay.sky(601));
        assertEquals(MT10GFaceOverlay.Sky.FOG, MT10GFaceOverlay.sky(741));
        assertEquals(MT10GFaceOverlay.Sky.CLEAR, MT10GFaceOverlay.sky(800));
        assertEquals(MT10GFaceOverlay.Sky.PARTLY, MT10GFaceOverlay.sky(801));
        assertEquals(MT10GFaceOverlay.Sky.PARTLY, MT10GFaceOverlay.sky(802));
        assertEquals(MT10GFaceOverlay.Sky.CLOUDY, MT10GFaceOverlay.sky(803));
        assertEquals(MT10GFaceOverlay.Sky.CLOUDY, MT10GFaceOverlay.sky(804));
    }

    @Test
    public void anUnknownCodeIsCloudyBecauseThatIsTheSafestPicture() {
        assertEquals(MT10GFaceOverlay.Sky.CLOUDY, MT10GFaceOverlay.sky(0));
        assertEquals(MT10GFaceOverlay.Sky.CLOUDY, MT10GFaceOverlay.sky(999));
    }

    // ---- is the weather recent enough to be painted --------------------------------------------

    @Test
    public void weatherUpToSixHoursOldIsPainted() {
        final long nowSeconds = NOON_ROME / 1000;
        assertTrue(MT10GFaceOverlay.isFresh(nowSeconds, NOON_ROME));
        assertTrue(MT10GFaceOverlay.isFresh(nowSeconds - 6 * 3600, NOON_ROME));
    }

    @Test
    public void olderWeatherIsLeftOutBecauseAWrongTemperatureIsWorseThanNone() {
        final long nowSeconds = NOON_ROME / 1000;
        assertFalse(MT10GFaceOverlay.isFresh(nowSeconds - 6 * 3600 - 1, NOON_ROME));
        assertFalse(MT10GFaceOverlay.isFresh(0L, NOON_ROME)); // no timestamp at all
    }

    @Test
    public void aTimestampFromTheFutureStillCounts() {
        final long nowSeconds = NOON_ROME / 1000;
        assertTrue(MT10GFaceOverlay.isFresh(nowSeconds + 600, NOON_ROME)); // phone and server clocks differ a little
    }

    // ---- what is painted -----------------------------------------------------------------------

    @Test
    public void theInfoIsTheDateTheTemperatureAndTheSky() {
        final MT10GFaceOverlay.Info info = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 801);
        assertEquals("MER 18 NOV", info.date);
        assertEquals("7°", info.temperature);
        assertEquals(MT10GFaceOverlay.Sky.PARTLY, info.sky);
        assertTrue(info.hasWeather());
    }

    @Test
    public void withoutWeatherOnlyTheDateIsPainted() {
        final MT10GFaceOverlay.Info info = MT10GFaceOverlay.info("MER 18 NOV", 0f, 0);
        assertEquals("", info.temperature);
        assertNull(info.sky);
        assertFalse(info.hasWeather());
    }

    @Test
    public void theInfoSurvivesBeingSavedAsTextAndReadBack() {
        final MT10GFaceOverlay.Info withWeather = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 801);
        assertEquals(withWeather, MT10GFaceOverlay.Info.parse(withWeather.serialize()));
        final MT10GFaceOverlay.Info dateOnly = MT10GFaceOverlay.info("MER 18 NOV", 0f, 0);
        assertEquals(dateOnly, MT10GFaceOverlay.Info.parse(dateOnly.serialize()));
    }

    @Test
    public void textThatIsNotAnInfoReadsBackAsNothing() {
        assertNull(MT10GFaceOverlay.Info.parse(null));
        assertNull(MT10GFaceOverlay.Info.parse(""));
        assertNull(MT10GFaceOverlay.Info.parse("garbage"));
        assertNull(MT10GFaceOverlay.Info.parse("a|b|NOSUCHSKY"));
    }

    // ---- when to send the picture again -----------------------------------------------------------

    @Test
    public void aPictureThatWasNeverPaintedIsSentRightAway() {
        final MT10GFaceOverlay.Info now = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 801);
        assertTrue(MT10GFaceOverlay.shouldRefresh(null, 0L, now, NOON_ROME));
    }

    @Test
    public void nothingChangedMeansNothingIsSent() {
        final MT10GFaceOverlay.Info a = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 801);
        final MT10GFaceOverlay.Info same = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 801);
        assertFalse(MT10GFaceOverlay.shouldRefresh(a, NOON_ROME - 5 * 60 * MINUTE, same, NOON_ROME));
    }

    @Test
    public void aNewDayIsSentSoonButNotInAFlurry() {
        final MT10GFaceOverlay.Info yesterday = MT10GFaceOverlay.info("MAR 17 NOV", 280.4f, 801);
        final MT10GFaceOverlay.Info today = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 801);
        assertTrue(MT10GFaceOverlay.shouldRefresh(yesterday, NOON_ROME - 11 * MINUTE, today, NOON_ROME));
        assertFalse(MT10GFaceOverlay.shouldRefresh(yesterday, NOON_ROME - 4 * MINUTE, today, NOON_ROME));
    }

    @Test
    public void aWeatherChangeWaitsAnHourSoTheBluetoothIsNotBusyAllDay() {
        final MT10GFaceOverlay.Info before = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 801);
        final MT10GFaceOverlay.Info warmer = MT10GFaceOverlay.info("MER 18 NOV", 283.4f, 801);
        final MT10GFaceOverlay.Info rain = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 501);
        assertFalse(MT10GFaceOverlay.shouldRefresh(before, NOON_ROME - 59 * MINUTE, warmer, NOON_ROME));
        assertTrue(MT10GFaceOverlay.shouldRefresh(before, NOON_ROME - 61 * MINUTE, warmer, NOON_ROME));
        assertTrue(MT10GFaceOverlay.shouldRefresh(before, NOON_ROME - 61 * MINUTE, rain, NOON_ROME));
    }

    @Test
    public void theFirstWeatherAfterADateOnlyPictureDoesNotWaitAnHour() {
        // the picture was painted before the phone had any weather: the weather should show up soon
        final MT10GFaceOverlay.Info dateOnly = MT10GFaceOverlay.info("MER 18 NOV", 0f, 0);
        final MT10GFaceOverlay.Info withWeather = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 801);
        assertTrue(MT10GFaceOverlay.shouldRefresh(dateOnly, NOON_ROME - 11 * MINUTE, withWeather, NOON_ROME));
        assertFalse(MT10GFaceOverlay.shouldRefresh(dateOnly, NOON_ROME - 4 * MINUTE, withWeather, NOON_ROME));
    }

    @Test
    public void weatherThatDisappearsKeepsThePaintedOneUntilTheHourIsUp() {
        final MT10GFaceOverlay.Info withWeather = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 801);
        final MT10GFaceOverlay.Info dateOnly = MT10GFaceOverlay.info("MER 18 NOV", 0f, 0);
        assertFalse(MT10GFaceOverlay.shouldRefresh(withWeather, NOON_ROME - 30 * MINUTE, dateOnly, NOON_ROME));
    }

    @Test
    public void aClockThatWentBackwardsNeverBlocksTheNextSend() {
        final MT10GFaceOverlay.Info yesterday = MT10GFaceOverlay.info("MAR 17 NOV", 280.4f, 801);
        final MT10GFaceOverlay.Info today = MT10GFaceOverlay.info("MER 18 NOV", 280.4f, 801);
        assertTrue(MT10GFaceOverlay.shouldRefresh(yesterday, NOON_ROME + 3 * 60 * MINUTE, today, NOON_ROME));
    }

    @Test
    public void infosWithADifferentTemperatureAreNotEqual() {
        assertNotEquals(MT10GFaceOverlay.info("A", 280.4f, 801), MT10GFaceOverlay.info("A", 283.4f, 801));
    }

    // ---- what is painted on which face -----------------------------------------------------------

    @Test
    public void theElegantGoldDotsFaceIsAnOpenDialWithRoomForQuietText() {
        assertEquals(MT10GFaceOverlay.Layout.ELEGANT, MT10GFaceOverlay.layoutFor(2, 0));
    }

    @Test
    public void facesThatDrawTheirOwnDateWindowOrDiscGetNothingPainted() {
        assertEquals(MT10GFaceOverlay.Layout.NONE, MT10GFaceOverlay.layoutFor(2, 3)); // elegant dark, date window
        assertEquals(MT10GFaceOverlay.Layout.NONE, MT10GFaceOverlay.layoutFor(2, 4));
        for (int needle = 0; needle < MT10GSettings.NEEDLE_COUNT; needle++) {
            assertEquals(MT10GFaceOverlay.Layout.NONE, MT10GFaceOverlay.layoutFor(4, needle)); // chronograph
        }
    }

    @Test
    public void theDigitalSportAndClassicFacesKeepTheTwoPlates() {
        assertEquals(MT10GFaceOverlay.Layout.PLATES, MT10GFaceOverlay.layoutFor(3, 0));
        assertEquals(MT10GFaceOverlay.Layout.PLATES, MT10GFaceOverlay.layoutFor(3, 3));
        assertEquals(MT10GFaceOverlay.Layout.PLATES, MT10GFaceOverlay.layoutFor(0, 3));
        assertEquals(MT10GFaceOverlay.Layout.PLATES, MT10GFaceOverlay.layoutFor(0, 1));
        assertEquals(MT10GFaceOverlay.Layout.PLATES, MT10GFaceOverlay.layoutFor(0, 0));
    }
}
