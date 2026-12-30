package fr.lampe.chevet;

import android.app.Notification;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.service.notification.*;
import java.util.*;
import org.json.*;

/** Reçoit les notifications du téléphone. Seule la couleur part vers la lampe, jamais le contenu. */
public class Ecoute extends NotificationListenerService {
    private final Map<String, Integer> actives = new LinkedHashMap<>();
    private String appel;

    /** Vrai quand Android transmet les notifications. L'accès peut être donné sans que ce soit le cas, surtout après une mise à jour. */
    private static volatile boolean branche;
    /** Dernière notification reçue, pour l'onglet Notifs : [appli, heure, suite donnée]. */
    static volatile String derniere = "[]";

    @Override public void onListenerConnected() { branche = true; Lien.de(this).demarrer(); }
    @Override public void onListenerDisconnected() { branche = false; relancer(this); }

    static boolean acces(Context c) {
        String s = android.provider.Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(c.getPackageName() + "/");
    }

    static void relancer(Context contexte) {
        Context c = contexte.getApplicationContext();
        if (branche || !acces(c)) return;
        ComponentName moi = new ComponentName(c, Ecoute.class);
        requestRebind(moi);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (branche || !acces(c)) return;
            // Android ignore parfois la demande : éteindre puis rallumer le service l'oblige à le reprendre.
            PackageManager pm = c.getPackageManager();
            pm.setComponentEnabledSetting(moi, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
            pm.setComponentEnabledSetting(moi, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        }, 4000);
    }

    private void noter(String appli, int couleur) {
        derniere = new JSONArray().put(appli).put(System.currentTimeMillis())
                .put(couleur < 0 ? "coupee" : Lien.de(this).statut.equals("connectee") ? "envoyee" : "attente").toString();
    }

    private JSONObject reglages() {
        try { return new JSONObject(getSharedPreferences("lampe", MODE_PRIVATE).getString("reglages", "{}")); }
        catch (JSONException e) { return new JSONObject(); }
    }

    /** Couleur choisie pour cette appli, ou -1 si elle est désactivée. */
    private static int couleur(JSONObject reglages, String cle) {
        JSONObject applis = reglages.optJSONObject("applis");
        JSONObject a = applis == null ? null : applis.optJSONObject(cle);
        return a != null && a.optBoolean("on") ? a.optInt("rgb", 0xFFFFFF) : -1;
    }

    private void allumer(int rgb, boolean estAppel, boolean rappel) {
        Lien.de(this).envoyer("{\"c\":\"notif\",\"rgb\":" + rgb + ",\"appel\":" + estAppel + ",\"rappel\":" + rappel + "}");
    }

    @Override public void onNotificationPosted(StatusBarNotification s) {
        Notification n = s.getNotification();
        JSONObject r = reglages();
        if (Notification.CATEGORY_CALL.equals(n.category)) {
            boolean decroche = n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER);
            if (decroche) { if (s.getKey().equals(appel)) finAppel(r); return; }
            int c = couleur(r, "appel");
            if (s.getKey().equals(appel)) return;
            noter("appel", c);
            if (c < 0) return;
            appel = s.getKey();
            allumer(c, true, false);
            return;
        }
        if (s.isOngoing() || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        if ((n.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0 && actives.containsKey(s.getKey())) return;
        int c = couleur(r, s.getPackageName());
        noter(s.getPackageName(), c);
        if (c < 0) return;
        actives.put(s.getKey(), c);
        if (appel == null) allumer(c, false, r.optBoolean("rappel"));
    }

    @Override public void onNotificationRemoved(StatusBarNotification s) {
        if (s.getKey().equals(appel)) finAppel(reglages());
        else if (actives.remove(s.getKey()) != null && actives.isEmpty() && appel == null) fin();
    }

    private void fin() { Lien.de(this).envoyer("{\"c\":\"finnotif\"}"); }

    private void finAppel(JSONObject r) {
        appel = null;
        fin();
        if (r.optBoolean("rappel") && !actives.isEmpty()) {
            int derniere = 0;
            for (int c : actives.values()) derniere = c;
            allumer(derniere, false, true);
        }
    }
}
