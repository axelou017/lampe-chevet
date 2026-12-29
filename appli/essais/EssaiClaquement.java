package fr.lampe.chevet;
import java.nio.file.*; import java.nio.*; import java.util.*;
/** Arguments : fichiers PCM 16 bits mono 16 kHz. Affiche le nombre de détections par volume, pour les 3 sensibilités. */
public class EssaiClaquement {
    public static void main(String[] a) throws Exception {
        for (String f : a) {
            ShortBuffer b = ByteBuffer.wrap(Files.readAllBytes(Path.of(f))).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            short[] src = new short[b.remaining()]; b.get(src);
            int max = 1; for (short x : src) max = Math.max(max, Math.abs(x));
            StringBuilder o = new StringBuilder(String.format("%-34s %5.1fs", Path.of(f).getFileName(), src.length / 16000.0));
            for (double crete : new double[]{.8, .3, .1}) {
                o.append("  crete ").append(crete).append(":");
                for (int sens = 0; sens < 3; sens++) {
                    Random r = new Random(1); short[] s = new short[src.length + 32000];
                    for (int i = 0; i < s.length; i++) {
                        double v = r.nextGaussian() * 25; int k = i - 16000;  // bruit de fond d'une chambre
                        if (k >= 0 && k < src.length) v += src[k] * crete * 32767 / max;
                        s[i] = (short) Math.max(-32768, Math.min(32767, v));
                    }
                    Claquement c = new Claquement(sens); int nb = 0;
                    for (int i = 0; i + 512 <= s.length; i += 512) if (c.ecouter(Arrays.copyOfRange(s, i, i + 512), 512)) nb++;
                    o.append(' ').append(nb);
                }
            }
            System.out.println(o);
        }
    }
}
