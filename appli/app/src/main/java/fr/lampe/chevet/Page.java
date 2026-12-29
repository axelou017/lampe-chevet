package fr.lampe.chevet;

import java.io.*;
import java.security.cert.Certificate;
import java.util.*;
import java.util.jar.*;

/** Lit l'écran téléchargé. Refuse tout fichier qui n'est pas signé avec la clé de l'appli ou qui porte un autre numéro. */
final class Page {
    private Page() {}

    static byte[] lire(File fichier, String nom, byte[] cle) throws IOException {
        try (JarFile jar = new JarFile(fichier, true)) {
            JarEntry e = jar.getJarEntry("index-" + nom + ".html");
            if (e == null) throw new IOException("Mauvaise version");
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try (InputStream in = jar.getInputStream(e)) { Maj.copier(in, o, -1, null); }
            Certificate[] c = e.getCertificates();  // connu seulement une fois le fichier lu en entier
            if (c == null || c.length != 1 || !Arrays.equals(encode(c[0]), cle)) throw new IOException("Signature refusée");
            return o.toByteArray();
        } catch (SecurityException e) { throw new IOException("Fichier modifié", e); }
    }

    private static byte[] encode(Certificate c) throws IOException {
        try { return c.getEncoded(); } catch (java.security.cert.CertificateException e) { throw new IOException(e); }
    }
}
