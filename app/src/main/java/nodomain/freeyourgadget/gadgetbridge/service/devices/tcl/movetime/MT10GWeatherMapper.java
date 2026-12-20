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

import java.util.ArrayList;
import java.util.List;

import nodomain.freeyourgadget.gadgetbridge.model.WeatherSpec;

/** Turns Gadgetbridge's {@link WeatherSpec} into what the MT10G weather screen asks for. */
public final class MT10GWeatherMapper {
    private static final int MAX_DAYS = 5;
    private static final int MAX_HOURS = 24;
    private static final long DAY_SECONDS = 86400L;

    private MT10GWeatherMapper() {
    }

    /**
     * True when {@code seconds} falls outside the daylight window of the spec's sunrise/sunset, repeated
     * every 24 hours. Without sun times it is considered day.
     */
    private static boolean isNightAt(final WeatherSpec spec, final long seconds) {
        final long rise = spec.getSunRise();
        final long set = spec.getSunSet();
        if (rise <= 0 || set <= rise) {
            return false;
        }
        final long sinceSunrise = ((seconds - rise) % DAY_SECONDS + DAY_SECONDS) % DAY_SECONDS;
        return sinceSunrise > set - rise;
    }

    public static MT10GWeather.Current current(final WeatherSpec spec) {
        final long now = spec.getTimestamp();
        final boolean night = isNightAt(spec, now);
        final float celsius = MT10GWeather.kelvinToCelsius(spec.getCurrentTemp());
        return new MT10GWeather.Current(now,
                MT10GWeather.accuWeatherIcon(spec.getCurrentConditionCode(), night),
                !night, celsius, MT10GWeather.celsiusToFahrenheit(celsius));
    }

    /** Today (from the current conditions and today's range) followed by the forecast days, at most five. */
    public static List<MT10GWeather.Day> days(final WeatherSpec spec) {
        final List<MT10GWeather.Day> out = new ArrayList<>();
        final long now = spec.getTimestamp();
        final int todayCode = spec.getCurrentConditionCode();
        out.add(new MT10GWeather.Day(now,
                MT10GWeather.accuWeatherIcon(todayCode, false), MT10GWeather.accuWeatherIcon(todayCode, true),
                MT10GWeather.kelvinToCelsius(spec.getTodayMinTemp()), MT10GWeather.kelvinToCelsius(spec.getTodayMaxTemp()),
                spec.getSunRise(), spec.getSunSet()));

        int offsetDays = 1;
        for (final WeatherSpec.Daily f : spec.getForecasts()) {
            if (out.size() >= MAX_DAYS) {
                break;
            }
            final long shift = offsetDays * DAY_SECONDS;
            final long sunrise = f.getSunRise() > 0 ? f.getSunRise() : (spec.getSunRise() > 0 ? spec.getSunRise() + shift : 0);
            final long sunset = f.getSunSet() > 0 ? f.getSunSet() : (spec.getSunSet() > 0 ? spec.getSunSet() + shift : 0);
            out.add(new MT10GWeather.Day(now + shift,
                    MT10GWeather.accuWeatherIcon(f.getConditionCode(), false),
                    MT10GWeather.accuWeatherIcon(f.getConditionCode(), true),
                    MT10GWeather.kelvinToCelsius(f.getMinTemp()), MT10GWeather.kelvinToCelsius(f.getMaxTemp()),
                    sunrise, sunset));
            offsetDays++;
        }
        return out;
    }

    /** The current hour and the next ones, at most 24. */
    public static List<MT10GWeather.Hour> hours(final WeatherSpec spec) {
        final List<MT10GWeather.Hour> out = new ArrayList<>();
        final long from = spec.getTimestamp() - 3600L;
        for (final WeatherSpec.Hourly h : spec.getHourly()) {
            if (out.size() >= MAX_HOURS) {
                break;
            }
            if (h.getTimestamp() > from) {
                out.add(new MT10GWeather.Hour(h.getTimestamp(),
                        MT10GWeather.accuWeatherIcon(h.getConditionCode(), isNightAt(spec, h.getTimestamp())),
                        MT10GWeather.kelvinToCelsius(h.getTemp())));
            }
        }
        return out;
    }
}
