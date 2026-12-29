package fr.lampe.chevet;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.*;
import java.io.ByteArrayOutputStream;
import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
    private WebView web;
    private Lien lien;

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        lien = Lien.de(this);
        web = new WebView(this);
        web.setBackgroundColor(0xFF0A0A0A);
        web.getSettings().setJavaScriptEnabled(true);
        web.addJavascriptInterface(new Pont(), "Pont");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
        if (!lien.autorise()) requestPermissions(Lien.permissions(), 1);
    }

    @Override protected void onResume() { super.onResume(); lien.ecouteur = this::rafraichir; lien.demarrer(); Oreille.surClaquement = () -> js("window.claquementRecu&&claquementRecu()"); if (Oreille.active == null) Oreille.appliquer(this); Maj.echec = () -> js("majEtat('echec')"); chercherMaj(); rafraichir(); }
    @Override protected void onPause() { lien.ecouteur = null; Oreille.surClaquement = null; super.onPause(); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }
    @Override public void onRequestPermissionsResult(int q, String[] p, int[] r) {
        if (q == 2) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) reglerClaque(false);
            Oreille.appliquer(this);
        } else if (lien.autorise() && lien.statut.equals("aucune")) chercher();
        rafraichir();
    }
    private void reglerClaque(boolean on) { getSharedPreferences("lampe", MODE_PRIVATE).edit().putBoolean("claque", on).apply(); }

    private void js(String code) { runOnUiThread(() -> web.evaluateJavascript(code, null)); }
    private void rafraichir() { js("window.majLien&&majLien()"); }

    private long majVue;
    private void chercherMaj() {
        if (majVue != 0 && android.os.SystemClock.elapsedRealtime() - majVue < 3600_000) return;
        majVue = android.os.SystemClock.elapsedRealtime();
        new Thread(() -> { String nom = Maj.chercher(this); if (nom != null) js("majDispo(" + JSONObject.quote(nom) + ")"); }).start();
    }

    private void chercher() {
        if (!lien.autorise()) { requestPermissions(Lien.permissions(), 1); return; }
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt != null && !bt.isEnabled()) startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        else lien.chercher();
    }

    private boolean accesNotif() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName() + "/");
    }

    private String icone(Drawable d) {
        Bitmap b = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, 72, 72);
        d.draw(new Canvas(b));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, o);
        return "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
    }

    /** Fonctions appelées par la page, hors du fil principal. */
    private class Pont {
        @JavascriptInterface public void envoyer(String json) { lien.envoyer(json); }
        @JavascriptInterface public String etat() { return lien.etat; }
        @JavascriptInterface public String statut() { return lien.statut; }
        @JavascriptInterface public boolean acces() { return accesNotif(); }
        @JavascriptInterface public void connecter() { runOnUiThread(MainActivity.this::chercher); }
        @JavascriptInterface public void ouvrirAcces() { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
        @JavascriptInterface public String lire() { return getSharedPreferences("lampe", MODE_PRIVATE).getString("reglages", "{}"); }
        @JavascriptInterface public void ecrire(String json) { getSharedPreferences("lampe", MODE_PRIVATE).edit().putString("reglages", json).apply(); }

        @JavascriptInterface public boolean enAttente() { return lien.enAttente(); }
        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
            catch (PackageManager.NameNotFoundException e) { throw new IllegalStateException(e); }
        }
        @JavascriptInterface public void installerMaj() {
            if (!getPackageManager().canRequestPackageInstalls()) {
                js("majEtat('')");
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + getPackageName())));
                return;
            }
            new Thread(() -> { try { Maj.installer(MainActivity.this); } catch (Exception e) { js("majEtat('echec')"); } }).start();
        }

        @JavascriptInterface public boolean claque() { return getSharedPreferences("lampe", MODE_PRIVATE).getBoolean("claque", false); }
        @JavascriptInterface public int sens() { return getSharedPreferences("lampe", MODE_PRIVATE).getInt("sens", 1); }
        @JavascriptInterface public void reglerSens(int s) { getSharedPreferences("lampe", MODE_PRIVATE).edit().putInt("sens", Math.max(0, Math.min(2, s))).apply(); }
        @JavascriptInterface public void activerClaque(boolean on) {
            runOnUiThread(() -> {
                reglerClaque(on);
                if (on && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, 2);
                else Oreille.appliquer(MainActivity.this);
            });
        }

        @JavascriptInterface public void chargerApplis() {
            new Thread(() -> {
                PackageManager pm = getPackageManager();
                Map<String, JSONObject> vues = new TreeMap<>();
                for (ResolveInfo i : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                    String id = i.activityInfo.packageName;
                    if (id.equals(getPackageName())) continue;
                    try { vues.put(id, new JSONObject().put("id", id).put("nom", i.loadLabel(pm).toString()).put("icone", icone(i.loadIcon(pm)))); }
                    catch (JSONException e) { throw new IllegalStateException(e); }
                }
                js("majApplis(" + new JSONArray(vues.values()) + ")");
            }).start();
        }
    }
}
