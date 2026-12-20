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

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * Weather payloads for the MT10G (command class 96). Temperatures are floats (little endian),
 * dates and clock times are single bytes (year - 2000, month, day, hour, minute, second), and the
 * weather icons are the numbers 1..44 of the AccuWeather icon set, which the watch firmware draws.
 */
public final class MT10GWeather {
    private static final int MAX_NAME_BYTES = 32;

    private MT10GWeather() {
    }

    public static final class Current {
        final long timeSeconds;
        final int icon;
        final boolean day;
        final float tempC;
        final float tempF;

        public Current(final long timeSeconds, final int icon, final boolean day, final float tempC, final float tempF) {
            this.timeSeconds = timeSeconds;
            this.icon = icon;
            this.day = day;
            this.tempC = tempC;
            this.tempF = tempF;
        }
    }

    public static final class Day {
        final long dateSeconds;
        final int dayIcon;
        final int nightIcon;
        final float minC;
        final float maxC;
        final long sunriseSeconds;
        final long sunsetSeconds;

        public Day(final long dateSeconds, final int dayIcon, final int nightIcon, final float minC, final float maxC,
                   final long sunriseSeconds, final long sunsetSeconds) {
            this.dateSeconds = dateSeconds;
            this.dayIcon = dayIcon;
            this.nightIcon = nightIcon;
            this.minC = minC;
            this.maxC = maxC;
            this.sunriseSeconds = sunriseSeconds;
            this.sunsetSeconds = sunsetSeconds;
        }
    }

    public static final class Hour {
        final long timeSeconds;
        final int icon;
        final float tempC;

        public Hour(final long timeSeconds, final int icon, final float tempC) {
            this.timeSeconds = timeSeconds;
            this.icon = icon;
            this.tempC = tempC;
        }
    }

    // ---- payloads -------------------------------------------------------------------------------

    /** City name shown on the watch: one length byte, then the UTF-8 bytes. */
    public static byte[] location(final String name) {
        return lengthPrefixed(name);
    }

    /** Location identifier: same layout as the name. The watch only stores it. */
    public static byte[] locationKey(final String key) {
        return lengthPrefixed(key);
    }

    /** Current conditions: observation time, icon, daytime flag, degrees Celsius, degrees Fahrenheit (16 bytes). */
    public static byte[] current(final Current c, final TimeZone tz) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream(16);
        writeDateTime(out, c.timeSeconds, tz);
        out.write(c.icon);
        out.write(c.day ? 1 : 0);
        writeFloat(out, c.tempC);
        writeFloat(out, c.tempF);
        return out.toByteArray();
    }

    /** Daily forecast: number of days, then 19 bytes each (date, two icons, min, max, sunrise, sunset). */
    public static byte[] days(final List<Day> days, final TimeZone tz) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream(1 + 19 * days.size());
        out.write(days.size());
        for (final Day d : days) {
            writeDate(out, d.dateSeconds, tz);
            out.write(d.dayIcon);
            out.write(d.nightIcon);
            writeFloat(out, d.minC);
            writeFloat(out, d.maxC);
            writeTime(out, d.sunriseSeconds, tz);
            writeTime(out, d.sunsetSeconds, tz);
        }
        return out.toByteArray();
    }

    /** Hourly forecast: number of hours, date of the first one, then 6 bytes per hour. The list must not be empty. */
    public static byte[] hours(final List<Hour> hours, final TimeZone tz) {
        if (hours.isEmpty()) {
            throw new IllegalArgumentException("no hours to send");
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream(4 + 6 * hours.size());
        out.write(hours.size());
        writeDate(out, hours.get(0).timeSeconds, tz);
        for (final Hour h : hours) {
            out.write(calendar(h.timeSeconds, tz).get(Calendar.HOUR_OF_DAY));
            out.write(h.icon);
            writeFloat(out, h.tempC);
        }
        return out.toByteArray();
    }

    /** Current conditions followed by the daily forecast. */
    public static byte[] info(final Current c, final List<Day> days, final TimeZone tz) {
        final byte[] cur = current(c, tz);
        final byte[] dd = days(days, tz);
        final byte[] out = Arrays.copyOf(cur, cur.length + dd.length);
        System.arraycopy(dd, 0, out, cur.length, dd.length);
        return out;
    }

    /** Tells the watch the data could not be produced (the official app used 4). */
    public static byte[] error(final int code) {
        return new byte[]{(byte) code};
    }

    // ---- conversions ----------------------------------------------------------------------------

    public static float kelvinToCelsius(final int kelvin) {
        return kelvin - 273.15f;
    }

    public static float celsiusToFahrenheit(final float celsius) {
        return celsius * 9f / 5f + 32f;
    }

    /** Maps an OpenWeatherMap condition code to the icon number the watch knows (never 0). */
    public static int accuWeatherIcon(final int code, final boolean night) {
        if (code >= 200 && code < 300) {
            return 15; // thunderstorm
        }
        if (code >= 300 && code < 400) {
            return 12; // drizzle -> showers
        }
        if (code >= 500 && code < 600) {
            if (code == 511) {
                return 26; // freezing rain
            }
            return code >= 520 ? 12 : 18; // shower rain : rain
        }
        if (code >= 600 && code < 700) {
            if (code == 615 || code == 616) {
                return 29; // rain and snow
            }
            if (code >= 611 && code <= 613) {
                return 25; // sleet
            }
            return code >= 620 ? 19 : 22; // snow showers -> flurries : snow
        }
        switch (code) {
            case 701:
            case 741:
                return 11; // mist, fog
            case 711:
            case 721:
            case 731:
            case 751:
            case 761:
            case 762:
                return 5; // smoke, haze, dust, sand, ash
            case 771:
            case 781:
                return 32; // squalls, tornado -> windy
            case 800:
                return night ? 33 : 1;
            case 801:
                return night ? 34 : 2;
            case 802:
                return night ? 35 : 3;
            case 803:
                return night ? 38 : 6;
            default:
                return 7; // overcast and anything unknown
        }
    }

    // ---- helpers --------------------------------------------------------------------------------

    private static byte[] lengthPrefixed(final String s) {
        final byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        final int n = Math.min(bytes.length, MAX_NAME_BYTES);
        final byte[] out = new byte[n + 1];
        out[0] = (byte) n;
        System.arraycopy(bytes, 0, out, 1, n);
        return out;
    }

    private static Calendar calendar(final long seconds, final TimeZone tz) {
        final Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(seconds * 1000L);
        return c;
    }

    private static void writeDate(final ByteArrayOutputStream out, final long seconds, final TimeZone tz) {
        final Calendar c = calendar(seconds, tz);
        out.write(c.get(Calendar.YEAR) - 2000);
        out.write(c.get(Calendar.MONTH) + 1);
        out.write(c.get(Calendar.DAY_OF_MONTH));
    }

    private static void writeTime(final ByteArrayOutputStream out, final long seconds, final TimeZone tz) {
        final Calendar c = calendar(seconds, tz);
        out.write(c.get(Calendar.HOUR_OF_DAY));
        out.write(c.get(Calendar.MINUTE));
        out.write(c.get(Calendar.SECOND));
    }

    private static void writeDateTime(final ByteArrayOutputStream out, final long seconds, final TimeZone tz) {
        writeDate(out, seconds, tz);
        writeTime(out, seconds, tz);
    }

    private static void writeFloat(final ByteArrayOutputStream out, final float value) {
        final int bits = Float.floatToIntBits(value);
        out.write(bits & 0xFF);
        out.write((bits >> 8) & 0xFF);
        out.write((bits >> 16) & 0xFF);
        out.write((bits >> 24) & 0xFF);
    }
}
