package io.github.almeldawy.prieres;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Reçoit l'alarme de l'adhân, et reprogramme après un redémarrage ou un changement d'heure. */
public class AdhanReceiver extends BroadcastReceiver {

    static final String ACTION_ADHAN = "io.github.almeldawy.prieres.ADHAN";
    private static final long LATE_TOLERANCE_MS = 5 * 60 * 1000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (ACTION_ADHAN.equals(action)) {
            long at = intent.getLongExtra("at", 0);
            // Téléphone éteint au moment de la prière : on ne joue pas un adhân très en retard
            if (at == 0 || System.currentTimeMillis() - at < LATE_TOLERANCE_MS) {
                Intent play = new Intent(context, AdhanService.class)
                        .setAction(AdhanService.ACTION_PLAY)
                        .putExtras(intent);
                try {
                    if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(play);
                    else context.startService(play);
                } catch (Exception ignored) {
                }
            }
        }
        // Dans tous les cas : programmer l'adhân suivant
        AdhanScheduler.scheduleNext(context);
        // Après un redémarrage ou un changement d'heure : reprogrammer aussi les notifications
        if (!ACTION_ADHAN.equals(action)) NotifScheduler.scheduleNext(context);
    }
}
