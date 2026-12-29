package fr.lampe.chevet;

/** Transforme le son en trois niveaux de 0 à 1 : graves, voix, aigus. S'adapte seul au volume du morceau. */
final class Rythme {
    private static final double[][] BANDES = {{40, 160}, {300, 3000}, {5000, 14000}};
    private static final double SILENCE = 0.002;

    private final double[] haut = new double[3], bas = new double[3];
    private double[] re, im, fenetre;

    /** s : échantillons de -1 à 1, longueur puissance de 2. duree : secondes depuis l'appel précédent. */
    double[] niveaux(double[] s, int frequence, double duree) {
        int n = s.length;
        if (re == null || re.length != n) {
            re = new double[n]; im = new double[n]; fenetre = new double[n];
            for (int i = 0; i < n; i++) fenetre[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / n);
        }
        for (int i = 0; i < n; i++) { re[i] = s[i] * fenetre[i]; im[i] = 0; }
        fourier(re, im);
        double[] v = new double[3];
        for (int b = 0; b < 3; b++) {
            int de = Math.max(1, (int) Math.round(BANDES[b][0] * n / frequence));
            int a = Math.min(n / 2 - 1, (int) Math.round(BANDES[b][1] * n / frequence));
            double e = 0;
            for (int k = de; k <= a; k++) e += re[k] * re[k] + im[k] * im[k];
            v[b] = niveau(b, Math.sqrt(e) * 2 / n, duree);
        }
        return v;
    }

    /** Place l'énergie entre le plus calme et le plus fort des dernières secondes. */
    private double niveau(int b, double e, double duree) {
        haut[b] = Math.max(e, haut[b] * Math.exp(-duree / 6));
        bas[b] = Math.min(e, bas[b] + (haut[b] - bas[b]) * (1 - Math.exp(-duree / 4)));
        double ecart = Math.max(haut[b] - bas[b], SILENCE);
        return Math.min(1, (e - bas[b]) / ecart);
    }

    private static void fourier(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int l = 2; l <= n; l <<= 1) {
            double a = -2 * Math.PI / l;
            for (int k = 0; k < l / 2; k++) {
                double c = Math.cos(a * k), s = Math.sin(a * k);
                for (int i = k; i < n; i += l) {
                    int j = i + l / 2;
                    double x = re[j] * c - im[j] * s, y = re[j] * s + im[j] * c;
                    re[j] = re[i] - x; im[j] = im[i] - y;
                    re[i] += x; im[i] += y;
                }
            }
        }
    }

    /** Niveaux des LED gauche, haut, droite, de 0 à 100. */
    static int[] parLed(double[] v, boolean separees) {
        double tout = Math.max(v[0], 0.7 * v[1]);
        int[] r = new int[3];
        for (int i = 0; i < 3; i++) r[i] = (int) Math.round(100 * (separees ? v[i] : tout));
        return r;
    }
}
