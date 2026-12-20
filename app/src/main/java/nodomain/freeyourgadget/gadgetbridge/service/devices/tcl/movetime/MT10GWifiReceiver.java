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

import android.app.Notification;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.RemoteInput;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.devices.tcl.movetime.MT10GConstants;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.util.GB;

/**
 * The password prompt for the Wi-Fi the watch asks about: a notification with a text field, so the
 * password is typed on the phone and never goes through a chat or a file. The answer comes back here,
 * is handed to the device support in memory ({@link MT10GWifi#offer}) and sent to the watch.
 */
public class MT10GWifiReceiver extends BroadcastReceiver {
    private static final Logger LOG = LoggerFactory.getLogger(MT10GWifiReceiver.class);

    private static final String EXTRA_SSID = "mt10g_ssid";
    private static final String EXTRA_ADDRESS = "mt10g_address";
    private static final String KEY_PASSWORD = "mt10g_password";
    private static final int NOTIFICATION_ID = 0x4D54;
    /** The watch gives up after a while, so the prompt does not stay around for ever. */
    private static final long PROMPT_TIMEOUT_MS = 5L * 60 * 1000;

    /** Shows the prompt; {@code wrong} is true when the last password typed was refused. */
    public static void showPrompt(final Context context, final String address, final String ssid, final boolean wrong) {
        final Intent intent = new Intent(context, MT10GWifiReceiver.class)
                .putExtra(EXTRA_SSID, ssid)
                .putExtra(EXTRA_ADDRESS, address);
        final PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        final RemoteInput input = new RemoteInput.Builder(KEY_PASSWORD)
                .setLabel(context.getString(R.string.mt10g_wifi_label))
                .build();
        final NotificationCompat.Action action = new NotificationCompat.Action.Builder(
                R.drawable.ic_notification, context.getString(R.string.mt10g_wifi_action), pending)
                .addRemoteInput(input)
                .setAllowGeneratedReplies(false)
                .build();
        final String text = context.getString(wrong ? R.string.mt10g_wifi_wrong : R.string.mt10g_wifi_text, ssid);
        final Notification notification = new NotificationCompat.Builder(context, GB.NOTIFICATION_CHANNEL_ID_DEVICE_WARNINGS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.mt10g_wifi_title))
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setTimeoutAfter(PROMPT_TIMEOUT_MS)
                .addAction(action)
                .build();
        GB.notify(NOTIFICATION_ID, notification, context);
    }

    @Override
    public void onReceive(final Context context, final Intent intent) {
        final String ssid = intent.getStringExtra(EXTRA_SSID);
        final String address = intent.getStringExtra(EXTRA_ADDRESS);
        final Bundle results = RemoteInput.getResultsFromIntent(intent);
        final CharSequence typed = results == null ? null : results.getCharSequence(KEY_PASSWORD);
        if (ssid == null || address == null || typed == null) {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
            return;
        }
        final String password = typed.toString();
        if (!MT10GWifi.isValidPassword(password)) {
            showPrompt(context, address, ssid, true);
            return;
        }
        final GBDevice device = GBApplication.app().getDeviceManager().getDeviceByAddress(address);
        if (device == null) {
            LOG.warn("MT10G Wi-Fi password typed but the watch is not known any more");
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
            return;
        }
        MT10GWifi.offer(ssid, password);
        GBApplication.deviceService(device).onSendConfiguration(MT10GConstants.PREF_WIFI_SEND);
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
        GB.toast(context, context.getString(R.string.mt10g_wifi_sent), Toast.LENGTH_LONG, GB.INFO);
    }
}
