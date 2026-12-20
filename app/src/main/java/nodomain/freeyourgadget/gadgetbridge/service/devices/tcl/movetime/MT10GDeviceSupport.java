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

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst;
import nodomain.freeyourgadget.gadgetbridge.database.DBHandler;
import nodomain.freeyourgadget.gadgetbridge.database.DBHelper;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventBatteryInfo;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventCallControl;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventCameraRemote;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventFindPhone;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventMusicControl;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventVersionInfo;
import nodomain.freeyourgadget.gadgetbridge.devices.tcl.movetime.MT10GConstants;
import nodomain.freeyourgadget.gadgetbridge.devices.GenericHeartRateSampleProvider;
import nodomain.freeyourgadget.gadgetbridge.devices.tcl.movetime.MT10GWallpaperInstallItem;
import nodomain.freeyourgadget.gadgetbridge.entities.DaoSession;
import nodomain.freeyourgadget.gadgetbridge.entities.GenericHeartRateSample;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.install.InstallItem;
import nodomain.freeyourgadget.gadgetbridge.install.InstallSession;
import nodomain.freeyourgadget.gadgetbridge.model.BatteryState;
import nodomain.freeyourgadget.gadgetbridge.model.ActivityUser;
import nodomain.freeyourgadget.gadgetbridge.model.CalendarEventSpec;
import nodomain.freeyourgadget.gadgetbridge.model.CallSpec;
import nodomain.freeyourgadget.gadgetbridge.model.MusicSpec;
import nodomain.freeyourgadget.gadgetbridge.model.MusicStateSpec;
import nodomain.freeyourgadget.gadgetbridge.model.NotificationSpec;
import nodomain.freeyourgadget.gadgetbridge.model.WeatherSpec;
import nodomain.freeyourgadget.gadgetbridge.model.weather.Weather;
import nodomain.freeyourgadget.gadgetbridge.service.btle.AbstractBTLESingleDeviceSupport;
import nodomain.freeyourgadget.gadgetbridge.service.btle.GattService;
import nodomain.freeyourgadget.gadgetbridge.service.btle.TransactionBuilder;
import nodomain.freeyourgadget.gadgetbridge.util.GB;
import nodomain.freeyourgadget.gadgetbridge.util.Prefs;

/**
 * Connects to a TCL MOVETIME MT10G without the TCL app or cloud: login (binding the watch to a neutral
 * user name if it does not know us), then time, notification types and battery; afterwards forwards
 * phone notifications. Only commands on the {@link MT10GCommands} allow-list are ever written.
 */
public class MT10GDeviceSupport extends AbstractBTLESingleDeviceSupport {
    private static final Logger LOG = LoggerFactory.getLogger(MT10GDeviceSupport.class);

    /** Notification types 1..19 are the ones the official app could enable. */
    private static final int[] ALL_NOTIFICATION_TYPES = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19};

    /** Error code the official app used when it had no weather data to give. */
    private static final int WEATHER_ERROR_NO_DATA = 4;

    /** Time without an answer after which a watch face background transfer is given up. */
    private static final long WALLPAPER_TIMEOUT_MS = 20000L;

    /**
     * How often the watch is asked for what it recorded (measurements made on the watch show up within this time).
     * Every question wakes the watch's radio, so it is not asked more often than needed; the fetch button of the
     * charts asks at once.
     */
    private static final long HISTORY_SYNC_INTERVAL_MS = 15 * 60 * 1000L;

    /** The first round after a connection comes early: it sends the face picture if the weather or the day changed. */
    private static final long FIRST_ROUND_DELAY_MS = 60 * 1000L;

    /** The raw log of history blocks Aurora cannot decode yet stops growing at this size. */
    private static final long RAW_LOG_MAX_BYTES = 2L * 1024 * 1024;
    private static final String RAW_LOG_NAME = "mt10g-history-raw.log";

    private MT10GFrame.Reassembler reassembler = new MT10GFrame.Reassembler();
    private int sequence = 0;
    private boolean bindTried = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable wallpaperTimeout = () -> failWallpaper("The watch stopped answering");
    private MT10GWallpaperTransfer wallpaper;
    /** Null while Aurora itself refreshes the picture (no install screen is waiting for it). */
    private InstallSession wallpaperSession;
    private InstallItem wallpaperItem;
    /** What is painted on the picture being sent; null when it goes without the date and weather. */
    private MT10GFaceOverlay.Info wallpaperInfo;
    /** The look ("faceType:needle") of the transfer in progress, remembered when it is done. */
    @Nullable
    private String wallpaperLook;
    private int wallpaperAwaitedSeq = -1;
    /** After a refresh that failed, Aurora waits before trying again so it does not keep the link busy. */
    private long faceAttemptMillis = 0L;

    // ---- read-only probes of the hidden test interface (see MT10GProbe) ----------------------------------
    private static final int PROBE_FACTORY = 0;
    private static final int PROBE_FS = 1;
    private static final int PROBE_TEST = 2;
    private static final String PROBE_LOG_NAME = "mt10g-probe.log";
    private static final String PROBE_FS_NAME = "mt10g-bandfs.bin";
    private final MT10GProbe probe = new MT10GProbe();
    private final Runnable probeTimeout = this::onProbeTimeout;
    /** Which probe is running (or ran last): one of the PROBE_* constants. */
    private int probeKind = PROBE_FACTORY;

    private final Runnable historySync = this::periodicHistorySync;
    private final Runnable workoutPoll = this::pollWorkout;
    private final Set<Integer> rawLogged = new HashSet<>();
    private volatile boolean newHeartRates = false;
    /** The watch's own charge as it last reported it, or -1. */
    private volatile int watchBattery = -1;

    private volatile boolean musicScreenOpen = false;
    private volatile boolean callShown = false;
    private MusicSpec lastMusic;
    private MusicStateSpec lastMusicState;

    public MT10GDeviceSupport() {
        super(LOG);
        addSupportedService(GattService.SERVICE_GAP.uuid);
        addSupportedService(GattService.SERVICE_GATT.uuid);
        addSupportedService(MT10GConstants.UUID_SERVICE);
    }

    @Override
    public boolean useAutoConnect() {
        return true;
    }

    @Override
    public void dispose() {
        handler.removeCallbacksAndMessages(null);
        MT10GWorkout.end(getDevice().getAddress());
        super.dispose();
    }

    @Override
    protected TransactionBuilder initializeDevice(final TransactionBuilder builder) {
        reassembler = new MT10GFrame.Reassembler();
        bindTried = false;
        rawLogged.clear();
        handler.removeCallbacks(workoutPoll);
        handler.removeCallbacks(calendarEnd);
        calendarSent.clear();
        calendarCleared = false;
        MT10GWorkout.end(getDevice().getAddress()); // a workout never survives a new connection
        preferLowPowerConnection();
        builder.setDeviceState(GBDevice.State.INITIALIZING);
        builder.notify(getCharacteristic(MT10GConstants.UUID_CHARACTERISTIC_NOTIFY), true);
        builder.setCallback(this);
        sendLogin(builder);
        return builder;
    }

    /**
     * The watch is a small battery on a link that mostly idles, so the first time it connects the link asks
     * Android for the slow, frugal connection parameters (the base class requests them right after this
     * initialisation). It is only a default: the switch in the connection settings stays the user's.
     */
    private void preferLowPowerConnection() {
        final Prefs prefs = getDevicePrefs();
        if (!prefs.contains(DeviceSettingsPreferenceConst.PREF_CONNECTION_PRIORITY_LOW_POWER)) {
            prefs.getPreferences().edit()
                    .putBoolean(DeviceSettingsPreferenceConst.PREF_CONNECTION_PRIORITY_LOW_POWER, true)
                    .apply();
            LOG.info("MT10G: low power connection requested by default");
        }
    }

    // ---- commands -------------------------------------------------------------------------------

    private void send(@NonNull final TransactionBuilder builder, final int cls, final int id, @Nullable final byte[] data) {
        if (!MT10GCommands.isAllowed(cls, id)) {
            throw new IllegalArgumentException("Command not allowed for the MT10G: " + cls + "/" + id);
        }
        final BluetoothGattCharacteristic characteristic = getCharacteristic(MT10GConstants.UUID_CHARACTERISTIC_WRITE);
        if (characteristic == null) {
            LOG.warn("MT10G write characteristic not found, dropping command {}/{}", cls, id);
            return;
        }
        sequence = (sequence % 0xFFFF) + 1;
        builder.writeChunkedData(characteristic, MT10GFrame.build(sequence, cls, id, data), MT10GConstants.WRITE_CHUNK);
    }

    private void sendLogin(final TransactionBuilder builder) {
        send(builder, MT10GCommands.CLASS_ACCOUNT, MT10GCommands.ID_LOGIN, MT10GPayloads.login(MT10GConstants.BIND_USER));
    }

    private void sendTime(final TransactionBuilder builder) {
        final Calendar now = Calendar.getInstance();
        final int offsetSeconds = TimeZone.getDefault().getOffset(now.getTimeInMillis()) / 1000;
        send(builder, MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_SET_TIME,
                MT10GPayloads.time(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH),
                        now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), now.get(Calendar.SECOND), offsetSeconds));
    }

    private void acknowledge(final MT10GFrame.Parsed frame) {
        final BluetoothGattCharacteristic characteristic = getCharacteristic(MT10GConstants.UUID_CHARACTERISTIC_WRITE);
        if (characteristic == null) {
            return;
        }
        final TransactionBuilder builder = createTransactionBuilder("mt10g ack");
        builder.writeChunkedData(characteristic, MT10GFrame.buildAck(frame.seq, frame.cls, frame.id), MT10GConstants.WRITE_CHUNK);
        builder.queue();
    }

    // ---- replies --------------------------------------------------------------------------------

    @Override
    public boolean onCharacteristicChanged(final BluetoothGatt gatt, final BluetoothGattCharacteristic characteristic,
                                           final byte[] value) {
        super.onCharacteristicChanged(gatt, characteristic, value);
        if (!MT10GConstants.UUID_CHARACTERISTIC_NOTIFY.equals(characteristic.getUuid())) {
            LOG.debug("Unhandled characteristic changed: {}", characteristic.getUuid());
            return false;
        }
        for (final byte[] raw : reassembler.feed(value)) {
            handleFrame(MT10GFrame.parse(raw));
        }
        return true;
    }

    private void handleFrame(@Nullable final MT10GFrame.Parsed frame) {
        if (frame == null) {
            return;
        }
        if (frame.ack) {
            if (frame.cls == MT10GCommands.CLASS_SETTINGS && isWallpaperCommand(frame.id)) {
                onWallpaperAck(frame);
            } else if (frame.error) {
                LOG.warn("MT10G rejected command {}/{} (seq {})", frame.cls, frame.id, frame.seq);
            }
            return;
        }
        acknowledge(frame);

        final List<byte[]> items = frame.items();
        logFrame(frame, items);
        final int code = items.isEmpty() || items.get(0).length == 0 ? -1 : items.get(0)[0] & 0xFF;
        if (frame.cls == MT10GCommands.CLASS_ACCOUNT && frame.id == MT10GCommands.ID_LOGIN) {
            onLoginReply(code);
        } else if (frame.cls == MT10GCommands.CLASS_ACCOUNT && frame.id == MT10GCommands.ID_BIND) {
            onBindReply(code);
        } else if (frame.cls == MT10GCommands.CLASS_SETTINGS && frame.id == MT10GCommands.ID_BATTERY) {
            onBatteryReply(items);
        } else if (frame.cls == MT10GCommands.CLASS_WEATHER && items.isEmpty()) {
            // a request (no data) from the weather screen; frames carrying data are not answered, so no ping-pong
            final TransactionBuilder builder = createTransactionBuilder("mt10g weather reply");
            sendWeather(builder, frame.id);
            builder.queue();
        } else if (frame.cls == MT10GCommands.CLASS_SETTINGS && frame.id == MT10GCommands.ID_MAINCODE_VERSION) {
            onVersionReply(items);
        } else if (frame.cls == MT10GCommands.CLASS_HEALTH) {
            onHealth(frame.id, items);
        } else if (frame.cls == MT10GWifi.CLASS_WIFI && frame.id == MT10GWifi.ID_REQUEST) {
            onWifiRequest(items);
        } else if (probe.isActive() && (frame.cls == MT10GProbe.CLASS_DEBUG || frame.cls == MT10GProbe.CLASS_FACTORY)) {
            onProbeFrame(frame, items);
        } else {
            onControlRequest(MT10GControls.decode(frame.cls, frame.id, items.isEmpty() ? null : items.get(0)));
        }
    }

    /** What the watch sent, for finding out what a command answers; the bytes only for settings (no personal data). */
    private void logFrame(final MT10GFrame.Parsed frame, final List<byte[]> items) {
        // the Wi-Fi request carries a network name, so only its answers (a status) are shown in hex
        final boolean wifiStatus = frame.cls == MT10GWifi.CLASS_WIFI && frame.id != MT10GWifi.ID_REQUEST;
        if ((frame.cls == MT10GCommands.CLASS_SETTINGS || wifiStatus) && !items.isEmpty()) {
            final StringBuilder hex = new StringBuilder();
            for (final byte b : items.get(0)) {
                hex.append(String.format("%02x ", b & 0xFF));
            }
            LOG.debug("MT10G frame {}/{} items={} first={}", frame.cls, frame.id, items.size(),
                    frame.id == MT10GCommands.ID_MAINCODE_VERSION ? "(version text)" : hex.toString().trim());
        } else {
            LOG.debug("MT10G frame {}/{} items={}", frame.cls, frame.id, items.size());
        }
    }

    // ---- Wi-Fi password ---------------------------------------------------------------------------------

    /** The watch scanned for networks and its owner picked one: ask for the password on the phone. */
    private void onWifiRequest(final List<byte[]> items) {
        final String ssid = MT10GWifi.parseSsid(items.isEmpty() ? null : items.get(0));
        if (ssid == null) {
            LOG.warn("MT10G the watch asked for a Wi-Fi password without a network name");
            return;
        }
        LOG.info("MT10G the watch asks for the password of a Wi-Fi network (name of {} characters)", ssid.length());
        MT10GWifiReceiver.showPrompt(getContext(), getDevice().getAddress(), ssid, false);
    }

    /** Sends the password typed in the notification; it only lives in memory and is dropped here. */
    private void sendWifiPassword() {
        final MT10GWifi.Pending pending = MT10GWifi.take();
        if (pending == null) {
            return;
        }
        final byte[] payload;
        try {
            payload = MT10GWifi.passwordPayload(pending.ssid, pending.password);
        } catch (final IllegalArgumentException e) {
            LOG.warn("MT10G Wi-Fi answer not sent: {}", e.getMessage());
            return;
        }
        sendToWatch("mt10g wifi password", MT10GWifi.CLASS_WIFI, MT10GWifi.ID_PASSWORD, payload);
        LOG.info("MT10G Wi-Fi password sent (name of {} characters)", pending.ssid.length());
    }

    // ---- read-only probes of the hidden test interface ------------------------------------------------

    /** Starts one probe (the tap on a button of the diagnostics screen); the answers come back through {@link #onProbeFrame}. */
    private void startProbe(final int kind) {
        if (!getDevice().isInitialized()) {
            GB.toast(getContext(), getContext().getString(R.string.mt10g_probe_not_connected), Toast.LENGTH_LONG, GB.ERROR);
            return;
        }
        synchronized (this) {
            if (wallpaper != null || probe.isActive()) {
                GB.toast(getContext(), getContext().getString(R.string.mt10g_probe_busy), Toast.LENGTH_LONG, GB.ERROR);
                return;
            }
            probeKind = kind;
        }
        LOG.info("MT10G probe started: {}", kind == PROBE_FS ? "band file system"
                : kind == PROBE_TEST ? "manual factory test" : "factory reads");
        sendProbeSteps(kind == PROBE_FS ? probe.startBandFs()
                : kind == PROBE_TEST ? probe.startFactoryTest() : probe.startFactory());
        armProbeTimeout();
    }

    private void armProbeTimeout() {
        handler.removeCallbacks(probeTimeout);
        handler.postDelayed(probeTimeout, probe.timeoutMillis());
    }

    private void onProbeFrame(final MT10GFrame.Parsed frame, final List<byte[]> items) {
        sendProbeSteps(probe.onFrame(frame.cls, frame.id, items));
        if (probe.isFinished()) {
            finishProbe();
        } else {
            armProbeTimeout();
        }
    }

    private void onProbeTimeout() {
        if (!probe.isActive()) {
            return;
        }
        sendProbeSteps(probeKind == PROBE_FS ? probe.abort("the watch stopped answering") : probe.onTimeout());
        if (probe.isFinished()) {
            finishProbe();
        } else {
            armProbeTimeout();
        }
    }

    /** Writes the probe commands; every one is checked against the closed read-only list first. */
    private void sendProbeSteps(final List<MT10GProbe.Step> steps) {
        if (steps.isEmpty()) {
            return;
        }
        final BluetoothGattCharacteristic characteristic = getCharacteristic(MT10GConstants.UUID_CHARACTERISTIC_WRITE);
        if (characteristic == null) {
            LOG.warn("MT10G write characteristic not found, dropping the probe commands");
            return;
        }
        final TransactionBuilder builder = createTransactionBuilder("mt10g probe");
        for (final MT10GProbe.Step step : steps) {
            final boolean allowed = MT10GProbe.isProbeAllowed(step.cls, step.id)
                    || (probeKind == PROBE_TEST && MT10GProbe.isTestAllowed(step.cls, step.id));
            if (!allowed) {
                throw new IllegalArgumentException("Command not on the probe list: " + step.cls + "/" + step.id);
            }
            sequence = (sequence % 0xFFFF) + 1;
            builder.writeChunkedData(characteristic, MT10GFrame.build(sequence, step.cls, step.id, step.data), MT10GConstants.WRITE_CHUNK);
        }
        builder.queue();
    }

    /** Keeps what the probe found in private files of the app and tells the user the outcome; no content goes to the log. */
    private void finishProbe() {
        handler.removeCallbacks(probeTimeout);
        final String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new java.util.Date());
        final String summary;
        final StringBuilder note = new StringBuilder(stamp).append(' ');
        if (probeKind == PROBE_FS) {
            final byte[] bytes = probe.bandFsBytes();
            if (bytes.length > 0) {
                writeFile(faceFile(PROBE_FS_NAME), bytes);
            }
            summary = probe.isSuccess()
                    ? "band file system read: " + bytes.length + " bytes"
                    : "band file system read failed (" + probe.failure() + "), " + bytes.length + " of " + probe.expectedBytes() + " bytes";
            note.append(summary).append('\n');
        } else if (probeKind == PROBE_TEST) {
            summary = probe.isSuccess() ? "manual factory test started, see the watch" : "manual factory test failed (" + probe.failure() + ")";
            note.append(summary).append('\n').append(probe.factoryLog());
        } else {
            summary = probe.isSuccess() ? "factory reads done" : "factory reads failed (" + probe.failure() + ")";
            note.append(summary).append('\n').append(probe.factoryLog());
        }
        appendFile(faceFile(PROBE_LOG_NAME), note.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        LOG.info("MT10G probe finished: {}", summary);
        GB.toast(getContext(), getContext().getString(R.string.mt10g_probe_result, summary), Toast.LENGTH_LONG,
                probe.isSuccess() ? GB.INFO : GB.ERROR);
    }

    private void appendFile(final File file, final byte[] bytes) {
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write(bytes);
        } catch (final IOException e) {
            LOG.warn("Could not append to {}", file.getName(), e);
        }
    }

    // ---- history sync: heart rate ---------------------------------------------------------------

    private void onHealth(final int id, final List<byte[]> items) {
        if (id == MT10GCommands.ID_WORKOUT_REALTIME) {
            onWorkoutData(items);
        } else if (id == MT10GRealtime.ID_SPORT) {
            onRealtimeSport(items);
        } else if (id == MT10GRealtime.ID_SLEEP) {
            onRealtimeSleep(items);
        } else if (id == MT10GCommands.ID_SYNC_DATA && !items.isEmpty()) {
            final byte[] item = items.get(0);
            final int type = MT10GHealth.dataType(item);
            LOG.debug("MT10G history block of type {} ({} bytes)", type, item.length);
            if (MT10GHealth.isDecoded(type)) {
                saveHeartRates(MT10GHealth.heartRates(item, TimeZone.getDefault(), System.currentTimeMillis()));
            } else {
                // steps, sleep and the like are not decoded yet: keep the bytes so that nothing the watch hands over is lost
                logRaw(item);
            }
            final byte[] answer = MT10GHealth.syncAck(item);
            if (answer.length > 0) {
                reply("mt10g history answer", MT10GCommands.CLASS_HEALTH, MT10GCommands.ID_SYNC_DATA, answer);
            }
        } else if (id == MT10GCommands.ID_SYNC_END) {
            LOG.info("MT10G history sync finished");
            if (newHeartRates) {
                newHeartRates = false;
                GB.signalActivityDataFinish(getDevice()); // lets the charts and the dashboard reload
            }
        }
    }

    /** Appends a block to the raw log in the app's own folder (a block already logged this session is skipped). */
    private void logRaw(final byte[] item) {
        if (rawLogged.add(Arrays.hashCode(item))) {
            appendRawLine(MT10GHealth.rawLine(System.currentTimeMillis(), item));
        }
    }

    private void appendRawLine(final String line) {
        final File dir = getContext().getExternalFilesDir(null);
        if (dir == null) {
            return;
        }
        final File file = new File(dir, RAW_LOG_NAME);
        if (file.length() > RAW_LOG_MAX_BYTES) {
            return;
        }
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write(line.getBytes(StandardCharsets.US_ASCII));
        } catch (final IOException e) {
            LOG.warn("Unable to write the MT10G raw history log", e);
        }
    }

    // ---- workout mode -------------------------------------------------------------------------------------

    /** The button of the device card: switches the workout mode on or off. */
    private void toggleWorkout() {
        final String address = getDevice().getAddress();
        if (MT10GWorkout.isActive(address, System.currentTimeMillis())) {
            stopWorkout();
            GB.toast(getContext(), getContext().getString(R.string.mt10g_workout_stopped), Toast.LENGTH_SHORT, GB.INFO);
        } else if (getDevice().isInitialized()) {
            startWorkout();
            GB.toast(getContext(), getContext().getString(R.string.mt10g_workout_started), Toast.LENGTH_LONG, GB.INFO);
        } else {
            GB.toast(getContext(), getContext().getString(R.string.mt10g_probe_not_connected), Toast.LENGTH_LONG, GB.ERROR);
        }
    }

    /** Realtime mode on, then the watch is asked for its workout data now and every 30 seconds. */
    private void startWorkout() {
        MT10GWorkout.begin(getDevice().getAddress(), System.currentTimeMillis());
        sendToWatch("mt10g workout on", MT10GCommands.CLASS_HEALTH, MT10GCommands.ID_SET_SYNC, MT10GWorkout.realtimeSwitch(true));
        sendToWatch("mt10g workout sleep state", MT10GCommands.CLASS_HEALTH, MT10GRealtime.ID_SLEEP, null); // as the official app did
        LOG.info("MT10G workout mode on");
        getDevice().sendDeviceUpdateIntent(getContext());
        pollWorkout();
    }

    private void stopWorkout() {
        handler.removeCallbacks(workoutPoll);
        MT10GWorkout.end(getDevice().getAddress());
        if (getDevice().isInitialized()) {
            sendToWatch("mt10g workout off", MT10GCommands.CLASS_HEALTH, MT10GCommands.ID_SET_SYNC, MT10GWorkout.realtimeSwitch(false));
        }
        LOG.info("MT10G workout mode off");
        getDevice().sendDeviceUpdateIntent(getContext());
    }

    /** Asks for the workout data, then again in 30 seconds; ends the mode when it ran out or the watch is gone. */
    private void pollWorkout() {
        handler.removeCallbacks(workoutPoll);
        final String address = getDevice().getAddress();
        if (!MT10GWorkout.isActive(address, System.currentTimeMillis())) {
            if (getDevice().isInitialized()) {
                stopWorkout(); // ran past the time limit: the watch goes back to the normal mode
            } else {
                MT10GWorkout.end(address);
            }
            return;
        }
        if (!getDevice().isInitialized()) {
            MT10GWorkout.end(address);
            getDevice().sendDeviceUpdateIntent(getContext());
            return;
        }
        if (wallpaper == null) { // never interleave with a picture transfer
            sendToWatch("mt10g workout data", MT10GCommands.CLASS_HEALTH, MT10GCommands.ID_WORKOUT_REALTIME, null);
        }
        handler.postDelayed(workoutPoll, MT10GWorkout.POLL_INTERVAL_MS);
    }

    /** The raw log gets at most one realtime line per this time, so a workout does not fill it. */
    private static final long REALTIME_LOG_INTERVAL_MS = 10 * 1000L;
    private long realtimeLoggedMillis = 0L;

    /**
     * The watch pushes the day's totals while the realtime mode is on. They are answered like the official app did
     * and written (bytes and numbers) to the raw log, to learn what the watch counts before building charts on it.
     */
    private void onRealtimeSport(final List<byte[]> items) {
        if (MT10GWorkout.isActive(getDevice().getAddress(), System.currentTimeMillis())) {
            reply("mt10g realtime answer", MT10GCommands.CLASS_HEALTH, MT10GRealtime.ID_SPORT, MT10GRealtime.answer());
        }
        if (items.isEmpty()) {
            return;
        }
        final long now = System.currentTimeMillis();
        if (now - realtimeLoggedMillis < REALTIME_LOG_INTERVAL_MS && now >= realtimeLoggedMillis) {
            return;
        }
        realtimeLoggedMillis = now;
        final MT10GRealtime.SportTotals totals = MT10GRealtime.sportTotals(items.get(0));
        appendRawLine(MT10GHealth.rawLine(now, "realtime-sport", items.get(0)).trim()
                + (totals == null ? " | not 20-byte records" : " | " + totals.summary()) + "\n");
        LOG.debug("MT10G realtime sport block of {} bytes", items.get(0).length);
    }

    private void onRealtimeSleep(final List<byte[]> items) {
        if (!items.isEmpty()) {
            appendRawLine(MT10GHealth.rawLine(System.currentTimeMillis(), "realtime-sleep", items.get(0)));
        }
    }

    /** What the watch answered: the heart rate is stored (one sample per 30 seconds), the bytes are kept for later study. */
    private void onWorkoutData(final List<byte[]> items) {
        if (items.isEmpty()) {
            return;
        }
        final byte[] item = items.get(0);
        appendRawLine(MT10GHealth.rawLine(System.currentTimeMillis(), "workout", item));
        final List<MT10GHealth.HeartRate> rates = MT10GWorkout.thin(
                MT10GWorkout.heartRates(item, TimeZone.getDefault(), System.currentTimeMillis()), MT10GWorkout.POLL_INTERVAL_MS);
        LOG.debug("MT10G workout block of {} bytes, {} heart rate samples", item.length, rates.size());
        if (!rates.isEmpty()) {
            saveHeartRates(rates);
            newHeartRates = false;
            GB.signalActivityDataFinish(getDevice());
        }
    }

    private void saveHeartRates(final List<MT10GHealth.HeartRate> records) {
        if (records.isEmpty()) {
            return;
        }
        try (DBHandler db = GBApplication.acquireDB()) {
            final DaoSession session = db.getDaoSession();
            final Long userId = DBHelper.getUser(session).getId();
            final Long deviceId = DBHelper.getDevice(getDevice(), session).getId();
            final GenericHeartRateSampleProvider provider = new GenericHeartRateSampleProvider(getDevice(), session);
            final List<GenericHeartRateSample> samples = new ArrayList<>();
            for (final MT10GHealth.HeartRate record : records) {
                samples.add(new GenericHeartRateSample(record.timestampMillis, deviceId, userId, record.average));
            }
            provider.addSamples(samples);
            newHeartRates = true;
            LOG.info("Saved {} heart rate samples from the MT10G", samples.size());
        } catch (final Exception e) {
            LOG.warn("Unable to save the MT10G heart rate samples", e);
        }
    }

    /** The phone cannot start a measurement: the watch measures on its own screen, so this just fetches what it has. */
    @Override
    public void onHeartRateTest() {
        GB.toast(getContext(), getContext().getString(R.string.mt10g_heart_rate_hint), Toast.LENGTH_LONG, GB.INFO);
        sendToWatch("mt10g sync history", MT10GCommands.CLASS_HEALTH, MT10GCommands.ID_SYNC_BEGIN, MT10GHealth.syncBegin(0));
    }

    @Override
    public void onFetchRecordedData(final int dataTypes) {
        sendToWatch("mt10g sync history", MT10GCommands.CLASS_HEALTH, MT10GCommands.ID_SYNC_BEGIN, MT10GHealth.syncBegin(0));
    }

    // ---- controls from the watch: music keys, call buttons, find my phone, camera ---------------

    private void onControlRequest(@Nullable final MT10GControls.Request request) {
        if (request == null) {
            return;
        }
        LOG.debug("MT10G request: {}", request);
        switch (request) {
            case MEDIA_OPEN:
                musicScreenOpen = true;
                pushMusic();
                break;
            case MEDIA_CLOSE:
                musicScreenOpen = false;
                break;
            case MEDIA_PLAY:
                handleGBDeviceEvent(new GBDeviceEventMusicControl(GBDeviceEventMusicControl.Event.PLAY));
                break;
            case MEDIA_PAUSE:
                handleGBDeviceEvent(new GBDeviceEventMusicControl(GBDeviceEventMusicControl.Event.PAUSE));
                break;
            case MEDIA_NEXT:
                handleGBDeviceEvent(new GBDeviceEventMusicControl(GBDeviceEventMusicControl.Event.NEXT));
                break;
            case MEDIA_PREVIOUS:
                handleGBDeviceEvent(new GBDeviceEventMusicControl(GBDeviceEventMusicControl.Event.PREVIOUS));
                break;
            case MEDIA_VOLUME_UP:
                handleGBDeviceEvent(new GBDeviceEventMusicControl(GBDeviceEventMusicControl.Event.VOLUMEUP));
                break;
            case MEDIA_VOLUME_DOWN:
                handleGBDeviceEvent(new GBDeviceEventMusicControl(GBDeviceEventMusicControl.Event.VOLUMEDOWN));
                break;
            case CALL_SILENCE:
                handleGBDeviceEvent(new GBDeviceEventCallControl(GBDeviceEventCallControl.Event.IGNORE));
                break;
            case CALL_REJECT:
                handleGBDeviceEvent(new GBDeviceEventCallControl(GBDeviceEventCallControl.Event.REJECT));
                break;
            case FIND_PHONE_START:
            case FIND_PHONE_STOP: {
                final GBDeviceEventFindPhone find = new GBDeviceEventFindPhone();
                find.event = request == MT10GControls.Request.FIND_PHONE_START
                        ? GBDeviceEventFindPhone.Event.START : GBDeviceEventFindPhone.Event.STOP;
                handleGBDeviceEvent(find);
                break;
            }
            case CAMERA_OPEN:
                handleGBDeviceEvent(new GBDeviceEventCameraRemote(GBDeviceEventCameraRemote.Event.OPEN_CAMERA));
                reply("mt10g camera opened", MT10GCommands.CLASS_CAMERA, MT10GCommands.ID_CAMERA_OPENED, null);
                break;
            case CAMERA_SHOOT:
                handleGBDeviceEvent(new GBDeviceEventCameraRemote(GBDeviceEventCameraRemote.Event.TAKE_PICTURE));
                reply("mt10g camera taken", MT10GCommands.CLASS_CAMERA, MT10GCommands.ID_CAMERA_TAKEN, null);
                break;
            case CAMERA_EXIT:
                handleGBDeviceEvent(new GBDeviceEventCameraRemote(GBDeviceEventCameraRemote.Event.CLOSE_CAMERA));
                reply("mt10g camera closed", MT10GCommands.CLASS_CAMERA, MT10GCommands.ID_CAMERA_CLOSED, null);
                break;
            default:
                break;
        }
    }

    /** Writes one command from a callback (the device is connected there, so no IOException to handle). */
    private void reply(final String task, final int cls, final int id, @Nullable final byte[] data) {
        final TransactionBuilder builder = createTransactionBuilder(task);
        send(builder, cls, id, data);
        builder.queue();
    }

    /** Writes one command on behalf of the phone side; dropped with a warning when the watch is not ready. */
    private void sendToWatch(final String task, final int cls, final int id, @Nullable final byte[] data) {
        try {
            final TransactionBuilder builder = performInitialized(task);
            send(builder, cls, id, data);
            builder.queue();
        } catch (final IOException e) {
            LOG.warn("Unable to send {} to the MT10G", task, e);
        }
    }

    // ---- music ----------------------------------------------------------------------------------

    /** The watch only gets the track and state while its music screen is open, and all of it when it opens. */
    private void pushMusic() {
        if (lastMusic != null) {
            reply("mt10g music info", MT10GCommands.CLASS_MEDIA, MT10GCommands.ID_MEDIA_INFO,
                    MT10GControls.musicInfo(lastMusic.getArtist(), lastMusic.getTrack()));
        }
        if (lastMusicState != null) {
            reply("mt10g music state", MT10GCommands.CLASS_MEDIA, MT10GCommands.ID_MEDIA_STATE,
                    MT10GControls.playState(lastMusicState.getState() == MusicStateSpec.STATE_PLAYING));
        }
    }

    @Override
    public void onSetMusicInfo(final MusicSpec musicSpec) {
        lastMusic = musicSpec;
        if (musicScreenOpen) {
            sendToWatch("mt10g music info", MT10GCommands.CLASS_MEDIA, MT10GCommands.ID_MEDIA_INFO,
                    MT10GControls.musicInfo(musicSpec.getArtist(), musicSpec.getTrack()));
        }
    }

    @Override
    public void onSetMusicState(final MusicStateSpec stateSpec) {
        lastMusicState = stateSpec;
        if (musicScreenOpen) {
            sendToWatch("mt10g music state", MT10GCommands.CLASS_MEDIA, MT10GCommands.ID_MEDIA_STATE,
                    MT10GControls.playState(stateSpec.getState() == MusicStateSpec.STATE_PLAYING));
        }
    }

    // ---- calls and find my watch ----------------------------------------------------------------

    @Override
    public void onSetCallState(final CallSpec callSpec) {
        switch (callSpec.getCommand()) {
            case CallSpec.CALL_INCOMING: {
                final String who = firstNonEmpty(callSpec.getName(), callSpec.getNumber());
                callShown = true;
                sendToWatch("mt10g incoming call", MT10GCommands.CLASS_CALL, MT10GCommands.ID_CALL_RINGING,
                        MT10GControls.caller(who));
                break;
            }
            case CallSpec.CALL_ACCEPT:
            case CallSpec.CALL_START:
                if (callShown) {
                    sendToWatch("mt10g call accepted", MT10GCommands.CLASS_CALL, MT10GCommands.ID_CALL_ACCEPTED, null);
                }
                break;
            case CallSpec.CALL_REJECT:
            case CallSpec.CALL_END:
                if (callShown) {
                    callShown = false;
                    sendToWatch("mt10g call ended", MT10GCommands.CLASS_CALL, MT10GCommands.ID_CALL_ENDED, null);
                }
                break;
            default:
                break;
        }
    }

    @Override
    public void onFindDevice(final boolean start) {
        sendToWatch("mt10g find my watch", MT10GCommands.CLASS_FIND,
                start ? MT10GCommands.ID_FIND_WATCH_START : MT10GCommands.ID_FIND_WATCH_CANCEL, null);
    }

    // ---- calendar --------------------------------------------------------------------------------

    /** The watch keeps a short list of events; the phone sends the nearest ones only. */
    private static final int MAX_CALENDAR_EVENTS = 20;
    /** A round of changes is closed this long after the last one. */
    private static final long CALENDAR_END_DELAY_MS = 2000L;

    /** Ids of the events this connection has put on the watch. */
    private final Set<Integer> calendarSent = new HashSet<>();
    /** The watch list is emptied once per connection, before the first event, so nothing is there twice. */
    private boolean calendarCleared = false;
    private final Runnable calendarEnd = this::sendCalendarEnd;

    @Override
    public void onAddCalendarEvent(final CalendarEventSpec spec) {
        if (spec.getType() != CalendarEventSpec.TYPE_UNKNOWN) {
            return; // generated sunrise and sunset events
        }
        final int id = MT10GCalendar.eventId(spec.getId());
        if (!calendarSent.contains(id) && calendarSent.size() >= MAX_CALENDAR_EVENTS) {
            LOG.debug("MT10G calendar is full, one event left out");
            return;
        }
        final long start = spec.getTimestamp() * 1000L;
        final long end = start + spec.getDurationInSeconds() * 1000L;
        final byte[] payload = MT10GCalendar.eventPayload(id, spec.getTitle(), spec.getLocation(), spec.getDescription(),
                start, end, spec.getAllDay(), spec.getReminders(), TimeZone.getDefault(), System.currentTimeMillis());
        try {
            final TransactionBuilder builder = performInitialized("mt10g calendar event");
            if (!calendarCleared) {
                send(builder, MT10GCalendar.CLASS_CALENDAR, MT10GCalendar.ID_DELETE, MT10GCalendar.deleteAllPayload());
                calendarCleared = true;
                calendarSent.clear();
            }
            send(builder, MT10GCalendar.CLASS_CALENDAR,
                    calendarSent.add(id) ? MT10GCalendar.ID_ADD : MT10GCalendar.ID_UPDATE, payload);
            builder.queue();
        } catch (final IOException e) {
            LOG.warn("Unable to send a calendar event to the MT10G", e);
            return;
        }
        handler.removeCallbacks(calendarEnd);
        handler.postDelayed(calendarEnd, CALENDAR_END_DELAY_MS);
        LOG.info("MT10G calendar event sent ({} on the watch)", calendarSent.size());
    }

    @Override
    public void onDeleteCalendarEvent(final byte type, final long id) {
        final int eventId = MT10GCalendar.eventId(id);
        if (type != CalendarEventSpec.TYPE_UNKNOWN || !calendarSent.remove(eventId)) {
            return;
        }
        sendToWatch("mt10g calendar delete", MT10GCalendar.CLASS_CALENDAR, MT10GCalendar.ID_DELETE, MT10GCalendar.deletePayload(eventId));
        handler.removeCallbacks(calendarEnd);
        handler.postDelayed(calendarEnd, CALENDAR_END_DELAY_MS);
    }

    private void sendCalendarEnd() {
        if (getDevice().isInitialized()) {
            sendToWatch("mt10g calendar end", MT10GCalendar.CLASS_CALENDAR, MT10GCalendar.ID_SYNC_END,
                    MT10GCalendar.syncEndPayload(calendarSent.size()));
        }
    }

    private void onLoginReply(final int code) {
        if (code == 0) {
            finishInitialization();
        } else if (code == 1 && !bindTried) {
            // the watch does not know us yet: bind it to our neutral user name, then log in again
            LOG.info("MT10G does not know this user, binding");
            bindTried = true;
            final TransactionBuilder builder = createTransactionBuilder("mt10g bind");
            send(builder, MT10GCommands.CLASS_ACCOUNT, MT10GCommands.ID_BIND,
                    MT10GPayloads.bind(MT10GConstants.BIND_USER, MT10GConstants.BIND_PHONE_NAME));
            builder.queue();
        } else {
            failInitialization("MT10G login refused (code " + code + "). It may be bound to another account.");
        }
    }

    private void onBindReply(final int code) {
        if (code != 0) {
            failInitialization("MT10G refused to bind (code " + code + ").");
            return;
        }
        final TransactionBuilder builder = createTransactionBuilder("mt10g login after bind");
        sendLogin(builder);
        builder.queue();
    }

    private void finishInitialization() {
        final TransactionBuilder builder = createTransactionBuilder("mt10g initialize");
        sendTime(builder);
        send(builder, MT10GCommands.CLASS_NOTIFICATION, MT10GCommands.ID_NOTIFICATION_STATUS,
                MT10GPayloads.enabledNotificationTypes(ALL_NOTIFICATION_TYPES));
        send(builder, MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_BATTERY, null);
        send(builder, MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_MAINCODE_VERSION, null);
        sendUserSettings(builder);
        // the official app switched these watch screens on at every connection
        send(builder, MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_MUSIC_SWITCH, MT10GSettings.featureSwitch(true));
        send(builder, MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_CAMERA_SWITCH, MT10GSettings.featureSwitch(true));
        send(builder, MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_VIDEO_SWITCH, MT10GSettings.featureSwitch(true));
        send(builder, MT10GCommands.CLASS_HEALTH, MT10GCommands.ID_SYNC_BEGIN, MT10GHealth.syncBegin(0));
        builder.setDeviceState(GBDevice.State.INITIALIZED);
        builder.queue();
        scheduleHistorySync(FIRST_ROUND_DELAY_MS);
    }

    /** Height, weight, gender and age for the step and calorie counting, and the daily goals. */
    private void sendUserSettings(final TransactionBuilder builder) {
        final ActivityUser user = new ActivityUser();
        send(builder, MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_PROFILE,
                MT10GSettings.profile(user.getHeightCm(), user.getWeightKg(),
                        user.getGender() == ActivityUser.GENDER_MALE, user.getAge()));
        send(builder, MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_TARGET,
                MT10GSettings.target(user.getStepsGoal(), user.getSleepDurationGoal()));
    }

    // ---- periodic history sync --------------------------------------------------------------------

    private void scheduleHistorySync(final long delayMillis) {
        handler.removeCallbacks(historySync);
        handler.postDelayed(historySync, delayMillis);
    }

    /** Asks the watch for what it recorded since last time; stops by itself when the watch is gone. */
    private void periodicHistorySync() {
        if (!getDevice().isInitialized()) {
            return;
        }
        refreshFace(false); // a new day or new weather: send the picture again (this starts a transfer)
        if (wallpaper == null) { // never interleave with a picture transfer
            // the watch only tells its charge when asked; the answer feeds the battery on the face
            sendToWatch("mt10g battery", MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_BATTERY, null);
            sendToWatch("mt10g sync history", MT10GCommands.CLASS_HEALTH, MT10GCommands.ID_SYNC_BEGIN,
                    MT10GHealth.syncBegin(0));
        }
        scheduleHistorySync(HISTORY_SYNC_INTERVAL_MS);
    }

    private void failInitialization(final String message) {
        LOG.error(message);
        GB.toast(getContext(), message, Toast.LENGTH_LONG, GB.ERROR);
        disconnect();
    }

    private void onVersionReply(final List<byte[]> items) {
        final MT10GSettings.Version version = items.isEmpty() ? null : MT10GSettings.parseVersion(items.get(0));
        if (version == null) {
            return;
        }
        final GBDeviceEventVersionInfo event = new GBDeviceEventVersionInfo();
        event.fwVersion = version.mainCode;
        event.hwVersion = version.model;
        handleGBDeviceEvent(event);
    }

    // ---- settings -------------------------------------------------------------------------------

    @Override
    public void onSendConfiguration(final String config) {
        switch (config) {
            case DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_NOAUTO:
            case DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_NOAUTO_START:
            case DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_NOAUTO_END: {
                final Prefs prefs = getDevicePrefs();
                final boolean on = DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_SCHEDULED.equals(
                        prefs.getString(DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_NOAUTO,
                                DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_OFF));
                final LocalTime start = prefs.getLocalTime(DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_NOAUTO_START, "22:00");
                final LocalTime end = prefs.getLocalTime(DeviceSettingsPreferenceConst.PREF_DO_NOT_DISTURB_NOAUTO_END, "06:00");
                sendToWatch("mt10g do not disturb", MT10GCommands.CLASS_SETTINGS, MT10GCommands.ID_BLOCK_MODE,
                        MT10GSettings.blockMode(on, start.getHour(), start.getMinute(), end.getHour(), end.getMinute()));
                break;
            }
            case MT10GConstants.PREF_WATCH_LOOK:
            case MT10GConstants.PREF_FACE_OVERLAY:
            case MT10GConstants.PREF_FACE_BATTERY:
                // the picture Aurora last sent is kept, so a new look or the overlay switch applies right away
                refreshFace(true);
                break;
            case MT10GConstants.PREF_WIFI_SEND:
                sendWifiPassword();
                break;
            case MT10GConstants.PREF_WORKOUT_TOGGLE:
                toggleWorkout();
                break;
            case MT10GConstants.PREF_PROBE_BANDFS:
                startProbe(PROBE_FS);
                break;
            case MT10GConstants.PREF_PROBE_FACTORY:
                startProbe(PROBE_FACTORY);
                break;
            case MT10GConstants.PREF_PROBE_TEST:
                startProbe(PROBE_TEST);
                break;
            default:
                super.onSendConfiguration(config);
        }
    }

    private void onBatteryReply(final List<byte[]> items) {
        if (items.isEmpty()) {
            return;
        }
        final byte[] item = items.get(0);
        final int level = item[item.length - 1] & 0xFF; // last byte is the percentage; the others are not understood yet
        if (level > 100) {
            return;
        }
        watchBattery = level;
        final GBDeviceEventBatteryInfo event = new GBDeviceEventBatteryInfo();
        event.level = level;
        event.state = BatteryState.BATTERY_NORMAL;
        handleGBDeviceEvent(event);
        refreshFace(false); // the face shows this level; refreshFace itself waits until it moved enough
    }

    // ---- weather --------------------------------------------------------------------------------

    /** Writes the answer for one weather screen request (same class and id), or an error when there is no data. */
    private void sendWeather(final TransactionBuilder builder, final int id) {
        final WeatherSpec spec = Weather.getWeatherSpec();
        final TimeZone tz = TimeZone.getDefault();
        final int cls = MT10GCommands.CLASS_WEATHER;
        if (spec == null) {
            send(builder, cls, MT10GCommands.ID_WEATHER_ERROR, MT10GWeather.error(WEATHER_ERROR_NO_DATA));
            return;
        }
        switch (id) {
            case MT10GCommands.ID_WEATHER_LOCATION:
                send(builder, cls, id, MT10GWeather.location(spec.getLocation() == null ? "" : spec.getLocation()));
                break;
            case MT10GCommands.ID_WEATHER_LOCATION_KEY:
                send(builder, cls, id, MT10GWeather.locationKey("0"));
                break;
            case MT10GCommands.ID_WEATHER_CURRENT:
                send(builder, cls, id, MT10GWeather.current(MT10GWeatherMapper.current(spec), tz));
                break;
            case MT10GCommands.ID_WEATHER_HOURLY: {
                final List<MT10GWeather.Hour> hours = MT10GWeatherMapper.hours(spec);
                if (hours.isEmpty()) {
                    send(builder, cls, MT10GCommands.ID_WEATHER_ERROR, MT10GWeather.error(WEATHER_ERROR_NO_DATA));
                } else {
                    send(builder, cls, id, MT10GWeather.hours(hours, tz));
                }
                break;
            }
            case MT10GCommands.ID_WEATHER_DAILY:
                send(builder, cls, id, MT10GWeather.days(MT10GWeatherMapper.days(spec), tz));
                break;
            case MT10GCommands.ID_WEATHER_INFO:
                send(builder, cls, id, MT10GWeather.info(MT10GWeatherMapper.current(spec), MT10GWeatherMapper.days(spec), tz));
                break;
            default:
                LOG.debug("Ignoring weather request {}", id);
        }
    }

    @Override
    public void onSendWeather() {
        if (Weather.getWeatherSpec() == null) {
            return;
        }
        try {
            final TransactionBuilder builder = performInitialized("mt10g weather");
            sendWeather(builder, MT10GCommands.ID_WEATHER_LOCATION);
            sendWeather(builder, MT10GCommands.ID_WEATHER_LOCATION_KEY);
            sendWeather(builder, MT10GCommands.ID_WEATHER_INFO);
            builder.queue();
        } catch (final IOException e) {
            LOG.warn("Unable to send the weather to the MT10G", e);
        }
        refreshFace(false); // the temperature painted on the face follows the weather
    }

    // ---- watch face background ------------------------------------------------------------------

    private static boolean isWallpaperCommand(final int id) {
        return id == MT10GCommands.ID_WATCH_FACE_DATA || id == MT10GCommands.ID_WALLPAPER_DATA
                || id == MT10GCommands.ID_WALLPAPER_END;
    }

    @Override
    public void onInstall(@NonNull final InstallSession session) {
        final List<InstallItem> items = session.getItems();
        synchronized (this) {
            if (items.size() != 1 || !(items.get(0) instanceof MT10GWallpaperInstallItem) || wallpaper != null) {
                final String reason = getContext().getString(R.string.fwapp_install_device_not_supported);
                for (final InstallItem item : items) {
                    session.failed(item, reason);
                }
                return;
            }
            final MT10GWallpaperInstallItem item = (MT10GWallpaperInstallItem) items.get(0);
            try {
                final int[] look = currentLook();
                final byte[] base = item.getJpeg();
                saveFaceBase(base); // kept so the date and weather can be painted on it again later
                byte[] jpeg = base;
                MT10GFaceOverlay.Info info = null;
                final MT10GFaceOverlay.Layout layout = MT10GFaceOverlay.layoutFor(look[0], look[1]);
                if (faceOverlayEnabled() && layout != MT10GFaceOverlay.Layout.NONE) {
                    final MT10GFaceOverlay.Info wanted = currentFaceInfo(System.currentTimeMillis());
                    final byte[] painted = MT10GFaceComposer.compose(base, wanted, layout);
                    if (painted != null) {
                        jpeg = painted;
                        info = wanted;
                        saveFaceDebugCopy(painted);
                    }
                }
                wallpaper = new MT10GWallpaperTransfer(jpeg, look[0], look[1]);
                wallpaperInfo = info;
                wallpaperLook = lookKey(look);
            } catch (final IllegalArgumentException e) {
                session.failed(item, e.getMessage());
                return;
            }
            wallpaperSession = session;
            wallpaperItem = item;
        }
        getDevice().setBusyTask(R.string.uploading, getContext());
        getDevice().sendDeviceUpdateIntent(getContext());
        try {
            final TransactionBuilder builder = performInitialized("mt10g wallpaper");
            synchronized (this) {
                sendWallpaperCommands(builder, wallpaper.begin());
            }
            builder.queue();
            armWallpaperTimeout();
        } catch (final IOException e) {
            LOG.warn("Unable to send the watch face background to the MT10G", e);
            failWallpaper("Could not talk to the watch");
        }
    }

    /** Writes the commands; the acknowledgement of the last one (data or end) is the one that is waited for. */
    private void sendWallpaperCommands(final TransactionBuilder builder, final List<MT10GWallpaperTransfer.Command> commands) {
        for (final MT10GWallpaperTransfer.Command command : commands) {
            send(builder, MT10GCommands.CLASS_SETTINGS, command.id, command.payload);
            if (command.id != MT10GCommands.ID_WATCH_FACE_DATA) {
                wallpaperAwaitedSeq = sequence;
            }
        }
    }

    private synchronized void onWallpaperAck(final MT10GFrame.Parsed frame) {
        if (wallpaper == null) {
            return;
        }
        if (frame.error) {
            LOG.warn("MT10G rejected wallpaper command {} (seq {})", frame.id, frame.seq);
            failWallpaper("The watch refused the picture");
            return;
        }
        if (frame.seq != wallpaperAwaitedSeq) {
            return; // the acknowledgement of the start command
        }
        handler.removeCallbacks(wallpaperTimeout);
        if (frame.id == MT10GCommands.ID_WALLPAPER_END) {
            wallpaper.onEndAcknowledged();
            finishWallpaper();
            return;
        }
        if (frame.id != MT10GCommands.ID_WALLPAPER_DATA) {
            return;
        }
        final List<MT10GWallpaperTransfer.Command> next = wallpaper.onChunkAcknowledged();
        if (wallpaperSession != null) {
            wallpaperSession.progress(wallpaperItem, wallpaper.percent());
        }
        if (next.isEmpty()) {
            return;
        }
        final TransactionBuilder builder = createTransactionBuilder("mt10g wallpaper");
        sendWallpaperCommands(builder, next);
        builder.queue();
        armWallpaperTimeout();
    }

    private void armWallpaperTimeout() {
        handler.removeCallbacks(wallpaperTimeout);
        handler.postDelayed(wallpaperTimeout, WALLPAPER_TIMEOUT_MS);
    }

    private synchronized void finishWallpaper() {
        if (wallpaper == null || !wallpaper.isFinished()) {
            return;
        }
        LOG.info("MT10G background picture sent");
        rememberSentFace(wallpaperInfo, wallpaperLook);
        if (wallpaperSession != null) {
            wallpaperSession.installed(wallpaperItem);
        }
        endWallpaper();
    }

    private synchronized void failWallpaper(final String reason) {
        if (wallpaper == null) {
            return;
        }
        LOG.warn("MT10G watch face background failed: {}", reason);
        if (wallpaperSession != null) {
            wallpaperSession.failed(wallpaperItem, reason);
        }
        endWallpaper();
    }

    private void endWallpaper() {
        handler.removeCallbacks(wallpaperTimeout);
        final boolean userTransfer = wallpaperSession != null;
        wallpaper = null;
        wallpaperSession = null;
        wallpaperItem = null;
        wallpaperInfo = null;
        wallpaperLook = null;
        if (userTransfer && getDevice().isBusy()) {
            getDevice().unsetBusyTask();
            getDevice().sendDeviceUpdateIntent(getContext());
        }
    }

    // ---- date and weather painted on the background picture -----------------------------------------

    private static final String FACE_BASE_NAME = "mt10g-face-base.jpg";
    /** The last picture Aurora composed, kept to see what was sent (private to the app). */
    private static final String FACE_LAST_NAME = "mt10g-face-last.jpg";
    /** After an attempt, wait this long before the periodic check tries again. */
    private static final long FACE_RETRY_MS = 10L * 60 * 1000;

    private int[] currentLook() {
        return MT10GSettings.look(getDevicePrefs().getString(MT10GConstants.PREF_WATCH_LOOK, MT10GSettings.DEFAULT_LOOK));
    }

    private boolean faceOverlayEnabled() {
        return getDevicePrefs().getBoolean(MT10GConstants.PREF_FACE_OVERLAY, MT10GConstants.DEFAULT_FACE_OVERLAY);
    }

    private File faceFile(final String name) {
        return new File(getContext().getFilesDir(), name);
    }

    private void saveFaceBase(final byte[] jpeg) {
        writeFile(faceFile(FACE_BASE_NAME), jpeg);
    }

    private void saveFaceDebugCopy(final byte[] jpeg) {
        writeFile(faceFile(FACE_LAST_NAME), jpeg);
    }

    private void writeFile(final File file, final byte[] bytes) {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
        } catch (final IOException e) {
            LOG.warn("Could not save {}", file.getName(), e);
        }
    }

    /** The picture last installed from Aurora, before anything was painted on it; null if there is none. */
    @Nullable
    private byte[] loadFaceBase() {
        final File file = faceFile(FACE_BASE_NAME);
        if (!file.isFile() || file.length() <= 0 || file.length() > MT10GWallpaperTransfer.MAX_BYTES) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            final byte[] bytes = new byte[(int) file.length()];
            in.readFully(bytes);
            return bytes;
        } catch (final IOException e) {
            LOG.warn("Could not read the saved watch face picture", e);
            return null;
        }
    }

    /** What the picture should show right now: today's date and, if the phone has recent weather, the temperature. */
    private MT10GFaceOverlay.Info currentFaceInfo(final long nowMillis) {
        final String date = MT10GFaceOverlay.dateLine(nowMillis, TimeZone.getDefault(), Locale.getDefault());
        final String choice = getDevicePrefs().getString(MT10GConstants.PREF_FACE_BATTERY, MT10GConstants.DEFAULT_FACE_BATTERY);
        final MT10GFaceOverlay.BatterySource source = MT10GConstants.FACE_BATTERY_PHONE.equals(choice)
                ? MT10GFaceOverlay.BatterySource.PHONE : MT10GFaceOverlay.BatterySource.WATCH;
        final int battery;
        if (!MT10GConstants.FACE_BATTERY_WATCH.equals(choice) && !MT10GConstants.FACE_BATTERY_PHONE.equals(choice)) {
            battery = -1; // "off", or anything unknown
        } else {
            battery = source == MT10GFaceOverlay.BatterySource.PHONE ? phoneBattery() : watchBattery;
        }
        final WeatherSpec spec = Weather.getWeatherSpec();
        if (spec == null || !MT10GFaceOverlay.isFresh(spec.getTimestamp(), nowMillis)) {
            return MT10GFaceOverlay.info(date, 0f, 0, battery, source);
        }
        return MT10GFaceOverlay.info(date, spec.getCurrentTemp(), spec.getCurrentConditionCode(), battery, source);
    }

    /** The phone's charge in percent, or -1 when Android does not say. */
    private int phoneBattery() {
        final Intent status = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (status == null) {
            return -1;
        }
        final int level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        final int scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        return level < 0 || scale <= 0 ? -1 : Math.round(level * 100f / scale);
    }

    /**
     * Sends the saved picture again when the date or weather painted on it is out of date. {@code force}
     * (the look or the overlay switch changed) sends it at once, with or without the overlay as now set.
     */
    private void refreshFace(final boolean force) {
        synchronized (this) {
            if (wallpaper != null || probe.isActive()) {
                return; // a transfer or a probe is running; the periodic check comes back later
            }
        }
        if (!getDevice().isInitialized()) {
            return;
        }
        final long now = System.currentTimeMillis();
        if (!force && now - faceAttemptMillis < FACE_RETRY_MS && faceAttemptMillis <= now) {
            return;
        }
        final byte[] base = loadFaceBase();
        if (base == null) {
            return; // no picture was sent from Aurora yet
        }
        final int[] look = currentLook();
        final MT10GFaceOverlay.Layout layout = MT10GFaceOverlay.layoutFor(look[0], look[1]);
        final SharedPreferences saved = getDevicePrefs().getPreferences();
        // a look picked while the watch was away (or before Aurora remembered it) was never sent: send it now
        final boolean send = force || !lookKey(look).equals(saved.getString(MT10GConstants.PREF_FACE_LAST_LOOK, null));
        if (!faceOverlayEnabled() || layout == MT10GFaceOverlay.Layout.NONE) {
            if (send) {
                // the overlay was switched off, or this face draws its own date and sub-dials: plain picture
                startFaceTransfer(base, null);
            }
            return;
        }
        final MT10GFaceOverlay.Info info = currentFaceInfo(now);
        final MT10GFaceOverlay.Info previous = send ? null
                : MT10GFaceOverlay.Info.parse(saved.getString(MT10GConstants.PREF_FACE_LAST_INFO, null));
        if (!MT10GFaceOverlay.shouldRefresh(previous, saved.getLong(MT10GConstants.PREF_FACE_LAST_SENT, 0L), info, now)) {
            return;
        }
        final byte[] painted = MT10GFaceComposer.compose(base, info, layout);
        if (painted == null) {
            return;
        }
        saveFaceDebugCopy(painted);
        startFaceTransfer(painted, info);
    }

    /** Starts a transfer nobody is watching: no install screen, no busy indicator. */
    private void startFaceTransfer(final byte[] jpeg, @Nullable final MT10GFaceOverlay.Info info) {
        synchronized (this) {
            if (wallpaper != null) {
                return;
            }
            final int[] look = currentLook();
            try {
                wallpaper = new MT10GWallpaperTransfer(jpeg, look[0], look[1]);
            } catch (final IllegalArgumentException e) {
                LOG.warn("The watch face picture cannot be sent: {}", e.getMessage());
                return;
            }
            wallpaperInfo = info;
            wallpaperLook = lookKey(look);
            wallpaperSession = null;
            wallpaperItem = null;
            faceAttemptMillis = System.currentTimeMillis();
        }
        LOG.info("MT10G refreshing the watch face picture: {}", info == null ? "plain picture" : info);
        try {
            final TransactionBuilder builder = performInitialized("mt10g face refresh");
            synchronized (this) {
                if (wallpaper == null) {
                    return;
                }
                sendWallpaperCommands(builder, wallpaper.begin());
            }
            builder.queue();
            armWallpaperTimeout();
        } catch (final IOException e) {
            LOG.warn("Unable to refresh the watch face picture", e);
            failWallpaper("Could not talk to the watch");
        }
    }

    private static String lookKey(final int[] look) {
        return look[0] + ":" + look[1];
    }

    /** Keeps what the watch now shows, so only a change is sent next time. */
    private void rememberSentFace(@Nullable final MT10GFaceOverlay.Info info, @Nullable final String look) {
        final SharedPreferences.Editor editor = getDevicePrefs().getPreferences().edit();
        if (look != null) {
            editor.putString(MT10GConstants.PREF_FACE_LAST_LOOK, look);
        }
        if (info == null) {
            editor.remove(MT10GConstants.PREF_FACE_LAST_INFO).remove(MT10GConstants.PREF_FACE_LAST_SENT);
        } else {
            editor.putString(MT10GConstants.PREF_FACE_LAST_INFO, info.serialize())
                    .putLong(MT10GConstants.PREF_FACE_LAST_SENT, System.currentTimeMillis());
        }
        editor.apply();
    }

    // ---- phone to watch -------------------------------------------------------------------------

    @Override
    public void onSetTime() {
        try {
            final TransactionBuilder builder = performInitialized("mt10g set time");
            sendTime(builder);
            builder.queue();
        } catch (final IOException e) {
            LOG.warn("Unable to set time on the MT10G", e);
        }
    }

    @Override
    public void onNotification(final NotificationSpec notificationSpec) {
        final Prefs prefs = getDevicePrefs();
        if (!MT10GNotifications.shouldForward(notificationSpec.getType(),
                prefs.getBoolean(MT10GConstants.PREF_NOTIFY_WHATSAPP, MT10GNotifications.DEFAULT_WHATSAPP),
                prefs.getBoolean(MT10GConstants.PREF_NOTIFY_SMS, MT10GNotifications.DEFAULT_SMS))) {
            LOG.debug("Not sending a {} notification to the MT10G (switched off in the device settings)",
                    notificationSpec.getType());
            return;
        }
        final String title = firstNonEmpty(notificationSpec.getTitle(), notificationSpec.getSender(),
                notificationSpec.getSourceName());
        final String text = firstNonEmpty(notificationSpec.getBody(), notificationSpec.getSubject());
        try {
            final Calendar now = Calendar.getInstance();
            final TransactionBuilder builder = performInitialized("mt10g notification");
            send(builder, MT10GCommands.CLASS_NOTIFICATION, MT10GCommands.ID_NOTIFICATION_POST,
                    MT10GPayloads.notification(MT10GConstants.NOTIFICATION_TYPE_SMS,
                            now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH),
                            now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), now.get(Calendar.SECOND),
                            title, text));
            builder.queue();
        } catch (final IOException e) {
            LOG.warn("Unable to send the notification to the MT10G", e);
        }
    }

    private static String firstNonEmpty(@Nullable final String... values) {
        for (final String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return "";
    }
}
