package fr.fanou.fanouteam.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Réglages enregistrés dans ~/.fanouteam/reglages.properties (jamais le jeton). */
public final class Reglages {
    private final Path dossier;
    private final Properties p = new Properties();

    public Reglages() {
        this(Path.of(System.getProperty("fanouteam.dossier",
                Path.of(System.getProperty("user.home"), ".fanouteam").toString())));
    }

    public Reglages(Path dossier) {
        this.dossier = dossier;
        Path f = fichier();
        if (Files.isRegularFile(f)) {
            try (Reader r = Files.newBufferedReader(f)) {
                p.load(r);
            } catch (IOException | IllegalArgumentException e) {
                p.clear(); // fichier abîmé : on repart des valeurs par défaut
            }
        }
    }

    public Path dossier() { return dossier; }
    private Path fichier() { return dossier.resolve("reglages.properties"); }

    /** Répertoire de travail local, ou null s'il n'a pas encore été choisi. */
    public Path espaceTravail() {
        String s = p.getProperty("espace");
        return s == null || s.isBlank() ? null : Path.of(s);
    }
    public void espaceTravail(Path d) { ecrire("espace", d.toString()); }

    public String nomAuteur() { return p.getProperty("auteur.nom", ""); }
    public String emailAuteur() { return p.getProperty("auteur.email", ""); }
    public void auteur(String nom, String email) {
        p.setProperty("auteur.nom", nom);
        ecrire("auteur.email", email);
    }

    /** Push automatique après chaque commit : réglage propre à chaque projet, actif par défaut. */
    public boolean pushAuto(String projet) { return Boolean.parseBoolean(p.getProperty("pushauto." + projet, "true")); }
    public void pushAuto(String projet, boolean v) { ecrire("pushauto." + projet, Boolean.toString(v)); }

    /** Surveillance du travail de l'équipe (toutes les 2 minutes). */
    public boolean surveillance() { return Boolean.parseBoolean(p.getProperty("surveillance", "true")); }
    public void surveillance(boolean v) { ecrire("surveillance", Boolean.toString(v)); }

    private void ecrire(String cle, String valeur) {
        p.setProperty(cle, valeur);
        try {
            Files.createDirectories(dossier);
            try (Writer w = Files.newBufferedWriter(fichier())) {
                p.store(w, "FanouTeam");
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("Impossible d'enregistrer les réglages", e);
        }
    }
}
