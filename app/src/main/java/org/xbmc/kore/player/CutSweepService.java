/*
 * Copyright 2026 Eugeniusz-Gienek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.xbmc.kore.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.xbmc.kore.R;

/** Keeps the phone at it while SponsorBlock is asked about all music videos, and shows how far it is ({@link CutSweep}) */
public final class CutSweepService extends Service implements CutSweep.Listener {
    private static final String CHANNEL = "cuts", STOP = "stop";
    private static final int ID = 79;
    private static final long LONGEST_MS = 2 * 60 * 60_000;
    @Nullable private PowerManager.WakeLock awake;

    /** From a screen. If Android doesn't want it, it goes on as long as the app is there */
    static void start(Context context) {
        try {
            ContextCompat.startForegroundService(context, new Intent(context, CutSweepService.class));
        } catch (RuntimeException e) {
            Log.w("CutSweepService", e);
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int id) {
        if (intent != null && STOP.equals(intent.getAction())) CutSweep.stop();
        try {
            Notification n = notification();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(ID, n);
        } catch (RuntimeException e) {
            Log.w("CutSweepService", e);
        }
        if (awake == null) {
            PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
            awake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kinopilot:sweep");
            awake.acquire(LONGEST_MS);
            CutSweep.listen(this);
        }
        changed();
        return START_NOT_STICKY;
    }

    @Override
    public void changed() {
        if (!CutSweep.runs()) {
            stopSelf();
            return;
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(ID, notification());
    }

    @Override
    public void onTimeout(int startId, int type) {
        // Android has had enough of it. It goes on from there the next time
        CutSweep.stop();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        CutSweep.leave(this);
        if (awake != null && awake.isHeld()) awake.release();
        awake = null;
    }

    private Notification notification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.cuts_all_title), NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, CutListActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE),
                stop = PendingIntent.getService(this, 1, new Intent(this, CutSweepService.class).setAction(STOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        int total = CutSweep.total();
        return new NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_round_content_cut_24)
                .setContentTitle(total == 0 ? getString(R.string.cuts_all_begins) : getString(R.string.cuts_all_so_far, CutSweep.done(), total))
                .setContentText(CutSweep.waits() ? getString(R.string.cuts_all_waits) : CutSweep.current()).setProgress(Math.max(1, total), CutSweep.done(), total == 0).setContentIntent(open)
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).addAction(0, getString(R.string.cuts_all_stop), stop).build();
    }
}
