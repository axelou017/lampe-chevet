package fr.lampe.chevet;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.media.audiofx.Visualizer;
import android.os.*;

/** Écoute les claquements et suit le son du téléphone, même écran éteint. Tout est analysé sur place : rien n'est enregistré ni envoyé. */
public class Oreille extends Service {
    interface SurSon { void niveaux(int[] n, int force); }
    // Retours visuels quand l'écran de l'appli est ouvert
    static volatile Runnable surClaquement;
    static volatile SurSon surSon;

    private static final int PAS = 40;  // ms entre deux niveaux envoyés à la lampe

    private SharedPreferences prefs;
    private Thread claque, son;

    static boolean micro(Context c) { return c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }

    /** Applique les réglages. À appeler écran de l'appli ouvert : Android interdit de lancer le micro en arrière-plan. */
    static void appliquer(Context c) {
        Intent i = new Intent(c, Oreille.class);
        SharedPreferences p = c.getSharedPreferences("lampe", MODE_PRIVATE);
        if (micro(c) && (p.getBoolean("claque", false) || p.getBoolean("son", true))) c.startForegroundService(i);
        else c.stopService(i);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int f, int id) {
        prefs = getSharedPreferences("lampe", MODE_PRIVATE);
        if (i != null && "stop".equals(i.getAction())) {
            prefs.edit().putBoolean("claque", false).putBoolean("son", false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        boolean c = prefs.getBoolean("claque", false), s = prefs.getBoolean("son", true);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("claque", "Claquement et réaction au son", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0, new Intent(this, Oreille.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent ouvrir = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, "claque").setSmallIcon(R.drawable.notif)
                .setContentTitle(!s ? "Claque des doigts pour la lampe" : c ? "La lampe suit le son et tes claquements" : "La lampe suit le son")
                .setContentIntent(ouvrir).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Arrêter", stop).build()).build());
        claque = regler(claque, c, this::ecouter);
        son = regler(son, s, this::suivre);
        return START_NOT_STICKY;
    }

    private static Thread regler(Thread t, boolean voulu, Runnable r) {
        if (!voulu) { if (t != null) t.interrupt(); return null; }
        if (t != null && t.isAlive()) return t;
        t = new Thread(r);
        t.start();
        return t;
    }

    private static boolean marche() { return !Thread.currentThread().isInterrupted(); }

    /** Micro sans réduction de bruit, qui effacerait le claquement. Null s'il est refusé ou déjà pris. */
    @SuppressLint("MissingPermission")
    private static AudioRecord ouvrirMicro() {
        int f = Claquement.FREQUENCE, canal = AudioFormat.CHANNEL_IN_MONO, format = AudioFormat.ENCODING_PCM_16BIT;
        int taille = Math.max(AudioRecord.getMinBufferSize(f, canal, format), f / 2);
        AudioRecord micro = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, f, canal, format, taille);
        try {
            if (micro.getState() == AudioRecord.STATE_INITIALIZED) {
                micro.startRecording();
                if (micro.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) return micro;
            }
        } catch (IllegalStateException e) { /* micro indisponible */ }
        micro.release();
        return null;
    }

    private void ecouter() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        try { while (marche()) { ecouterMicro(); Thread.sleep(3000); } }  // micro perdu ou pris : nouvel essai
        catch (InterruptedException fini) { /* fonction coupée */ }
    }

    private void ecouterMicro() {
        AudioRecord micro = ouvrirMicro();
        if (micro == null) return;
        try {
            int sens = prefs.getInt("sens", 1);
            Claquement c = new Claquement(sens);
            short[] s = new short[512];
            while (marche()) {
                int n = micro.read(s, 0, s.length);
                if (n < 0) return;
                int voulu = prefs.getInt("sens", 1);
                if (voulu != sens) c = new Claquement(sens = voulu);
                if (c.ecouter(s, n)) {
                    Lien.de(this).basculer();
                    Runnable r = surClaquement;
                    if (r != null) r.run();
                }
            }
        } finally { micro.release(); }
    }

    /** Suit le multimédia : lit le son du téléphone, ou le micro si le téléphone refuse. */
    private void suivre() {
        AudioManager am = getSystemService(AudioManager.class);
        boolean directOk = true;
        try {
            while (marche()) {
                if (!am.isMusicActive()) { Thread.sleep(400); continue; }
                if (directOk) directOk = suivreDirect(am);
                else { if (!suivreMicro(am)) Thread.sleep(3000); directOk = true; }
            }
        } catch (InterruptedException fini) { /* fonction coupée */ }
    }

    /** Faux si ce téléphone ne laisse pas lire son propre son. */
    private boolean suivreDirect(AudioManager am) throws InterruptedException {
        Visualizer v;
        try { v = new Visualizer(0); } catch (RuntimeException e) { return false; }
        try {
            int n = Math.min(1024, Visualizer.getCaptureSizeRange()[1]);
            if (v.setCaptureSize(n) != Visualizer.SUCCESS) return false;
            v.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);  // le volume du téléphone ne compte pas
            if (v.setEnabled(true) != Visualizer.SUCCESS) return false;
            int f = v.getSamplingRate() / 1000;
            byte[] brut = new byte[n];
            double[] s = new double[n];
            Rythme r = new Rythme();
            boolean entendu = false;
            long debut = SystemClock.elapsedRealtime(), avant = debut;
            while (marche() && am.isMusicActive()) {
                Thread.sleep(PAS);
                if (v.getWaveForm(brut) != Visualizer.SUCCESS) return false;
                boolean vide = true;
                for (int i = 0; i < n; i++) { int x = (brut[i] & 255) - 128; s[i] = x / 128.0; if (Math.abs(x) > 1) vide = false; }
                long t = SystemClock.elapsedRealtime();
                if (!vide) entendu = true;
                if (!entendu && t - debut > 5000) return false;  // muet alors qu'un morceau joue : lecture bloquée
                emettre(r.niveaux(s, f, (t - avant) / 1000.0));
                avant = t;
            }
            return true;
        } catch (IllegalStateException e) { return false; }
        finally { v.release(); }
    }

    /** Cinq minutes au plus, puis la lecture directe est retentée. */
    private boolean suivreMicro(AudioManager am) {
        AudioRecord micro = ouvrirMicro();
        if (micro == null) return false;
        try {
            short[] b = new short[512];  // 32 ms
            double[] s = new double[512];
            Rythme r = new Rythme();
            long fin = SystemClock.elapsedRealtime() + 300_000;
            while (marche() && am.isMusicActive() && SystemClock.elapsedRealtime() < fin) {
                int lu = 0;
                while (lu < b.length) { int n = micro.read(b, lu, b.length - lu); if (n <= 0) return false; lu += n; }
                for (int i = 0; i < s.length; i++) s[i] = b[i] / 32768.0;
                emettre(r.niveaux(s, Claquement.FREQUENCE, 0.032));
            }
            return true;
        } finally { micro.release(); }
    }

    private void emettre(double[] v) {
        int[] n = Rythme.parLed(v, prefs.getBoolean("sonSep", false));
        int force = prefs.getInt("sonForce", 50);
        Lien.de(this).son(n, force);
        SurSon s = surSon;
        if (s != null) s.niveaux(n, force);
    }

    @Override public void onDestroy() { regler(claque, false, null); regler(son, false, null); super.onDestroy(); }
}
