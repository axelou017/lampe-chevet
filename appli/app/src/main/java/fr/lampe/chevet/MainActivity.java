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
        charger();
        setContentView(web);
        if (!lien.autorise()) requestPermissions(Lien.permissions(), 1);
    }

    @Override protected void onResume() { super.onResume(); Ecoute.relancer(this); lien.ecouteur = this::rafraichir; lien.demarrer(); Oreille.surClaquement = () -> js("window.claquementRecu&&claquementRecu()"); Oreille.surSon = (n, force) -> js("window.sonRecu&&sonRecu(" + Arrays.toString(n) + "," + force + ")"); demanderMicro(); Oreille.appliquer(this); Maj.visible = true; Maj.confirmer(this); Maj.echec = () -> js("majEtat('echec')"); chercherMaj(); rafraichir(); }
    @Override protected void onPause() { lien.ecouteur = null; Oreille.surClaquement = null; Oreille.surSon = null; Maj.visible = false; super.onPause(); }
    @Override protected void onDestroy() { Maj.echec = null; web.destroy(); super.onDestroy(); }
    @Override public void onRequestPermissionsResult(int q, String[] p, int[] r) {
        if (q == 3) { installerApk(); return; }
        if (q == 2) {
            if (!Oreille.micro(this)) prefs().edit().putBoolean("claque", false).putBoolean("son", false).apply();
            Oreille.appliquer(this);
        } else if (lien.autorise() && lien.statut.equals("aucune")) chercher();
        rafraichir();
    }
    private SharedPreferences prefs() { return getSharedPreferences("lampe", MODE_PRIVATE); }

    /** La réaction au son est active d'office : l'autorisation est demandée une fois, après celle du Bluetooth. */
    private void demanderMicro() {
        if (!lien.autorise() || Oreille.micro(this) || !prefs().getBoolean("son", true) || prefs().getBoolean("sonDemande", false)) return;
        prefs().edit().putBoolean("sonDemande", true).apply();
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, 2);
    }

    private void reglerEcoute(String nom, boolean on) {
        runOnUiThread(() -> {
            prefs().edit().putBoolean(nom, on).apply();
            if (on && !Oreille.micro(this)) requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, 2);
            else Oreille.appliquer(this);
        });
    }

    private void progres(int p) { js("majProgres(" + p + ")"); }
    private void installerApk() {
        new Thread(() -> { try { Maj.installer(this, this::progres); } catch (Exception e) { js("majEtat('echec')"); } }).start();
    }

    private void charger() {
        if (isDestroyed()) return;
        String page = Maj.page(this);
        if (page == null) web.loadUrl("file:///android_asset/index.html");
        else web.loadDataWithBaseURL("file:///android_asset/", page, "text/html", "utf-8", null);
    }

    private void js(String code) { runOnUiThread(() -> { if (!isDestroyed()) web.evaluateJavascript(code, null); }); }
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
        @JavascriptInterface public boolean acces() { return Ecoute.acces(MainActivity.this); }
        @JavascriptInterface public String derniereNotif() { return Ecoute.derniere; }
        @JavascriptInterface public String lampes() { return lien.lampes(); }
        @JavascriptInterface public void choisir(String adresse) { runOnUiThread(() -> lien.choisir(adresse)); }
        @JavascriptInterface public void connecter() { runOnUiThread(MainActivity.this::chercher); }
        @JavascriptInterface public void ouvrirAcces() { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
        @JavascriptInterface public String lire() { return getSharedPreferences("lampe", MODE_PRIVATE).getString("reglages", "{}"); }
        @JavascriptInterface public void ecrire(String json) { getSharedPreferences("lampe", MODE_PRIVATE).edit().putString("reglages", json).apply(); }

        @JavascriptInterface public boolean enAttente() { return lien.enAttente(); }
        @JavascriptInterface public String version() {
            return Maj.version(MainActivity.this);
        }
        @JavascriptInterface public void pret() { Maj.pagePrete(MainActivity.this); }
        @JavascriptInterface public void installerMaj(String nom) {
            if (Maj.ecran) {
                new Thread(() -> {
                    try { Maj.changerEcran(MainActivity.this, nom, MainActivity.this::progres); runOnUiThread(MainActivity.this::charger); }
                    catch (Exception e) { js("majEtat('echec')"); }
                }).start();
                return;
            }
            if (!getPackageManager().canRequestPackageInstalls()) {
                js("majEtat('')");
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + getPackageName())));
                return;
            }
            // La notification qui rouvre l'appli a besoin de cette autorisation. Refusée, l'installation a lieu quand même.
            if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3));
            else installerApk();
        }

        @JavascriptInterface public boolean claque() { return getSharedPreferences("lampe", MODE_PRIVATE).getBoolean("claque", false); }
        @JavascriptInterface public int sens() { return getSharedPreferences("lampe", MODE_PRIVATE).getInt("sens", 1); }
        @JavascriptInterface public void reglerSens(int s) { getSharedPreferences("lampe", MODE_PRIVATE).edit().putInt("sens", Math.max(0, Math.min(2, s))).apply(); }
        @JavascriptInterface public void activerClaque(boolean on) {
            reglerEcoute("claque", on);
        }
        @JavascriptInterface public String son() {
            return "{\"on\":" + prefs().getBoolean("son", true) + ",\"force\":" + prefs().getInt("sonForce", 50) + ",\"sep\":" + prefs().getBoolean("sonSep", false) + "}";
        }
        @JavascriptInterface public void activerSon(boolean on) { reglerEcoute("son", on); }
        @JavascriptInterface public void reglerSon(int force, boolean sep) {
            prefs().edit().putInt("sonForce", Math.max(1, Math.min(100, force))).putBoolean("sonSep", sep).apply();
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
