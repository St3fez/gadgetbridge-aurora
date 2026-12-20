/*  Copyright (C) 2021-2024 Andreas Shimokawa, jhey, José Rebelo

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
package nodomain.freeyourgadget.gadgetbridge.service.devices.huami.miband6;

import android.content.Context;
import android.net.Uri;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.devices.huami.HuamiFWHelper;
import nodomain.freeyourgadget.gadgetbridge.devices.huami.miband6.MiBand6FWHelper;
import nodomain.freeyourgadget.gadgetbridge.model.CallSpec;
import nodomain.freeyourgadget.gadgetbridge.model.NavigationInfoSpec;
import nodomain.freeyourgadget.gadgetbridge.service.btle.TransactionBuilder;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huami.miband5.MiBand5Support;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huami.operations.update.UpdateFirmwareOperation;
import nodomain.freeyourgadget.gadgetbridge.service.devices.huami.operations.update.UpdateFirmwareOperation2020;

public class MiBand6Support extends MiBand5Support {
    private static final Logger LOG = LoggerFactory.getLogger(MiBand6Support.class);

    @Override
    public void onFindDevice(boolean start) {
        final CallSpec callSpec = new CallSpec();
        callSpec.setCommand(start ? CallSpec.CALL_INCOMING : CallSpec.CALL_END);
        callSpec.setName("Gadgetbridge");
        onSetCallState(callSpec);
    }

    @Override
    public UpdateFirmwareOperation createUpdateFirmwareOperation(Uri uri) {
        return new UpdateFirmwareOperation2020(uri, this);
    }

    @Override
    protected MiBand6Support setDisplayItems(TransactionBuilder builder) {
        setDisplayItemsNew(builder, false, true, R.array.pref_miband6_display_items_default);
        return this;
    }

    @Override
    protected void setShortcuts(TransactionBuilder builder) {
        setDisplayItemsNew(builder, true, true, R.array.pref_miband6_shortcuts_default);
    }

    @Override
    public HuamiFWHelper createFWHelper(Uri uri, Context context) throws IOException {
        return new MiBand6FWHelper(uri, context);
    }


    @Override
    public boolean supportsSunriseSunsetWindHumidity() {
        return true;
    }

    // The Mi Band 6 firmware has only a fixed set of notification icons (no turn arrows) and does not
    // render custom icons, so the graphical turn-arrow cannot be shown. Instead we prepend a direction
    // arrow glyph to the instruction text, which the band's font can display.
    @Override
    public void onSetNavigationInfo(final NavigationInfoSpec navigationInfoSpec) {
        final String arrow = navArrowGlyph(navigationInfoSpec.getNextAction());
        final String instruction = navigationInfoSpec.getInstruction();
        if (!arrow.isEmpty() && instruction != null && !instruction.isBlank() && !instruction.startsWith(arrow)) {
            navigationInfoSpec.setInstruction(arrow + " " + instruction);
        }
        super.onSetNavigationInfo(navigationInfoSpec);
    }

    /** A direction arrow glyph for a {@link NavigationInfoSpec} action, or "" when the direction is unknown. */
    private static String navArrowGlyph(final int action) {
        switch (action) {
            case NavigationInfoSpec.ACTION_TURN_LEFT:
            case NavigationInfoSpec.ACTION_TURN_LEFT_SHARPLY:
                return "\u2190";       // <-  left
            case NavigationInfoSpec.ACTION_TURN_LEFT_SLIGHTLY:
            case NavigationInfoSpec.ACTION_KEEP_LEFT:
                return "\u2196";       // up-left
            case NavigationInfoSpec.ACTION_TURN_RIGHT:
            case NavigationInfoSpec.ACTION_TURN_RIGHT_SHARPLY:
                return "\u2192";       // ->  right
            case NavigationInfoSpec.ACTION_TURN_RIGHT_SLIGHTLY:
            case NavigationInfoSpec.ACTION_KEEP_RIGHT:
                return "\u2197";       // up-right
            case NavigationInfoSpec.ACTION_UTURN_LEFT:
            case NavigationInfoSpec.ACTION_ROUNDABOUT_UTURN:
                return "\u21A9";       // u-turn (left)
            case NavigationInfoSpec.ACTION_UTURN_RIGHT:
                return "\u21AA";       // u-turn (right)
            case NavigationInfoSpec.ACTION_ROUNDABOUT_LEFT:
                return "\u21BA";       // roundabout (counter-clockwise)
            case NavigationInfoSpec.ACTION_ROUNDABOUT_RIGHT:
            case NavigationInfoSpec.ACTION_ROUNDABOUT_STRAIGHT:
                return "\u21BB";       // roundabout (clockwise)
            case NavigationInfoSpec.ACTION_OFFROUTE:
                return "\u26A0";       // off route
            case NavigationInfoSpec.ACTION_FINISH:
                return "\u2691";       // destination
            case NavigationInfoSpec.ACTION_CONTINUE:
            case NavigationInfoSpec.ACTION_MERGE:
                return "\u2191";       // ^  straight on
            default:
                return "";             // unknown - no glyph, just the text
        }
    }

    @Override
    public int getActivitySampleSize() {
        return 8;
    }
}
