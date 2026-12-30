package fr.fanou.fanouteam;

/** Point d'entrée : n'hérite pas d'Application pour pouvoir lancer le jar sans module-path. */
public final class Launcher {
    private Launcher() { }

    public static void main(String[] args) {
        // Utilise le proxy du système s'il y en a un (réseau du lycée).
        if (System.getProperty("java.net.useSystemProxies") == null) {
            System.setProperty("java.net.useSystemProxies", "true");
        }
        App.demarrer(args);
    }
}
