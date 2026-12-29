package fr.lampe.chevet;
import java.io.*; import java.nio.file.*; import java.util.zip.*;
/** Arguments : ecran.jar, version, certificat. Le bon fichier passe ; mauvaise version, autre clé, contenu modifié ou non signé sont refusés. */
public class EssaiPage {
    public static void main(String[] a) throws Exception {
        File bon = new File(a[0]); byte[] cle = Files.readAllBytes(Path.of(a[2])), autre = cle.clone(); autre[autre.length - 1] ^= 1;
        if (!new String(Page.lire(bon, a[1], cle), "UTF-8").startsWith("<!DOCTYPE html>")) throw new AssertionError("page illisible");
        refuse(bon, "9.9.9", cle); refuse(bon, a[1], autre);
        refuse(copie(bon, a[1], false), a[1], cle); refuse(copie(bon, a[1], true), a[1], cle);
        System.out.println("Écran signé : accepté, 4 fichiers douteux refusés");
    }
    static void refuse(File f, String nom, byte[] cle) {
        try { Page.lire(f, nom, cle); } catch (IOException attendu) { return; }
        throw new AssertionError("Accepté à tort : " + f + " " + nom);
    }
    static File copie(File f, String nom, boolean sansSignature) throws IOException {
        File r = File.createTempFile("essai", ".jar"); r.deleteOnExit();
        try (ZipFile z = new ZipFile(f); ZipOutputStream o = new ZipOutputStream(new FileOutputStream(r))) {
            for (ZipEntry e : java.util.Collections.list(z.entries())) {
                if (sansSignature && e.getName().startsWith("META-INF")) continue;
                o.putNextEntry(new ZipEntry(e.getName())); z.getInputStream(e).transferTo(o);
                if (!sansSignature && e.getName().endsWith(".html")) o.write('x');
            }
        }
        return r;
    }
}
