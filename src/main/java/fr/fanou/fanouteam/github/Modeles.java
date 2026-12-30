package fr.fanou.fanouteam.github;

import java.util.List;

/** Données renvoyées par GitHub, réduites à ce que l'application affiche. */
public final class Modeles {
    private Modeles() { }

    public record Compte(long id, String login, String nom) {
        /** Adresse « noreply » de GitHub : relie les commits au compte sans publier l'adresse personnelle. */
        public String emailPrive() { return id + "+" + login + "@users.noreply.github.com"; }
    }

    public record Depot(String proprietaire, String nom, String description, boolean prive,
                        String urlClone, String urlWeb, String brancheDefaut, boolean ecriture, boolean admin, boolean organisation) {
        public String nomComplet() { return proprietaire + "/" + nom; }
    }

    public record Membre(String login, String role, boolean invitation) { }

    public record Invitation(long id, String depot, String par) { }

    public enum Colonne { A_FAIRE, EN_COURS, TERMINE }

    public record Tache(int numero, String titre, String texte, List<String> responsables, Colonne etat, String url) { }
}
