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
 * Programme la prochaine notification (entrée d'une prière ou rappel).
 * Les horaires viennent de la page (calculs du site) : l'application ne calcule rien.
 */
public final class NotifScheduler {

    static final String PREFS = "notifications";
    static final String KEY_PLAN = "plan";
    private static final int REQUEST = 4343;

    private NotifScheduler() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static void savePlan(Context c, String json) {
        prefs(c).edit().putString(KEY_PLAN, json).apply();
        scheduleNext(c);
    }

    static boolean withSound(Context c) {
        try {
            return new JSONObject(prefs(c).getString(KEY_PLAN, "{}")).optBoolean("sound", true);
        } catch (Exception e) {
            return true;
        }
    }

    static void scheduleNext(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        try {
            JSONObject plan = new JSONObject(prefs(c).getString(KEY_PLAN, "{}"));
            JSONArray events = plan.optJSONArray("events");
            if (plan.optBoolean("enabled", false) && events != null) {
                long now = System.currentTimeMillis();
                for (int i = 0; i < events.length(); i++) {
                    JSONObject e = events.getJSONObject(i);
                    long at = e.optLong("at", 0);
                    if (at > now + 1000) {
                        Intent intent = new Intent(c, NotifReceiver.class)
                                .setAction(NotifReceiver.ACTION_NOTIF)
                                .putExtra("title", e.optString("title", "Prière"))
                                .putExtra("text", e.optString("text", ""))
                                .putExtra("at", at);
                        PendingIntent pi = PendingIntent.getBroadcast(c, REQUEST, intent,
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
                        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                        return;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        Intent intent = new Intent(c, NotifReceiver.class).setAction(NotifReceiver.ACTION_NOTIF);
        PendingIntent old = PendingIntent.getBroadcast(c, REQUEST, intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (old != null) {
            am.cancel(old);
            old.cancel();
        }
    }
}
