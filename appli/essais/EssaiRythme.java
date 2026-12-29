package fr.lampe.chevet;
import java.nio.*; import java.nio.file.*;
/** Arguments : fichiers PCM 16 bits mono 44,1 kHz. Simule la lecture 8 bits d'Android toutes les 40 ms et affiche les niveaux obtenus. */
public class EssaiRythme {
    public static void main(String[] a) throws Exception {
        // Silence : rien ne bouge. Grosse caisse à 120 par minute : seule la LED des graves bat, 2 fois par seconde.
        double[] z = new Rythme().niveaux(new double[1024], 44100, .04);
        if (z[0] + z[1] + z[2] != 0) throw new AssertionError("réagit au silence");
        short[] caisse = new short[44100 * 10];
        for (int i = 0; i < caisse.length; i++) { double t = i % 22050 / 44100.0; caisse[i] = (short) (20000 * Math.sin(2 * Math.PI * 70 * t) * Math.exp(-t * 14)); }
        int b = battements(caisse, 0); if (b < 18 || b > 21) throw new AssertionError("battements " + b);
        for (String f : a) {
            ShortBuffer s = ByteBuffer.wrap(Files.readAllBytes(Path.of(f))).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            short[] x = new short[s.remaining()]; s.get(x);
            StringBuilder o = new StringBuilder(String.format("%-14s", Path.of(f).getFileName()));
            for (int k = 0; k < 3; k++) o.append(String.format(" %s: moyenne %.2f, %d battements/min |", new String[]{"graves", "voix", "aigus"}[k], moyenne(x, k), battements(x, k) * 60L * 44100 / x.length));
            System.out.println(o);
        }
        System.out.println("Silence et grosse caisse : bons");
    }
    static double[][] niveaux(short[] x) {
        Rythme r = new Rythme(); int pas = 1764; double[][] v = new double[(x.length - 1024) / pas][];
        for (int j = 0; j < v.length; j++) {
            int max = 1; for (int i = 0; i < 1024; i++) max = Math.max(max, Math.abs(x[j * pas + i]));
            double g = Math.min(4, 32767.0 / max), s[] = new double[1024];  // amplification du mode NORMALIZED, approchée
            for (int i = 0; i < 1024; i++) s[i] = Math.round(x[j * pas + i] * g / 256) / 128.0;
            v[j] = r.niveaux(s, 44100, .04);
            for (double y : v[j]) if (!(y >= 0 && y <= 1)) throw new AssertionError("hors limites " + y);
        }
        return v;
    }
    static double moyenne(short[] x, int k) { double m = 0; double[][] v = niveaux(x); for (double[] y : v) m += y[k]; return m / v.length; }
    static int battements(short[] x, int k) {
        int n = 0; boolean haut = false;
        for (double[] v : niveaux(x)) { if (!haut && v[k] > .6) { haut = true; n++; } else if (v[k] < .3) haut = false; }
        return n;
    }
}
