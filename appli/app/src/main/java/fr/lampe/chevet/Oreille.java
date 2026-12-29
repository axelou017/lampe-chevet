package fr.lampe.chevet;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.*;

/** Écoute les claquements, même écran éteint. Le son est analysé sur place : rien n'est enregistré ni envoyé. */
public class Oreille extends Service {
    static volatile Oreille active;
    static volatile Runnable surClaquement;  // retour visuel quand l'écran de l'appli est ouvert

    private volatile boolean marche;
    private Thread fil;

    /** Applique le réglage. À appeler écran de l'appli ouvert : Android interdit de lancer le micro en arrière-plan. */
    static void appliquer(Context c) {
        Intent i = new Intent(c, Oreille.class);
        boolean voulu = c.getSharedPreferences("lampe", MODE_PRIVATE).getBoolean("claque", false)
                && c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (voulu) c.startForegroundService(i); else c.stopService(i);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && "stop".equals(i.getAction())) {
            getSharedPreferences("lampe", MODE_PRIVATE).edit().putBoolean("claque", false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("claque", "Contrôle par claquement", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0, new Intent(this, Oreille.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent ouvrir = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, "claque").setSmallIcon(R.drawable.notif)
                .setContentTitle("Claque des doigts pour la lampe").setContentIntent(ouvrir).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Arrêter", stop).build()).build());
        active = this;
        if (fil == null) { marche = true; fil = new Thread(this::ecouter, "claquement"); fil.start(); }
        return START_NOT_STICKY;
    }

    @SuppressLint("MissingPermission")
    private void ecouter() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        int f = Claquement.FREQUENCE, canal = AudioFormat.CHANNEL_IN_MONO, format = AudioFormat.ENCODING_PCM_16BIT;
        int taille = Math.max(AudioRecord.getMinBufferSize(f, canal, format), f / 2);
        // VOICE_RECOGNITION : pas de réduction de bruit, qui effacerait le claquement.
        AudioRecord micro = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, f, canal, format, taille);
        try {
            if (micro.getState() != AudioRecord.STATE_INITIALIZED) { stopSelf(); return; }
            micro.startRecording();
            SharedPreferences p = getSharedPreferences("lampe", MODE_PRIVATE);
            int sens = p.getInt("sens", 1);
            Claquement c = new Claquement(sens);
            short[] s = new short[512];
            while (marche) {
                int n = micro.read(s, 0, s.length);
                if (n < 0) { stopSelf(); return; }
                int voulu = p.getInt("sens", 1);
                if (voulu != sens) c = new Claquement(sens = voulu);
                if (c.ecouter(s, n)) {
                    Lien.de(this).basculer();
                    Runnable r = surClaquement;
                    if (r != null) r.run();
                }
            }
        } finally { micro.release(); }
    }

    @Override public void onDestroy() { marche = false; active = null; super.onDestroy(); }
}
