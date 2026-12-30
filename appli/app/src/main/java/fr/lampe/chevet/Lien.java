package fr.lampe.chevet;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Liaison Bluetooth avec la lampe, partagée par l'écran et le service de notifications. Tout tourne sur le fil principal. */
@SuppressLint("MissingPermission")
@SuppressWarnings("deprecation")
final class Lien {
    interface Ecouteur { void change(); }

    private static final UUID SERVICE = UUID.fromString("7b1e0001-5a3c-4c8e-9d61-2f0c4a6b8e10");
    private static final UUID COMMANDE = UUID.fromString("7b1e0002-5a3c-4c8e-9d61-2f0c4a6b8e10");
    private static final UUID ETAT = UUID.fromString("7b1e0003-5a3c-4c8e-9d61-2f0c4a6b8e10");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static Lien instance;
    static Lien de(Context c) {
        if (instance == null) instance = new Lien(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final Handler fil = new Handler(Looper.getMainLooper());
    private final BluetoothAdapter bt;
    private final SharedPreferences prefs;
    private final ArrayDeque<String> attente = new ArrayDeque<>();
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic commande;
    private String enVol;  // commande en cours d'écriture
    private boolean occupe, recherche, rapide;
    private boolean choisie;  // lampe touchée dans la liste : seul cas où l'association est demandée
    private static final class Vue { String nom; boolean libre, prenable; }
    private final Map<String, Vue> vues = new LinkedHashMap<>();
    private int versionLampe;
    String statut = "aucune";  // aucune, recherche, choix, introuvable, connexion, connectee
    String etat = "";
    Ecouteur ecouteur;

    private Lien(Context c) {
        ctx = c;
        bt = c.getSystemService(BluetoothManager.class).getAdapter();
        prefs = c.getSharedPreferences("lampe", Context.MODE_PRIVATE);
        IntentFilter f = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        c.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(i.getAction())) {
                    int s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0);
                    if (s == BluetoothAdapter.STATE_ON) demarrer();
                    else if (s == BluetoothAdapter.STATE_TURNING_OFF) fermer("connexion");
                } else if (gatt != null && autorise()) {
                    BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if (d != null && d.equals(gatt.getDevice())
                            && i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0) == BluetoothDevice.BOND_BONDED) gatt.requestMtu(517);
                }
            }
        }, f);
    }

    static String[] permissions() {
        return Build.VERSION.SDK_INT >= 31
                ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    boolean autorise() {
        for (String p : permissions()) if (ctx.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    private void statut(String s) { statut = s; prevenir(); }
    private void prevenir() { if (ecouteur != null) ecouteur.change(); }

    void demarrer() {
        String adresse = prefs.getString("adresse", null);
        if (gatt != null || recherche || statut.equals("choix") || adresse == null || bt == null || !bt.isEnabled() || !autorise()) return;
        connecter(bt.getRemoteDevice(adresse), true);
    }

    void chercher() {
        if (recherche || bt == null || !bt.isEnabled() || !autorise()) return;
        BluetoothLeScanner s = bt.getBluetoothLeScanner();
        if (s == null) return;
        fil.removeCallbacks(abandon);
        vues.clear();
        fermer("recherche");
        recherche = true;
        ScanFilter filtre = new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE)).build();
        s.startScan(List.of(filtre), new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
        fil.postDelayed(finScan, 15000);
    }

    private final Runnable finScan = () -> {
        arreterScan();
        if (vues.isEmpty()) { statut("introuvable"); demarrer(); }
        else { statut("choix"); fil.postDelayed(this.abandon, 60000); }
    };
    /** Personne n'a choisi : retour à la lampe habituelle. */
    private final Runnable abandon = () -> { vues.clear(); statut("aucune"); demarrer(); };

    /** Lampes trouvées par la dernière recherche. */
    synchronized String lampes() {
        org.json.JSONArray a = new org.json.JSONArray();
        for (Map.Entry<String, Vue> v : new ArrayList<>(vues.entrySet()))
            a.put(new org.json.JSONArray().put(v.getKey()).put(v.getValue().nom).put(v.getValue().prenable));
        return a.toString();
    }
    private synchronized boolean noter(ScanResult r) {
        BluetoothDevice d = r.getDevice();
        ScanRecord s = r.getScanRecord();
        byte[] f = s == null ? null : s.getManufacturerSpecificData(0xFFFF);  // absent avant la version 8
        Vue v = new Vue();
        v.nom = s == null || s.getDeviceName() == null ? "Lampe" : s.getDeviceName();
        v.libre = f != null && f.length > 0 && f[0] == 1;
        v.prenable = f == null || v.libre || d.getBondState() == BluetoothDevice.BOND_BONDED || d.getAddress().equals(prefs.getString("adresse", null));
        Vue avant = vues.put(d.getAddress(), v);
        return avant == null || !avant.nom.equals(v.nom) || avant.prenable != v.prenable;
    }

    void choisir(String adresse) {
        Vue v = vues.get(adresse);
        if (v == null || !v.prenable || gatt != null) return;
        if (recherche) arreterScan();
        fil.removeCallbacks(abandon);
        prefs.edit().putString("adresse", adresse).apply();
        choisie = true;
        statut("connexion");
        BluetoothDevice d = bt.getRemoteDevice(adresse);
        if (!v.libre || d.getBondState() != BluetoothDevice.BOND_BONDED) { connecter(d, false); return; }
        // La lampe a oublié ce téléphone : l'ancienne association bloquerait la nouvelle. Android n'a pas de fonction publique pour l'effacer.
        try { BluetoothDevice.class.getMethod("removeBond").invoke(d); } catch (ReflectiveOperationException e) { android.util.Log.w("Lien", e); }
        fil.postDelayed(() -> { if (gatt == null) connecter(d, false); }, 1000);
    }

    private void arreterScan() {
        recherche = false;
        fil.removeCallbacks(this.finScan);
        BluetoothLeScanner s = bt.getBluetoothLeScanner();
        if (s != null) s.stopScan(scan);
    }

    private final ScanCallback scan = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            fil.post(() -> {
                if (recherche && noter(r)) prevenir();
            });
        }
        @Override public void onScanFailed(int code) { fil.post(finScan); }
    };

    private void connecter(BluetoothDevice d, boolean auto) {
        statut("connexion");
        gatt = d.connectGatt(ctx, auto, retour, BluetoothDevice.TRANSPORT_LE);
    }

    private void fermer(String s) {
        if (gatt != null) { gatt.disconnect(); gatt.close(); }
        gatt = null;
        commande = null;
        occupe = rapide = false;
        versionLampe = 0;
        attente.clear();
        etat = "";  // la lampe renvoie son état à la connexion, l'ancien écraserait les réglages faits entre-temps
        statut(s);
    }

    /** Réveils, plage de nuit et extinction : gardés jusqu'à ce que la lampe les ait reçus. Renvoie null pour le reste. */
    private static String cle(String json) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            String c = o.optString("c");
            return c.equals("reveil") ? "garde_reveil" + o.getInt("i") : c.equals("nuit") || c.equals("coucher") ? "garde_" + c : null;
        } catch (org.json.JSONException e) { return null; }
    }
    boolean enAttente() {
        for (String k : prefs.getAll().keySet()) if (k.startsWith("garde_")) return true;
        return false;
    }

    private String notif;  // reçue pendant une reconnexion, valable 30 s
    private long notifA;

    /** Envoie une commande. Sans connexion, seuls les réglages sont gardés, et la dernière notification pendant 30 s. */
    void envoyer(String json) {
        fil.post(() -> {
            String cle = cle(json);
            if (cle != null) { prefs.edit().putString(cle, json).apply(); prevenir(); }
            if (commande == null) {
                if (json.contains("\"c\":\"notif\"")) { notif = json; notifA = SystemClock.elapsedRealtime(); demarrer(); }
                else if (json.contains("\"c\":\"finnotif\"")) notif = null;
                return;
            }
            // Curseur en mouvement : seule la dernière position compte.
            if (json.contains("\"c\":\"lampe\"")) attente.removeIf(x -> x.contains("\"c\":\"lampe\""));
            attente.add(json);
            suivant();
        });
    }

    /** Niveaux du son, environ 25 fois par seconde. Une lampe d'avant la version 7 répondrait à chaque message pour rien. */
    void son(int[] n, int force) {
        fil.post(() -> {
            if (commande == null || versionLampe < 7) return;
            if (!rapide) { rapide = true; gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH); }
            fil.removeCallbacks(ralentir);
            fil.postDelayed(ralentir, 5000);
            attente.removeIf(x -> x.startsWith("{\"c\":\"son\""));
            attente.add("{\"c\":\"son\",\"n\":" + Arrays.toString(n) + ",\"f\":" + force + "}");
            suivant();
        });
    }
    private final Runnable ralentir = () -> {
        rapide = false;
        if (gatt != null) gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED);
    };

    /** Claquement : arrête le réveil en cours, sinon allume ou éteint. */
    void basculer() {
        fil.post(() -> {
            if (commande == null) return;
            try {
                org.json.JSONObject e = new org.json.JSONObject(etat);
                if (e.optInt("actif", -1) >= 0) { envoyer("{\"c\":\"stop\"}"); return; }
                boolean on = !e.getBoolean("on");
                etat = e.put("on", on).toString();
                envoyer("{\"c\":\"lampe\",\"on\":" + on + "}");
                prevenir();
            } catch (org.json.JSONException ignore) { envoyer("{\"c\":\"etat\"}"); }
        });
    }

    private void suivant() {
        if (occupe || commande == null || attente.isEmpty()) return;
        enVol = attente.peek();
        commande.setValue(enVol.getBytes(StandardCharsets.UTF_8));
        occupe = gatt.writeCharacteristic(commande);
        if (occupe) attente.poll(); else fil.postDelayed(this::suivant, 100);
    }

    private void pour(BluetoothGatt g, Runnable r) { fil.post(() -> { if (g == gatt) r.run(); }); }

    private final BluetoothGattCallback retour = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int etatCx) {
            pour(g, () -> {
                if (etatCx == BluetoothProfile.STATE_CONNECTED) {
                    if (g.getDevice().getBondState() == BluetoothDevice.BOND_BONDED) g.requestMtu(517);
                    else if (choisie) g.getDevice().createBond();
                    else fermer("introuvable");  // association effacée : jamais refaite sans que la lampe soit choisie
                } else if (etatCx == BluetoothProfile.STATE_DISCONNECTED) {
                    fermer("connexion");
                    fil.postDelayed(Lien.this::demarrer, 2000);
                }
            });
        }
        @Override public void onMtuChanged(BluetoothGatt g, int mtu, int status) { pour(g, g::discoverServices); }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            pour(g, () -> {
                BluetoothGattService s = g.getService(SERVICE);
                if (s == null) return;
                BluetoothGattCharacteristic e = s.getCharacteristic(ETAT);
                g.setCharacteristicNotification(e, true);
                BluetoothGattDescriptor d = e.getDescriptor(CCCD);
                d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                g.writeDescriptor(d);
            });
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            pour(g, () -> {
                commande = g.getService(SERVICE).getCharacteristic(COMMANDE);
                choisie = false;
                statut("connectee");
                envoyer("{\"c\":\"heure\",\"utc\":" + System.currentTimeMillis() / 1000 + "}");
                for (Map.Entry<String, ?> p : prefs.getAll().entrySet())
                    if (p.getKey().startsWith("garde_")) envoyer((String) p.getValue());
                if (notif != null && SystemClock.elapsedRealtime() - notifA < 30000) envoyer(notif);
                notif = null;
            });
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            pour(g, () -> {
                occupe = false;
                String cle = cle(enVol);
                if (status == BluetoothGatt.GATT_SUCCESS && cle != null && enVol.equals(prefs.getString(cle, null)))
                    prefs.edit().remove(cle).apply();  // l'écran suivra avec l'état que la lampe renvoie
                suivant();
            });
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            String recu = new String(c.getValue(), StandardCharsets.UTF_8);
            pour(g, () -> {
                etat = recu;
                try { versionLampe = new org.json.JSONObject(recu).optInt("v"); } catch (org.json.JSONException tronque) { /* garde l'ancienne */ }
                prevenir();
            });
        }
    };
}
