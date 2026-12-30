package fr.fanou.fanouteam.ui;

import java.io.IOException;
import java.nio.file.Path;

/** Ouvre une page https ou un dossier avec les outils du système. */
final class Navigateur {
    private Navigateur() { }

    static void ouvrir(String url) {
        if (url.startsWith("https://")) lancer(url);
    }

    static void ouvrir(Path fichier) { lancer(fichier.toString()); }

    private static void lancer(String cible) {
        String os = System.getProperty("os.name").toLowerCase();
        String[] cmd = os.contains("win") ? new String[] {"rundll32", "url.dll,FileProtocolHandler", cible}
                : os.contains("mac") ? new String[] {"open", cible} : new String[] {"xdg-open", cible};
        try {
            new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            Dialogues.erreur(null, "Impossible d'ouvrir : " + cible);
        }
    }
}
