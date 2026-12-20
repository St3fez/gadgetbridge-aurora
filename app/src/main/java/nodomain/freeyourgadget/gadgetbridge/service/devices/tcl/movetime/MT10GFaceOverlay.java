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

import androidx.annotation.Nullable;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;

/**
 * The watch faces draw the time (and sometimes a day number) on their own, and none draws the weather.
 * The only thing Aurora can change is the background picture, so the date and the weather are painted into
 * it and the picture is sent again when they change. This class decides what is painted and when to resend;
 * {@link MT10GFaceComposer} does the painting.
 */
public final class MT10GFaceOverlay {
    /** A new day is worth a transfer soon; the 10 minutes only keep a clock jump from causing a flurry. */
    static final long DATE_MIN_INTERVAL_MS = 10L * 60 * 1000;
    /** A transfer keeps the Bluetooth link busy for a minute or two, so weather goes at most once an hour. */
    static final long WEATHER_MIN_INTERVAL_MS = 60L * 60 * 1000;

    /** Same reasoning as the weather: the phone's battery level goes at most once an hour. */
    static final long BATTERY_MIN_INTERVAL_MS = WEATHER_MIN_INTERVAL_MS;
    /** Only a change of this many points is worth a transfer; the level is shown to the nearest 5 anyway. */
    static final int BATTERY_REFRESH_STEP = 10;

    private static final long MAX_WEATHER_AGE_SECONDS = 6L * 3600;

    private static final String SEPARATOR = "|";

    private MT10GFaceOverlay() {
    }

    /** The picture painted for a kind of weather. */
    public enum Sky {
        CLEAR, PARTLY, CLOUDY, FOG, RAIN, STORM, SNOW
    }

    /** How the date and weather are laid out on the picture, which depends on what the face draws itself. */
    public enum Layout {
        /** Two dark plates, the date above the digits and the weather below (digital, sport and classic faces). */
        PLATES,
        /** Quiet text with no plates on an open dial (the elegant face with gold dots and gold hands). */
        ELEGANT,
        /** The face fills the dial with its own date window, sub-dials or disc: nothing is painted. */
        NONE
    }

    /**
     * What to paint for a face type (0..5, see {@link MT10GSettings}) and needle style. The elegant face 2:0
     * is just dots and hands, so it has room; the dark elegant style (needle 3 or 4) has a date window and a
     * sub-dial, and the chronographs (type 4) are crowded with sub-dials or a big disc showing the time.
     */
    public static Layout layoutFor(final int faceType, final int needle) {
        switch (faceType) {
            case 2:
                return needle <= 1 ? Layout.ELEGANT : Layout.NONE;
            case 4:
                return Layout.NONE;
            default:
                return Layout.PLATES;
        }
    }

    /** Whose battery is painted: the watch's own (what one expects to read on a watch) or the phone's. */
    public enum BatterySource {
        WATCH, PHONE
    }

    /**
     * What is painted on the picture. {@link #sky} is null when there is no weather; {@link #battery} is the
     * charge in percent (to the nearest 5) of {@link #batterySource}, or -1 when no battery is painted.
     */
    public static final class Info {
        public final String date;
        public final String temperature;
        @Nullable
        public final Sky sky;
        public final int battery;
        public final BatterySource batterySource;

        Info(final String date, final String temperature, @Nullable final Sky sky) {
            this(date, temperature, sky, -1, BatterySource.WATCH);
        }

        Info(final String date, final String temperature, @Nullable final Sky sky, final int battery,
             final BatterySource batterySource) {
            this.date = date;
            this.temperature = temperature;
            this.sky = sky;
            this.battery = battery;
            this.batterySource = batterySource;
        }

        public boolean hasWeather() {
            return !temperature.isEmpty() && sky != null;
        }

        public boolean hasBattery() {
            return battery >= 0;
        }

        /** One line of text, to keep what was last sent across restarts. */
        public String serialize() {
            return date + SEPARATOR + temperature + SEPARATOR + (sky == null ? "" : sky.name())
                    + SEPARATOR + (battery < 0 ? "" : String.valueOf(battery)) + SEPARATOR + batterySource.name();
        }

        /**
         * Reads {@link #serialize()}, and also the older texts: three fields (no battery) and four (the first version
         * painted only the phone's level, so a level without a source is the phone's).
         */
        @Nullable
        public static Info parse(@Nullable final String text) {
            if (text == null || text.isEmpty()) {
                return null;
            }
            final String[] parts = text.split("\\" + SEPARATOR, -1);
            if (parts.length < 3 || parts.length > 5) {
                return null;
            }
            Sky sky = null;
            if (!parts[2].isEmpty()) {
                try {
                    sky = Sky.valueOf(parts[2]);
                } catch (final IllegalArgumentException e) {
                    return null;
                }
            }
            int battery = -1;
            if (parts.length >= 4 && !parts[3].isEmpty()) {
                try {
                    battery = Integer.parseInt(parts[3]);
                } catch (final NumberFormatException e) {
                    return null;
                }
            }
            BatterySource source = parts.length == 4 ? BatterySource.PHONE : BatterySource.WATCH;
            if (parts.length == 5) {
                try {
                    source = BatterySource.valueOf(parts[4]);
                } catch (final IllegalArgumentException e) {
                    return null;
                }
            }
            return new Info(parts[0], parts[1], sky, battery, source);
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Info)) {
                return false;
            }
            final Info that = (Info) other;
            return date.equals(that.date) && temperature.equals(that.temperature) && sky == that.sky
                    && battery == that.battery && batterySource == that.batterySource;
        }

        @Override
        public int hashCode() {
            return Objects.hash(date, temperature, sky, battery, batterySource);
        }

        @Override
        public String toString() {
            return serialize();
        }
    }

    /** "MER 18 NOV": the short weekday, the day and the short month, in capitals. */
    public static String dateLine(final long millis, final TimeZone zone, final Locale locale) {
        final SimpleDateFormat format = new SimpleDateFormat("EEE d MMM", locale);
        format.setTimeZone(zone);
        return format.format(new Date(millis)).toUpperCase(locale);
    }

    /** Whole degrees Celsius from Kelvin, e.g. "7°". Gadgetbridge uses 0 K for "no value", which gives "". */
    public static String temperature(final float kelvin) {
        if (kelvin <= 0f) {
            return "";
        }
        return Math.round(kelvin - 273.15f) + "°";
    }

    /** Reduces an OpenWeatherMap condition code to the handful of pictures that can be painted. */
    public static Sky sky(final int code) {
        if (code >= 200 && code < 300) {
            return Sky.STORM;
        }
        if (code >= 300 && code < 400) {
            return Sky.RAIN;
        }
        if (code >= 500 && code < 600) {
            return Sky.RAIN;
        }
        if (code >= 600 && code < 700) {
            return Sky.SNOW;
        }
        if (code >= 700 && code < 800) {
            return Sky.FOG;
        }
        if (code == 800) {
            return Sky.CLEAR;
        }
        if (code == 801 || code == 802) {
            return Sky.PARTLY;
        }
        return Sky.CLOUDY; // 803, 804 and anything unknown
    }

    /**
     * Whether weather stamped {@code timestampSeconds} (Unix seconds) is recent enough to paint: up to six hours
     * old. A weather feed that stopped must not leave a stale temperature on the watch.
     */
    public static boolean isFresh(final long timestampSeconds, final long nowMillis) {
        if (timestampSeconds <= 0L) {
            return false;
        }
        return nowMillis / 1000 - timestampSeconds <= MAX_WEATHER_AGE_SECONDS;
    }

    public static Info info(final String date, final float kelvin, final int conditionCode) {
        return info(date, kelvin, conditionCode, -1);
    }

    /** As {@link #info(String, float, int)}, with the watch's own battery percent (-1 to leave it out). */
    public static Info info(final String date, final float kelvin, final int conditionCode, final int batteryPercent) {
        return info(date, kelvin, conditionCode, batteryPercent, BatterySource.WATCH);
    }

    /** As above, with the battery of the given device. */
    public static Info info(final String date, final float kelvin, final int conditionCode, final int batteryPercent,
                            final BatterySource source) {
        final String temperature = temperature(kelvin);
        return new Info(date, temperature, temperature.isEmpty() ? null : sky(conditionCode), roundBattery(batteryPercent), source);
    }

    /** The phone's charge to the nearest 5 percent (0..100), or -1 when it is unknown (any negative value). */
    public static int roundBattery(final int percent) {
        if (percent < 0) {
            return -1;
        }
        return Math.min(100, (percent + 2) / 5 * 5);
    }

    /** "75%", or an empty text when the level is not shown. */
    public static String batteryText(final int battery) {
        return battery < 0 ? "" : battery + "%";
    }

    /**
     * Whether the picture on the watch is out of date enough to send it again. {@code previous} is what was
     * painted on the picture the watch has (null if the watch never got one with the overlay).
     */
    public static boolean shouldRefresh(@Nullable final Info previous, final long lastSentMillis, final Info now,
                                        final long nowMillis) {
        if (previous == null) {
            return true;
        }
        final long elapsed = nowMillis - lastSentMillis;
        final boolean clockWentBack = elapsed < 0;
        final boolean weatherAppeared = !previous.hasWeather() && now.hasWeather();
        final boolean batteryToggled = previous.hasBattery() != now.hasBattery()
                || (now.hasBattery() && previous.batterySource != now.batterySource);
        if ((!previous.date.equals(now.date) || weatherAppeared || batteryToggled)
                && (clockWentBack || elapsed >= DATE_MIN_INTERVAL_MS)) {
            return true;
        }
        final boolean weatherChanged = !previous.temperature.equals(now.temperature) || previous.sky != now.sky;
        final boolean batteryMoved = previous.hasBattery() && now.hasBattery()
                && Math.abs(previous.battery - now.battery) >= BATTERY_REFRESH_STEP;
        return (weatherChanged || batteryMoved) && (clockWentBack || elapsed >= WEATHER_MIN_INTERVAL_MS);
    }
}
