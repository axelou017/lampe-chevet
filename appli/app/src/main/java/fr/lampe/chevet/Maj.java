package fr.lampe.chevet;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.os.Build;
import java.io.*;
import java.net.*;
import org.json.JSONObject;

/**
 * Cherche la dernière version sur GitHub et l'installe. Version x.y.z avec le même numéro interne : seul l'écran a changé,
 * il est remplacé sans fermer l'appli. Sinon l'APK s'installe, et Android refuse tout fichier signé avec une autre clé.
 */
public class Maj extends BroadcastReceiver {
    private static final String DEPOT = "https://github.com/axelou017/lampe-chevet/releases/latest/download/";
    /** Appelé si l'installation a échoué ou a été refusée. */
    static volatile Runnable echec;
    /** Vrai quand l'appli est au premier plan. Ailleurs, Android bloque la fenêtre de confirmation : elle attend le retour. */
    static volatile boolean visible;
    private static Intent aConfirmer;

    static void confirmer(Context c) {
        Intent i = aConfirmer;
        if (i == null || !visible) return;
        aConfirmer = null;
        c.startActivity(i);
    }

    interface Progres { void pourcent(int p); }

    private static HttpURLConnection ouvrir(String nom) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(DEPOT + nom).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        if (c.getResponseCode() != 200) throw new IOException("Réponse " + c.getResponseCode());
        return c;
    }

    /** Nom de la version disponible, ou null si l'appli est à jour ou hors ligne. */
    static String chercher(Context c) {
        try (InputStream in = ouvrir("version.json").getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            copier(in, o, -1, null);
            JSONObject v = new JSONObject(o.toString("UTF-8"));
            int ici = paquet(c, 0).versionCode, la = v.getInt("version");
            String nom = v.getString("nom");
            if (la > ici) { ecran = false; return nom; }
            if (la < ici || !nom.startsWith(paquet(c, 0).versionName + ".") || !nom.matches("\\d+(\\.\\d+){1,2}") || retouche(nom) <= retouche(version(c))) return null;
            if (nom.equals(prefs(c).getString("pageRefusee", ""))) return null;
            ecran = true;
            return nom;
        } catch (Exception e) { return null; }
    }

    /** Vrai si la version trouvée ne change que l'écran. */
    static volatile boolean ecran;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("lampe", Context.MODE_PRIVATE); }
    private static PackageInfo paquet(Context c, int infos) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), infos); }
        catch (PackageManager.NameNotFoundException e) { throw new IllegalStateException(e); }
    }
    /** 1.6.2 donne 2, 1.6 donne 0. */
    private static int retouche(String nom) { String[] p = nom.split("\\."); return p.length < 3 ? 0 : Integer.parseInt(p[2]); }

    /** Écran téléchargé pour cette version de l'appli : une nouvelle installation l'ignore d'elle-même. */
    private static File fichier(Context c) { return new File(c.getFilesDir(), "ecran-" + paquet(c, 0).versionCode + ".html"); }

    static String version(Context c) {
        return fichier(c).exists() ? prefs(c).getString("pageNom", "") : paquet(c, 0).versionName;
    }

    /** Écran à afficher, ou null pour celui livré avec l'appli. Un écran qui n'a pas démarré deux fois de suite est jeté. */
    static String page(Context c) {
        File f = fichier(c);
        if (!f.exists()) return null;
        SharedPreferences p = prefs(c);
        int essais = p.getInt("pageEssais", 0);
        if (essais >= 2) {
            p.edit().putString("pageRefusee", p.getString("pageNom", "")).remove("pageEssais").commit();
            f.delete();
            return null;
        }
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            copier(in, o, -1, null);
            p.edit().putInt("pageEssais", essais + 1).commit();
            return o.toString("UTF-8");
        } catch (IOException e) { return null; }
    }
    static void pagePrete(Context c) { prefs(c).edit().remove("pageEssais").apply(); }

    @SuppressWarnings("deprecation")
    static void changerEcran(Context c, String nom, Progres progres) throws IOException {
        File jar = new File(c.getCacheDir(), "ecran.jar"), neuf = new File(c.getFilesDir(), "ecran.tmp");
        HttpURLConnection h = ouvrir("ecran.jar");
        try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(jar)) { copier(in, out, h.getContentLengthLong(), progres); }
        byte[] page = Page.lire(jar, nom, paquet(c, PackageManager.GET_SIGNATURES).signatures[0].toByteArray());
        jar.delete();
        try (FileOutputStream out = new FileOutputStream(neuf)) { out.write(page); out.getFD().sync(); }
        if (!neuf.renameTo(fichier(c))) throw new IOException("Écriture impossible");
        prefs(c).edit().putString("pageNom", nom).remove("pageEssais").commit();
    }

    static void installer(Context c, Progres progres) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            HttpURLConnection h = ouvrir("Lampe.apk");
            long attendu = h.getContentLengthLong(), recu;
            try (InputStream in = h.getInputStream(); OutputStream out = s.openWrite("lampe", 0, attendu)) {
                recu = copier(in, out, attendu, progres);
                s.fsync(out);
            }
            if (attendu >= 0 && recu != attendu) throw new IOException("Téléchargement incomplet");
            int f = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Maj.class), f).getIntentSender());
        } catch (IOException | RuntimeException e) {
            try { pi.abandonSession(id); } catch (RuntimeException dejaFermee) { /* rien à annuler */ }
            throw e;
        }
    }

    static long copier(InputStream in, OutputStream out, long attendu, Progres progres) throws IOException {
        byte[] b = new byte[65536];
        long total = 0;
        int dit = -1;
        for (int n; (n = in.read(b)) > 0; ) {
            out.write(b, 0, n);
            total += n;
            int p = attendu > 0 ? (int) (total * 100 / attendu) : 0;
            if (progres != null && p != dit) progres.pourcent(dit = p);
        }
        return total;
    }

    @SuppressWarnings("deprecation")
    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) { Ecoute.relancer(c); rouvrir(c); return; }
        int etat = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (etat == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent demande = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (demande != null) { aConfirmer = demande.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); confirmer(c); }
        } else if (etat != PackageInstaller.STATUS_SUCCESS && echec != null) echec.run();
    }

    /** Android ferme l'appli pendant l'installation et lui interdit de se rouvrir seule : un toucher suffit. */
    private static void rouvrir(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("maj", "Mises à jour", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent ouvrir = PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        nm.notify(2, new Notification.Builder(c, "maj").setSmallIcon(R.drawable.notif).setContentTitle("Lampe est à jour")
                .setContentText("Touche pour rouvrir l'appli").setContentIntent(ouvrir).setAutoCancel(true).build());
    }
}
