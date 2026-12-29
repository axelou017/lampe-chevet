package fr.lampe.chevet;

/** Reconnaît un claquement de doigts ou de mains : départ brutal, son aigu, retombée immédiate. Audio mono 16 kHz. */
final class Claquement {
    static final int FREQUENCE = 16000;
    private static final int BLOC = 64;          // 4 ms
    private static final int AVANT = 40, APRES = 30;  // 160 ms de calme avant, 120 ms de retombée après

    private final double seuil, rapport;
    private final double[] passe = new double[AVANT];
    private int n, blocs, attente, suivi = -1;
    private double prec, aigu, sommeAigu, sommeTout, bruit = 0.002, pic, fin;

    /** sensibilite : 0 faible, 1 normale, 2 forte */
    Claquement(int sensibilite) {
        seuil = new double[]{0.06, 0.025, 0.010}[sensibilite];
        rapport = new double[]{12, 9, 6}[sensibilite];
    }

    /** Vrai si un claquement vient de se terminer dans ces échantillons. */
    boolean ecouter(short[] s, int longueur) {
        boolean trouve = false;
        for (int i = 0; i < longueur; i++) {
            double x = s[i] / 32768.0;
            aigu = 0.55 * (aigu + x - prec);  // coupe les graves, sous 2 kHz environ
            prec = x;
            sommeAigu += aigu * aigu;
            sommeTout += x * x;
            if (++n == BLOC) {
                trouve |= bloc(Math.sqrt(sommeAigu / BLOC), Math.sqrt(sommeTout / BLOC));
                n = 0; sommeAigu = sommeTout = 0;
            }
        }
        return trouve;
    }

    private boolean bloc(double niveau, double total) {
        boolean oui = false;
        if (attente > 0) attente--;
        if (suivi >= 0) {
            suivi++;
            if (suivi <= 3) pic = Math.max(pic, niveau);
            else if (suivi > APRES - 10) fin += niveau / 10;
            if (suivi == APRES) {
                suivi = -1;
                oui = fin < 0.18 * pic;
                attente = oui ? 100 : 25;
            }
        } else if (attente == 0 && blocs > AVANT && niveau > seuil && niveau > rapport * bruit && niveau > 0.3 * total) {
            // Le calme juste avant élimine la voix, la musique et la frappe au clavier. Les 2 derniers blocs peuvent contenir l'attaque.
            double max = 0;
            for (int k = 3; k <= AVANT; k++) max = Math.max(max, passe[(blocs - k + AVANT) % AVANT]);
            if (max < niveau / rapport * 2) { suivi = 0; pic = niveau; fin = 0; }
            else attente = 10;
        }
        bruit += (Math.min(niveau, bruit * 4) - bruit) * 0.01;
        bruit = Math.max(bruit, 0.0002);
        passe[blocs++ % AVANT] = niveau;
        return oui;
    }
}
