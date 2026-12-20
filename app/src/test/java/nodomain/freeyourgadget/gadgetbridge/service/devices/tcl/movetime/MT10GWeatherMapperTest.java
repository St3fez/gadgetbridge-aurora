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
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.TimeZone;

import nodomain.freeyourgadget.gadgetbridge.model.WeatherSpec;

public class MT10GWeatherMapperTest {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    /** 2026-11-17 21:00:00 UTC, 12 degrees, clear sky, sunrise 06:50 and sunset 16:40 UTC, so it is night. */
    private static WeatherSpec spec() {
        final WeatherSpec s = new WeatherSpec();
        s.setTimestamp(1794949200);
        s.setLocation("Roma");
        s.setCurrentTemp(285); // 11.85 C
        s.setCurrentConditionCode(800);
        s.setTodayMinTemp(280); // 6.85 C
        s.setTodayMaxTemp(288); // 14.85 C
        s.setSunRise(1794898200);
        s.setSunSet(1794933600);
        return s;
    }

    private static WeatherSpec.Daily daily(final int min, final int max, final int code) {
        final WeatherSpec.Daily d = new WeatherSpec.Daily();
        d.setMinTemp(min);
        d.setMaxTemp(max);
        d.setConditionCode(code);
        return d;
    }

    private static float floatAt(final byte[] b, final int offset) {
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getFloat(offset);
    }

    @Test
    public void currentConditionsUseCelsiusFahrenheitAndTheNightIcon() {
        final byte[] p = MT10GWeather.current(MT10GWeatherMapper.current(spec()), UTC);
        assertEquals(33, p[6]); // clear sky at night
        assertEquals(0, p[7]); // not daytime
        assertEquals(11.85f, floatAt(p, 8), 0.01f);
        assertEquals(53.33f, floatAt(p, 12), 0.01f);
    }

    @Test
    public void daytimeSkyGetsTheSunnyIconAndTheDayFlag() {
        final WeatherSpec s = spec();
        s.setTimestamp(1794898200 + 3 * 3600); // 09:50 UTC, well after sunrise
        final byte[] p = MT10GWeather.current(MT10GWeatherMapper.current(s), UTC);
        assertEquals(1, p[6]);
        assertEquals(1, p[7]);
    }

    @Test
    public void missingSunTimesCountAsDaytime() {
        final WeatherSpec s = spec();
        s.setSunRise(0);
        s.setSunSet(0);
        final byte[] p = MT10GWeather.current(MT10GWeatherMapper.current(s), UTC);
        assertEquals(1, p[7]);
    }

    @Test
    public void daysStartWithTodayAndThenFollowTheForecasts() {
        final WeatherSpec s = spec();
        s.getForecasts().add(daily(279, 286, 500));
        s.getForecasts().add(daily(281, 290, 801));

        final List<MT10GWeather.Day> days = MT10GWeatherMapper.days(s);
        assertEquals(3, days.size());

        final byte[] p = MT10GWeather.days(days, UTC);
        assertEquals(3, p[0]);
        // today
        assertEquals(26, p[1]);
        assertEquals(11, p[2]);
        assertEquals(17, p[3]);
        assertEquals(1, p[4]); // day icon for clear sky
        assertEquals(33, p[5]); // night icon for clear sky
        assertEquals(6.85f, floatAt(p, 6), 0.01f);
        assertEquals(14.85f, floatAt(p, 10), 0.01f);
        // tomorrow
        assertEquals(18, p[1 + 19 + 2]);
        assertEquals(18, p[1 + 19 + 3]); // rain by day
        assertEquals(18, p[1 + 19 + 4]); // and by night
        // the day after tomorrow
        assertEquals(19, p[1 + 38 + 2]);
        assertEquals(2, p[1 + 38 + 3]); // few clouds by day
        assertEquals(34, p[1 + 38 + 4]); // and at night
    }

    @Test
    public void forecastDaysWithoutSunTimesReuseTodaysClockTimes() {
        final WeatherSpec s = spec();
        s.getForecasts().add(daily(279, 286, 500));
        final byte[] p = MT10GWeather.days(MT10GWeatherMapper.days(s), UTC);
        // tomorrow's sunrise bytes sit at 1 + 19 + 13 .. +15
        assertEquals(6, p[1 + 19 + 13]);
        assertEquals(50, p[1 + 19 + 14]);
        assertEquals(0, p[1 + 19 + 15]);
    }

    @Test
    public void atMostFiveDaysAreSent() {
        final WeatherSpec s = spec();
        for (int i = 0; i < 8; i++) {
            s.getForecasts().add(daily(279, 286, 800));
        }
        assertEquals(5, MT10GWeatherMapper.days(s).size());
    }

    @Test
    public void hoursAreTheUpcomingOnesCappedAtTwentyFour() {
        final WeatherSpec s = spec();
        final int now = s.getTimestamp();
        for (int i = -2; i <= 30; i++) {
            final WeatherSpec.Hourly h = new WeatherSpec.Hourly();
            h.setTimestamp(now + i * 3600);
            h.setTemp(285);
            h.setConditionCode(800);
            s.getHourly().add(h);
        }
        final List<MT10GWeather.Hour> hours = MT10GWeatherMapper.hours(s);
        assertEquals(24, hours.size());

        final byte[] p = MT10GWeather.hours(hours, UTC);
        assertEquals(24, p[0]);
        assertEquals(17, p[3]); // date of the first hour
        assertEquals(21, p[4]); // first hour is the current one, 21:00
        assertEquals(33, p[5]); // night
        assertEquals(9, p[4 + 6 * 12]); // 12 hours later, 09:00
        assertEquals(1, p[5 + 6 * 12]); // daytime
    }

    @Test
    public void withoutHourlyDataThereAreNoHours() {
        assertTrue(MT10GWeatherMapper.hours(spec()).isEmpty());
    }
}
