package fr.lampe.chevet;
import java.io.*;
/** Remplace, sur PC, la seule fonction de Maj dont Page a besoin. */
final class Maj { static long copier(InputStream in, OutputStream out, long attendu, Object progres) throws IOException { return in.transferTo(out); } }
