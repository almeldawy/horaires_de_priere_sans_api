package io.github.almeldawy.prieres;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Joue l'adhân (fichier de l'application) avec une notification « Arrêter ». */
public class AdhanService extends Service {

    static final String ACTION_PLAY = "io.github.almeldawy.prieres.PLAY";
    static final String ACTION_STOP = "io.github.almeldawy.prieres.STOP";
    private static final String CHANNEL = "adhan";
    private static final int NOTIF_ID = 7;

    private MediaPlayer player;
    private PowerManager.WakeLock wakeLock;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopEverything();
            return START_NOT_STICKY;
        }
        String fr = intent.getStringExtra("fr");
        String ar = intent.getStringExtra("ar");
        String lieu = intent.getStringExtra("lieu");
        int volume = intent.getIntExtra("volume", AdhanScheduler.volume(this));
        boolean test = intent.getBooleanExtra("test", false);
        String key = intent.getStringExtra("key");

        String title = test ? "Test de l'adhân"
                : "Adhân — " + (fr == null ? "Prière" : fr) + (ar == null || ar.isEmpty() ? "" : " (" + ar + ")");
        String text = test ? "Appuyez sur « Arrêter » pour couper le son."
                : "C'est l'heure de la prière" + (lieu == null || lieu.isEmpty() ? "." : " à " + lieu + ".");
        Notification n = buildNotification(title, text);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIF_ID, n);
        }
        play(volume, AdhanSounds.forPrayer(this, key));
        return START_NOT_STICKY;
    }

    private void play(int volume, java.io.File custom) {
        releasePlayer();
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "prieres:adhan");
                wakeLock.acquire(15 * 60 * 1000L);
            }
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            if (custom != null) {
                // Son choisi dans Réglages ; s'il est illisible, on revient à l'adhân par défaut
                try {
                    player = new MediaPlayer();
                    player.setAudioAttributes(attrs);
                    player.setDataSource(custom.getAbsolutePath());
                    player.prepare();
                } catch (Exception e) {
                    if (player != null) player.release();
                    player = null;
                }
            }
            if (player == null) {
                player = MediaPlayer.create(this, R.raw.adhan, attrs,
                        android.media.AudioManager.AUDIO_SESSION_ID_GENERATE);
            }
            if (player == null) {
                stopEverything();
                return;
            }
            float v = Math.max(0f, Math.min(1f, volume / 100f));
            player.setVolume(v, v);
            player.setOnCompletionListener(mp -> stopEverything());
            player.start();
        } catch (Exception e) {
            stopEverything();
        }
    }

    private Notification buildNotification(String title, String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Appel à la prière", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Adhân à l'heure de chaque prière");
            ch.setSound(null, null); // le son est joué par l'application
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, AdhanService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setDeleteIntent(stop)
                .setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Arrêter", stop).build());
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH);
        return b.build();
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) { }
            player.release();
            player = null;
        }
    }

    private void stopEverything() {
        releasePlayer();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        releasePlayer();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
