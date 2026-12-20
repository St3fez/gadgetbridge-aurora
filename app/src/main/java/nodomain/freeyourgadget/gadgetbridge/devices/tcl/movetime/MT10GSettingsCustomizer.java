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
package nodomain.freeyourgadget.gadgetbridge.devices.tcl.movetime;

import android.os.Parcel;

import androidx.preference.Preference;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Collections;
import java.util.Set;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSpecificSettingsCustomizer;
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSpecificSettingsHandler;
import nodomain.freeyourgadget.gadgetbridge.util.Prefs;

/**
 * Gadgetbridge only tells the device about a setting change for keys that are registered here: without
 * this, picking another watch face look saved the value and nothing else happened.
 */
public class MT10GSettingsCustomizer implements DeviceSpecificSettingsCustomizer {
    @Override
    public void onPreferenceChange(final Preference preference, final DeviceSpecificSettingsHandler handler) {
    }

    @Override
    public void customizeSettings(final DeviceSpecificSettingsHandler handler, final Prefs prefs, final String rootKey) {
        handler.addPreferenceHandlerFor(MT10GConstants.PREF_WATCH_LOOK);
        handler.addPreferenceHandlerFor(MT10GConstants.PREF_FACE_OVERLAY);
        handler.addPreferenceHandlerFor(MT10GConstants.PREF_FACE_BATTERY);
        // the read-only probe buttons carry no value: a tap tells the device support to run that probe
        for (final String key : new String[]{MT10GConstants.PREF_PROBE_BANDFS, MT10GConstants.PREF_PROBE_FACTORY}) {
            final Preference button = handler.findPreference(key);
            if (button != null) {
                button.setOnPreferenceClickListener(preference -> {
                    handler.notifyPreferenceChanged(key);
                    return true;
                });
            }
        }
        // the factory test starts something on the watch, so it only goes after a confirmation
        final Preference test = handler.findPreference(MT10GConstants.PREF_PROBE_TEST);
        if (test != null) {
            test.setOnPreferenceClickListener(preference -> {
                new MaterialAlertDialogBuilder(preference.getContext())
                        .setTitle(R.string.mt10g_probe_test_title)
                        .setMessage(R.string.mt10g_probe_test_message)
                        .setPositiveButton(R.string.mt10g_probe_test_go,
                                (dialog, which) -> handler.notifyPreferenceChanged(MT10GConstants.PREF_PROBE_TEST))
                        .setNegativeButton(R.string.mt10g_probe_test_cancel, null)
                        .show();
                return true;
            });
        }
    }

    @Override
    public Set<String> getPreferenceKeysWithSummary() {
        return Collections.emptySet();
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(final Parcel dest, final int flags) {
    }

    public static final Creator<MT10GSettingsCustomizer> CREATOR = new Creator<MT10GSettingsCustomizer>() {
        @Override
        public MT10GSettingsCustomizer createFromParcel(final Parcel in) {
            return new MT10GSettingsCustomizer();
        }

        @Override
        public MT10GSettingsCustomizer[] newArray(final int size) {
            return new MT10GSettingsCustomizer[size];
        }
    };
}
