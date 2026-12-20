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

import android.content.Context;
import android.graphics.Color;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceCardAction;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.service.devices.tcl.movetime.MT10GWorkout;

/** The workout button on the card of the watch: one tap starts the workout mode, the next one ends it. */
public class MT10GWorkoutAction implements DeviceCardAction {
    /** Material green 500: the button lights up while the workout mode is on. */
    private static final int ACTIVE_TINT = Color.rgb(0x4C, 0xAF, 0x50);

    private static boolean active(@NonNull final GBDevice device) {
        return MT10GWorkout.isActive(device.getAddress(), System.currentTimeMillis());
    }

    @NonNull
    @Override
    public String getId() {
        return "mt10g_workout";
    }

    @Override
    public int getIcon(@NonNull final GBDevice device) {
        return R.drawable.ic_activity_running;
    }

    @NonNull
    @Override
    public String getDescription(@NonNull final GBDevice device, @NonNull final Context context) {
        return context.getString(R.string.mt10g_workout);
    }

    @Nullable
    @Override
    public String getLabel(@NonNull final GBDevice device, @NonNull final Context context) {
        return active(device) ? context.getString(R.string.on) : null;
    }

    @Nullable
    @Override
    public Integer getIconTint(@NonNull final GBDevice device, @NonNull final Context context) {
        return active(device) ? ACTIVE_TINT : null;
    }

    @Override
    public boolean isVisible(@NonNull final GBDevice device) {
        return device.isInitialized();
    }

    @Override
    public void onClick(@NonNull final GBDevice device, @NonNull final Context context) {
        GBApplication.deviceService(device).onSendConfiguration(MT10GConstants.PREF_WORKOUT_TOGGLE);
    }
}
