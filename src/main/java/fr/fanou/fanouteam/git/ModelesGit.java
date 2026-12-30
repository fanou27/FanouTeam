package fr.fanou.fanouteam.git;

import java.time.Instant;
import java.util.List;

public final class ModelesGit {
    private ModelesGit() { }

    public enum Type {
        NOUVEAU("nouveau"), MODIFIE("modifié"), SUPPRIME("supprimé"), CONFLIT("conflit");
        public final String libelle;
        Type(String l) { libelle = l; }
    }

    /** Un fichier modifié dans le dossier de travail (chemin relatif, avec des /). */
    public record Fichier(String chemin, Type type) { }

    /** Photo d'un projet local. aEnvoyer / aRecevoir comparent à la dernière récupération. */
    public record Etat(String branche, List<Fichier> fichiers, int aEnvoyer, int aRecevoir,
                       boolean fusionEnCours, boolean suivie, String messageFusion) {
        public boolean conflits() { return fichiers.stream().anyMatch(f -> f.type() == Type.CONFLIT); }
    }

    public record Commit(String id, String titre, String message, String auteur, Instant date, boolean envoye) {
        public String court() { return id.substring(0, 7); }
    }

    public enum Issue { ENVOYE, A_JOUR, CONFLIT }

    /** Résultat d'une synchronisation. */
    public record Bilan(Issue issue, int recus, int envoyes) { }
}
