package fr.fanou.fanouteam.ui;

import fr.fanou.fanouteam.git.ModelesGit.Bilan;
import fr.fanou.fanouteam.git.ModelesGit.Etat;
import fr.fanou.fanouteam.git.ProjetLocal;
import fr.fanou.fanouteam.github.Modeles.Depot;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Ce que les vues d'un projet peuvent demander à la fenêtre principale. */
interface Contexte {
    Session session();
    Fond fond();
    ProjetLocal local();
    Depot depot();
    Etat etat();
    boolean pushAuto();

    /** Relit l'état du projet sur le disque et met toutes les vues à jour. */
    void rafraichir();
    void dire(String message);

    /** Lance un travail Git sur le projet courant ; la suite est abandonnée si on a changé de projet entre-temps. */
    <T> void travail(String libelle, Callable<T> t, Consumer<T> suite);

    /** Après un commit : envoie si le push automatique est actif. */
    void apresCommit(String fait);
    void bilan(Bilan b, String debut);

    /** Demande confirmation si des fichiers ressemblent à des secrets. */
    boolean secretsAcceptes(List<String> chemins);
}
