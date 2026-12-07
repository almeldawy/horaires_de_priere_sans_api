package io.github.almeldawy.prieres;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Programme l'adhân suivant avec une alarme du téléphone.
 * Les horaires viennent de la page (calculs du site, inchangés) : l'application ne calcule rien.
 * Une seule alarme est posée à la fois ; à chaque adhân, la suivante est programmée.
 */
public final class AdhanScheduler {

    static final String PREFS = "adhan";
    static final String KEY_PLAN = "plan";
    private static final int REQUEST_ALARM = 4242;

    private AdhanScheduler() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Enregistre le programme envoyé par la page, puis pose l'alarme suivante. */
    static void savePlan(Context c, String json) {
        prefs(c).edit().putString(KEY_PLAN, json).apply();
        scheduleNext(c);
    }

    static int volume(Context c) {
        try {
            return new JSONObject(prefs(c).getString(KEY_PLAN, "{}")).optInt("volume", 80);
        } catch (Exception e) {
            return 80;
        }
    }

    /** Cherche le prochain adhân du programme et pose l'alarme (ou l'annule s'il n'y en a plus). */
    static void scheduleNext(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = null;
        try {
            JSONObject plan = new JSONObject(prefs(c).getString(KEY_PLAN, "{}"));
            if (plan.optBoolean("enabled", false)) {
                JSONArray events = plan.optJSONArray("events");
                long now = System.currentTimeMillis();
                if (events != null) {
                    for (int i = 0; i < events.length(); i++) {
                        JSONObject e = events.getJSONObject(i);
                        long at = e.optLong("at", 0);
                        if (at > now + 1000) {
                            Intent intent = new Intent(c, AdhanReceiver.class)
                                    .setAction(AdhanReceiver.ACTION_ADHAN)
                                    .putExtra("fr", e.optString("fr", "Prière"))
                                    .putExtra("ar", e.optString("ar", ""))
                                    .putExtra("key", e.optString("key", ""))
                                    .putExtra("at", at)
                                    .putExtra("lieu", plan.optString("location", ""));
                            pi = PendingIntent.getBroadcast(c, REQUEST_ALARM, intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                            setAlarm(c, am, at, pi);
                            return;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        // Rien à programmer : on annule l'alarme éventuelle
        Intent intent = new Intent(c, AdhanReceiver.class).setAction(AdhanReceiver.ACTION_ADHAN);
        PendingIntent old = PendingIntent.getBroadcast(c, REQUEST_ALARM, intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (old != null) {
            am.cancel(old);
            old.cancel();
        }
    }

    private static void setAlarm(Context c, AlarmManager am, long at, PendingIntent pi) {
        boolean exactAllowed = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        if (exactAllowed) {
            // Alarme « réveil » : la plus fiable, elle sonne même en mode économie d'énergie
            Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent show = PendingIntent.getActivity(c, 1, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), pi);
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }
}
