package fr.fanou.fanouteam.config;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Garde le jeton GitHub chiffré sur le disque.
 * Clé dérivée de la phrase secrète par PBKDF2, chiffrement AES-256-GCM.
 * Format du fichier : sel (16) + iv (12) + données chiffrées.
 */
public final class CoffreJeton {
    private static final int ITERATIONS = 600_000;
    private static final int SEL = 16, IV = 12;
    private final Path fichier;

    public CoffreJeton(Path dossier) { this.fichier = dossier.resolve("jeton.enc"); }

    public boolean existe() { return Files.isRegularFile(fichier); }

    public void effacer() throws IOException { Files.deleteIfExists(fichier); }

    public void enregistrer(String jeton, char[] phrase) throws IOException, GeneralSecurityException {
        SecureRandom alea = new SecureRandom();
        byte[] sel = new byte[SEL], iv = new byte[IV];
        alea.nextBytes(sel);
        alea.nextBytes(iv);
        byte[] secret = chiffre(Cipher.ENCRYPT_MODE, phrase, sel, iv, jeton.getBytes(StandardCharsets.UTF_8));
        byte[] tout = ByteBuffer.allocate(SEL + IV + secret.length).put(sel).put(iv).put(secret).array();
        Files.createDirectories(fichier.getParent());
        Files.deleteIfExists(fichier);
        // Droits 600 dès la création sous Linux ; sous Windows le profil utilisateur protège déjà le dossier.
        if (fichier.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createFile(fichier, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            Files.write(fichier, tout);
        } else {
            Files.write(fichier, tout, StandardOpenOption.CREATE_NEW);
        }
    }

    /** @return le jeton, ou null si la phrase secrète est fausse. */
    public String ouvrir(char[] phrase) throws IOException, GeneralSecurityException {
        byte[] tout = Files.readAllBytes(fichier);
        if (tout.length <= SEL + IV) throw new IOException("Fichier du jeton abîmé : reconnecte-toi avec un nouveau jeton.");
        ByteBuffer b = ByteBuffer.wrap(tout);
        byte[] sel = new byte[SEL], iv = new byte[IV], secret = new byte[tout.length - SEL - IV];
        b.get(sel).get(iv).get(secret);
        try {
            return new String(chiffre(Cipher.DECRYPT_MODE, phrase, sel, iv, secret), StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            return null;
        }
    }

    private static byte[] chiffre(int mode, char[] phrase, byte[] sel, byte[] iv, byte[] donnees) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(phrase, sel, ITERATIONS, 256);
        try {
            byte[] cle = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, new SecretKeySpec(cle, "AES"), new GCMParameterSpec(128, iv));
            return c.doFinal(donnees);
        } finally {
            spec.clearPassword();
        }
    }
}
