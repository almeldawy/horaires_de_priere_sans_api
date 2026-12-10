package io.github.almeldawy.prieres;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;

/** Affiche la notification d'entrée de prière ou de rappel, puis programme la suivante. */
public class NotifReceiver extends BroadcastReceiver {

    static final String ACTION_NOTIF = "io.github.almeldawy.prieres.NOTIF";
    private static final String CH_SOUND = "prieres_son";
    private static final String CH_SILENT = "prieres_silence";
    private static final long LATE_TOLERANCE_MS = 5 * 60 * 1000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_NOTIF.equals(intent.getAction())) {
            long at = intent.getLongExtra("at", 0);
            if (at == 0 || System.currentTimeMillis() - at < LATE_TOLERANCE_MS) {
                show(context, intent.getStringExtra("title"), intent.getStringExtra("text"),
                        NotifScheduler.withSound(context), (int) ((at / 60000L) % 100000));
            }
        }
        NotifScheduler.scheduleNext(context);
    }

    static void show(Context c, String title, String text, boolean sound, int id) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        String channel = sound ? CH_SOUND : CH_SILENT;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(channel) == null) {
            NotificationChannel ch;
            if (sound) {
                ch = new NotificationChannel(CH_SOUND, "Prières (avec son)", NotificationManager.IMPORTANCE_HIGH);
                ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                        new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
            } else {
                ch = new NotificationChannel(CH_SILENT, "Prières (silencieux)", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setSound(null, null);
            }
            ch.setDescription("Entrée des prières et rappels");
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(c, 2,
                new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, channel)
                : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title == null ? "Prière" : title)
                .setContentText(text == null ? "" : text)
                .setStyle(new Notification.BigTextStyle().bigText(text == null ? "" : text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER);
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(sound ? Notification.PRIORITY_HIGH : Notification.PRIORITY_DEFAULT);
            if (sound) b.setDefaults(Notification.DEFAULT_SOUND);
        }
        try {
            nm.notify(id, b.build());
        } catch (SecurityException ignored) {
            // autorisation des notifications refusée
        }
    }
}
