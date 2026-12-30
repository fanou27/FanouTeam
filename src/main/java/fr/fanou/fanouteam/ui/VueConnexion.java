package fr.fanou.fanouteam.ui;

import static fr.fanou.fanouteam.ui.Outils.*;

import fr.fanou.fanouteam.config.CoffreJeton;
import fr.fanou.fanouteam.config.Reglages;
import fr.fanou.fanouteam.github.GitHubApi;
import java.io.IOException;
import java.util.function.Consumer;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Connexion à GitHub en HTTPS avec un jeton d'accès personnel. */
public final class VueConnexion extends StackPane {
    private static final int PHRASE_MIN = 8;
    private final Reglages reglages;
    private final CoffreJeton coffre;
    private final Fond fond;
    private final Consumer<Session> suite;
    private final VBox carte = new VBox(12);
    private final Label erreur = label("", "erreur");

    public VueConnexion(Reglages reglages, Fond fond, Consumer<Session> suite) {
        this.reglages = reglages;
        this.fond = fond;
        this.suite = suite;
        this.coffre = new CoffreJeton(reglages.dossier());
        getStyleClass().add("connexion");
        carte.getStyleClass().add("carte-connexion");
        carte.setMaxSize(470, USE_PREF_SIZE);
        carte.disableProperty().bind(fond.occupe());
        erreur.setWrapText(true);
        ProgressIndicator rond = new ProgressIndicator();
        rond.setMaxSize(44, 44);
        rond.visibleProperty().bind(fond.occupe());
        getChildren().addAll(carte, rond);
        if (coffre.existe()) phrase(); else jeton();
    }

    private void entete(String sousTitre) {
        erreur.setText("");
        visible(erreur, false);
        Label s = label(sousTitre, "discret");
        s.setWrapText(true);
        HBox h = new HBox(16, new Husky(64, false), new VBox(2, label("FanouTeam", "titre"), label("Projets en équipe sur GitHub", "discret")));
        h.setAlignment(Pos.CENTER_LEFT);
        carte.getChildren().setAll(h, s);
    }

    private void echec(Exception e) { dire(Fond.message(e)); }
    private void dire(String s) { erreur.setText(s); visible(erreur, true); }

    /** Première connexion : on colle le jeton. */
    private void jeton() {
        entete("GitHub ne prend plus le mot de passe pour Git : il faut un « jeton d'accès personnel (classic) » avec les droits repo et read:org.");
        PasswordField champ = new PasswordField();
        champ.setPromptText("ghp_…");
        PasswordField phrase = new PasswordField(), encore = new PasswordField();
        phrase.setPromptText("Phrase secrète (" + PHRASE_MIN + " caractères au moins)");
        encore.setPromptText("Phrase secrète, une deuxième fois");
        CheckBox garder = new CheckBox("Garder le jeton, chiffré, sur ce PC");
        VBox bloc = new VBox(8, phrase, encore);
        bloc.visibleProperty().bind(garder.selectedProperty());
        bloc.managedProperty().bind(garder.selectedProperty());
        Hyperlink page = new Hyperlink("Créer un jeton sur GitHub");
        page.setOnAction(e -> ouvrirPage());
        Button go = bouton("Se connecter", () -> {
            String j = champ.getText().strip();
            if (j.isEmpty()) { dire("Colle ton jeton GitHub."); return; }
            boolean g = garder.isSelected();
            if (g && phrase.getText().length() < PHRASE_MIN) { dire("La phrase secrète doit faire au moins " + PHRASE_MIN + " caractères."); return; }
            if (g && !phrase.getText().equals(encore.getText())) { dire("Les deux phrases secrètes sont différentes."); return; }
            char[] ph = phrase.getText().toCharArray();
            fond.lancer("Connexion", () -> {
                Session s = Session.ouvrir(j);
                if (g) coffre.enregistrer(j, ph);
                return s;
            }, suite, this::echec);
        }, "principal");
        go.setDefaultButton(true);
        carte.getChildren().addAll(label("Jeton GitHub", "etiquette"), champ, page, garder, bloc, erreur, pied(go));
    }

    /** Connexions suivantes : la phrase secrète suffit. */
    private void phrase() {
        entete("Tape ta phrase secrète pour ouvrir le jeton enregistré sur ce PC.");
        PasswordField champ = new PasswordField();
        Button go = bouton("Ouvrir", () -> {
            char[] ph = champ.getText().toCharArray();
            fond.lancer("Connexion", () -> {
                String j = coffre.ouvrir(ph);
                if (j == null) throw new IOException("Phrase secrète fausse.");
                return Session.ouvrir(j);
            }, suite, this::echec);
        }, "principal");
        go.setDefaultButton(true);
        Hyperlink autre = new Hyperlink("Utiliser un autre jeton");
        autre.setOnAction(e -> {
            jeton();
        });
        carte.getChildren().addAll(label("Phrase secrète", "etiquette"), champ, autre, erreur, pied(go));
    }

    private static HBox pied(Button go) {
        HBox h = new HBox(go);
        h.setAlignment(Pos.CENTER_RIGHT);
        return h;
    }

    private void ouvrirPage() {
        ClipboardContent c = new ClipboardContent();
        c.putString(GitHubApi.PAGE_JETON);
        Clipboard.getSystemClipboard().setContent(c);
        Navigateur.ouvrir(GitHubApi.PAGE_JETON);
        dire("La page s'ouvre dans ton navigateur (son adresse est aussi dans le presse-papiers). Choisis une durée, crée le jeton, puis colle-le ici.");
    }
}
