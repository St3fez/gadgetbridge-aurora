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
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;

/**
 * The expected bytes follow the layouts the official app builds for the weather screen of the watch
 * (observed in its code, not yet seen on the wire): the values below were produced by an independent
 * re-implementation of those rules.
 */
public class MT10GWeatherTest {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    private static byte[] hex(String s) {
        final String clean = s.replace(" ", "");
        final byte[] out = new byte[clean.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(clean.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    private static MT10GWeather.Current current() {
        // 2026-11-17 21:00:00 UTC, icon 7 (cloudy), night, 12.5 C = 54.5 F
        return new MT10GWeather.Current(1794949200L, 7, false, 12.5f, 54.5f);
    }

    private static MT10GWeather.Day day() {
        // 2026-11-18, sunny by day / clear at night, 3 to 11 C, sunrise 06:58:12 and sunset 16:45:30 UTC
        return new MT10GWeather.Day(1794960000L, 1, 33, 3.0f, 11.0f, 1794985092L, 1795020330L);
    }

    // ---- request/response payloads ------------------------------------------------------------

    @Test
    public void locationIsLengthPrefixedUtf8() {
        assertArrayEquals(hex("04 52 6f 6d 61"), MT10GWeather.location("Roma"));
    }

    @Test
    public void locationKeyUsesTheSameLayout() {
        assertArrayEquals(hex("03 32 31 36"), MT10GWeather.locationKey("216"));
    }

    @Test
    public void longLocationNamesAreCut() {
        final byte[] p = MT10GWeather.location("x".repeat(100));
        assertEquals(32, p[0]);
        assertEquals(33, p.length);
    }

    @Test
    public void currentConditionsAreSixteenBytes() {
        assertArrayEquals(hex("1a 0b 11 15 00 00 07 00 00 00 48 41 00 00 5a 42"),
                MT10GWeather.current(current(), UTC));
    }

    @Test
    public void currentConditionsUseTheGivenTimezoneForTheClock() {
        final byte[] p = MT10GWeather.current(current(), TimeZone.getTimeZone("Europe/Rome"));
        assertEquals(22, p[3]); // 21:00 UTC is 22:00 in Rome in November
    }

    @Test
    public void dayIconAndFlagMarkDaytime() {
        final byte[] p = MT10GWeather.current(
                new MT10GWeather.Current(1794949200L, 1, true, 20f, 68f), UTC);
        assertEquals(1, p[7]);
    }

    @Test
    public void dailyForecastIsCountThenNineteenBytesPerDay() {
        assertArrayEquals(hex("01 1a 0b 12 01 21 00 00 40 40 00 00 30 41 06 3a 0c 10 2d 1e"),
                MT10GWeather.days(Collections.singletonList(day()), UTC));
    }

    @Test
    public void dailyForecastWithSeveralDaysHasMatchingLength() {
        final List<MT10GWeather.Day> days = Arrays.asList(day(), day(), day());
        final byte[] p = MT10GWeather.days(days, UTC);
        assertEquals(1 + 3 * 19, p.length);
        assertEquals(3, p[0]);
    }

    @Test
    public void hourlyForecastIsCountDateThenSixBytesPerHour() {
        final List<MT10GWeather.Hour> hours = Arrays.asList(
                new MT10GWeather.Hour(1794952800L, 7, 11.0f),
                new MT10GWeather.Hour(1794956400L, 7, 10.5f));
        assertArrayEquals(hex("02 1a 0b 11 16 07 00 00 30 41 17 07 00 00 28 41"),
                MT10GWeather.hours(hours, UTC));
    }

    @Test
    public void infoIsCurrentConditionsFollowedByTheDailyForecast() {
        final byte[] info = MT10GWeather.info(current(), Collections.singletonList(day()), UTC);
        assertEquals(16 + 1 + 19, info.length);
        assertArrayEquals(hex("1a 0b 11 15 00 00 07 00 00 00 48 41 00 00 5a 42"), Arrays.copyOf(info, 16));
        assertArrayEquals(MT10GWeather.days(Collections.singletonList(day()), UTC),
                Arrays.copyOfRange(info, 16, info.length));
    }

    @Test
    public void errorIsOneByte() {
        assertArrayEquals(hex("04"), MT10GWeather.error(4));
    }

    // ---- unit conversion -----------------------------------------------------------------------

    @Test
    public void kelvinConvertsToCelsius() {
        assertEquals(11.85f, MT10GWeather.kelvinToCelsius(285), 0.001f);
        assertEquals(-273.15f, MT10GWeather.kelvinToCelsius(0), 0.001f);
    }

    @Test
    public void celsiusConvertsToFahrenheit() {
        assertEquals(54.5f, MT10GWeather.celsiusToFahrenheit(12.5f), 0.001f);
        assertEquals(32f, MT10GWeather.celsiusToFahrenheit(0f), 0.001f);
    }

    // ---- OpenWeatherMap condition code -> icon the watch knows -------------------------------

    @Test
    public void clearSkyIsSunnyByDayAndClearAtNight() {
        assertEquals(1, MT10GWeather.accuWeatherIcon(800, false));
        assertEquals(33, MT10GWeather.accuWeatherIcon(800, true));
    }

    @Test
    public void cloudLevelsMapToTheMatchingIcons() {
        assertEquals(2, MT10GWeather.accuWeatherIcon(801, false));
        assertEquals(34, MT10GWeather.accuWeatherIcon(801, true));
        assertEquals(3, MT10GWeather.accuWeatherIcon(802, false));
        assertEquals(35, MT10GWeather.accuWeatherIcon(802, true));
        assertEquals(6, MT10GWeather.accuWeatherIcon(803, false));
        assertEquals(38, MT10GWeather.accuWeatherIcon(803, true));
        assertEquals(7, MT10GWeather.accuWeatherIcon(804, false));
        assertEquals(7, MT10GWeather.accuWeatherIcon(804, true));
    }

    @Test
    public void precipitationMapsToRainSnowAndStorm() {
        assertEquals(15, MT10GWeather.accuWeatherIcon(201, false)); // thunderstorm with rain
        assertEquals(12, MT10GWeather.accuWeatherIcon(301, false)); // drizzle -> showers
        assertEquals(18, MT10GWeather.accuWeatherIcon(501, false)); // moderate rain
        assertEquals(26, MT10GWeather.accuWeatherIcon(511, false)); // freezing rain
        assertEquals(12, MT10GWeather.accuWeatherIcon(521, false)); // shower rain
        assertEquals(22, MT10GWeather.accuWeatherIcon(601, false)); // snow
        assertEquals(29, MT10GWeather.accuWeatherIcon(616, false)); // rain and snow
    }

    @Test
    public void fogHazeAndWindMapToTheirIcons() {
        assertEquals(11, MT10GWeather.accuWeatherIcon(741, false)); // fog
        assertEquals(5, MT10GWeather.accuWeatherIcon(721, false)); // haze
        assertEquals(32, MT10GWeather.accuWeatherIcon(771, false)); // squalls -> windy
    }

    @Test
    public void unknownConditionsFallBackToCloudyAndNeverReturnZero() {
        assertEquals(7, MT10GWeather.accuWeatherIcon(3200, false));
        assertEquals(7, MT10GWeather.accuWeatherIcon(0, true));
        final List<Integer> codes = new ArrayList<>();
        for (int c = 200; c <= 804; c++) {
            codes.add(c);
        }
        for (final int c : codes) {
            assertTrue("code " + c, MT10GWeather.accuWeatherIcon(c, false) > 0);
            assertFalse("code " + c, MT10GWeather.accuWeatherIcon(c, true) > 44);
        }
    }
}
