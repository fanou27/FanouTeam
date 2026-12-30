package fr.fanou.fanouteam.ui;

import fr.fanou.fanouteam.git.GitException;
import fr.fanou.fanouteam.github.GitHubException;
import java.io.IOException;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/** File d'attente des opérations longues : une seule à la fois, jamais dans le fil de l'interface. */
public final class Fond {
    private final ExecutorService fil = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "fanouteam");
        t.setDaemon(true);
        return t;
    });
    private final ReadOnlyBooleanWrapper occupe = new ReadOnlyBooleanWrapper();
    private final StringProperty texte = new SimpleStringProperty("");
    private int enCours; // modifié seulement dans le fil JavaFX

    public ReadOnlyBooleanProperty occupe() { return occupe.getReadOnlyProperty(); }
    public StringProperty texte() { return texte; }

    public <T> void lancer(String libelle, Callable<T> travail, Consumer<T> suite) {
        lancer(libelle, travail, suite, e -> Dialogues.erreur(null, message(e)));
    }

    public <T> void lancer(String libelle, Callable<T> travail, Consumer<T> suite, Consumer<Exception> echec) {
        enCours++;
        occupe.set(true);
        fil.submit(() -> {
            Platform.runLater(() -> texte.set(libelle + "…"));
            try {
                T r = travail.call();
                Platform.runLater(() -> { fini(""); suite.accept(r); });
            } catch (GitException | GitHubException | IOException | java.security.GeneralSecurityException e) {
                Platform.runLater(() -> { fini(libelle + " : échec"); echec.accept(e); });
            } catch (Throwable e) { // vrai bug : le husky s'en occupe
                Platform.runLater(() -> { fini(""); throw new IllegalStateException(e); });
            }
        });
    }

    /** Travail discret (surveillance) : ni barre de progression, ni message d'erreur. */
    public <T> void discret(Callable<T> travail, Consumer<T> suite) {
        if (!occupe.get()) lire(travail, suite);
    }

    /** Lecture locale rapide (afficher une différence) : passe toujours, à son tour dans la file. */
    public <T> void lire(Callable<T> travail, Consumer<T> suite) {
        fil.submit(() -> {
            try {
                T r = travail.call();
                Platform.runLater(() -> suite.accept(r));
            } catch (Exception e) {
                // hors ligne, projet déplacé… : on réessaiera au prochain tour
            }
        });
    }

    private void fini(String t) {
        occupe.set(--enCours > 0);
        texte.set(t);
    }

    static String message(Exception e) {
        if (e instanceof GitException || e instanceof GitHubException) return e.getMessage();
        if (e instanceof java.net.ConnectException || e instanceof java.net.UnknownHostException || e instanceof java.net.http.HttpTimeoutException) {
            return "GitHub est injoignable : vérifie la connexion Internet (ou le proxy).";
        }
        if (e instanceof java.nio.file.AccessDeniedException) return "Accès refusé au fichier : " + e.getMessage();
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    public void arreter() { fil.shutdown(); }
}
