package fr.lampe.chevet;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.os.Build;
import java.io.*;
import java.net.*;
import org.json.JSONObject;

/** Cherche la dernière version sur GitHub et l'installe. Android refuse tout fichier signé avec une autre clé. */
public class Maj extends BroadcastReceiver {
    private static final String DEPOT = "https://github.com/axelou017/lampe-chevet/releases/latest/download/";
    /** Appelé si l'installation a échoué ou a été refusée. */
    static volatile Runnable echec;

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
            copier(in, o);
            JSONObject v = new JSONObject(o.toString("UTF-8"));
            long ici = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
            return v.getInt("version") > ici ? v.getString("nom") : null;
        } catch (Exception e) { return null; }
    }

    static void installer(Context c) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            HttpURLConnection h = ouvrir("Lampe.apk");
            long attendu = h.getContentLengthLong(), recu;
            try (InputStream in = h.getInputStream(); OutputStream out = s.openWrite("lampe", 0, attendu)) {
                recu = copier(in, out);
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

    private static long copier(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[65536];
        long total = 0;
        for (int n; (n = in.read(b)) > 0; total += n) out.write(b, 0, n);
        return total;
    }

    @SuppressWarnings("deprecation")
    @Override public void onReceive(Context c, Intent i) {
        int etat = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (etat == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent demande = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (demande != null) c.startActivity(demande.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (etat != PackageInstaller.STATUS_SUCCESS && echec != null) echec.run();
    }
}
