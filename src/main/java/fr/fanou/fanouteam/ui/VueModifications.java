package fr.fanou.fanouteam.ui;

import static fr.fanou.fanouteam.ui.Outils.*;

import fr.fanou.fanouteam.git.ModelesGit.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Fichiers modifiés, différences, commentaire et commit ; règlement des conflits. */
final class VueModifications extends BorderPane {
    private final Contexte c;
    private final ListView<Fichier> liste = new ListView<>();
    private final Set<String> decoches = new HashSet<>();
    private final VueDiff diff = new VueDiff();
    private final TextField titre = new TextField();
    private final TextArea details = Dialogues.zone("", 3);
    private final CheckBox tout = new CheckBox();
    private final Button commit = bouton("", this::commit, "principal");
    private final Button annuler = bouton("Annuler les fichiers cochés", this::annuler, "discret-bouton");
    private final Label texteFusion = label("", "gras");
    private final HBox choixConflit;
    private final VBox bandeau;

    VueModifications(Contexte c) {
        this.c = c;
        titre.setPromptText("Commentaire du commit : qu'as-tu fait ?");
        details.setPromptText("Détails (facultatif)");
        titre.textProperty().addListener((o, a, b) -> boutons());

        liste.setPlaceholder(label("Aucun fichier modifié.", "discret"));
        liste.setCellFactory(v -> new Cellule());
        liste.getSelectionModel().selectedItemProperty().addListener((o, a, f) -> montrer(f));

        tout.setOnAction(e -> {
            decoches.clear();
            if (!tout.isSelected()) liste.getItems().forEach(f -> decoches.add(f.chemin()));
            liste.refresh();
            boutons();
        });

        choixConflit = new HBox(8,
                bouton("Garder ma version", () -> regler(1)),
                bouton("Prendre celle de l'équipe", () -> regler(2)),
                bouton("Ouvrir le fichier", () -> { if (choisi() != null) Navigateur.ouvrir(c.local().racine().resolve(choisi().chemin())); }),
                bouton("C'est corrigé à la main", () -> regler(3)));
        texteFusion.setWrapText(true);
        bandeau = new VBox(8, texteFusion, new HBox(8, choixConflit, ressort(), bouton("Abandonner la fusion", this::abandonner, "danger")));
        bandeau.getStyleClass().add("bandeau");

        HBox haut = new HBox(8, tout, ressort(), annuler);
        haut.setAlignment(Pos.CENTER_LEFT);
        Label raccourci = label("Ctrl + Entrée", "discret");
        HBox bas = new HBox(10, ressort(), raccourci, commit);
        bas.setAlignment(Pos.CENTER_RIGHT);
        VBox gauche = new VBox(10, haut, liste, titre, details, bas);
        gauche.getStyleClass().add("panneau");
        gauche.setMinWidth(340);
        VBox.setVgrow(liste, Priority.ALWAYS);
        details.setMinHeight(70);
        SplitPane s = new SplitPane(gauche, diff);
        s.setOrientation(Orientation.HORIZONTAL);
        s.setDividerPositions(0.42);
        setTop(bandeau);
        setCenter(s);
        addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (new KeyCodeCombination(KeyCode.ENTER, KeyCombination.SHORTCUT_DOWN).match(e) && !commit.isDisabled()) { commit(); e.consume(); }
        });
    }

    private Fichier choisi() { return liste.getSelectionModel().getSelectedItem(); }
    private List<Fichier> coches() { return liste.getItems().stream().filter(f -> !decoches.contains(f.chemin())).toList(); }

    void vider() {
        decoches.clear();
        titre.clear();
        details.clear();
        liste.getItems().clear();
        diff.getItems().clear();
    }

    void afficher() {
        Etat e = c.etat();
        Fichier avant = choisi();
        if (!liste.getItems().equals(e.fichiers())) liste.getItems().setAll(e.fichiers());
        Set<String> la = new HashSet<>();
        e.fichiers().forEach(f -> la.add(f.chemin()));
        decoches.retainAll(la);
        Fichier apres = avant == null ? null : e.fichiers().stream().filter(f -> f.chemin().equals(avant.chemin())).findFirst().orElse(null);
        if (apres != null) { liste.getSelectionModel().select(apres); montrer(apres); }
        else if (!e.fichiers().isEmpty()) liste.getSelectionModel().select(0);
        else diff.getItems().clear();

        visible(bandeau, e.fusionEnCours());
        visible(choixConflit, e.conflits());
        if (e.fusionEnCours()) {
            long n = e.fichiers().stream().filter(f -> f.type() == Type.CONFLIT).count();
            texteFusion.setText(e.conflits()
                    ? "Conflit : " + n + (n > 1 ? " fichiers ont été modifiés" : " fichier a été modifié") + " des deux côtés. Choisis une version, ou corrige le fichier à la main."
                    : "Tous les conflits sont réglés. Fais le commit pour terminer la fusion.");
            if (titre.getText().isBlank() && e.messageFusion() != null) titre.setText(e.messageFusion());
        }
        boutons();
    }

    private void boutons() {
        Etat e = c.etat();
        if (e == null) return;
        int n = coches().size(), total = liste.getItems().size();
        tout.setText(total == 0 ? "Aucun fichier" : n + " / " + total + (total > 1 ? " fichiers" : " fichier"));
        tout.setIndeterminate(n > 0 && n < total);
        tout.setSelected(total > 0 && n == total);
        tout.setDisable(total == 0 || e.fusionEnCours());
        annuler.setDisable(n == 0 || e.fusionEnCours());
        commit.setText(e.fusionEnCours() ? "Terminer la fusion" : c.pushAuto() ? "Commit et envoi" : "Commit");
        commit.setDisable(titre.getText().isBlank() || e.conflits() || (n == 0 && !e.fusionEnCours()));
    }

    void reglagesChanges() { boutons(); }

    private void montrer(Fichier f) {
        if (f == null) { diff.getItems().clear(); return; }
        var p = c.local();
        c.fond().lire(() -> p.difference(f), s -> { if (f.equals(choisi())) diff.montrer(s); });
    }

    private void commit() {
        Etat e = c.etat();
        List<Fichier> choix = e.fusionEnCours() ? e.fichiers().stream().toList() : coches();
        if (!c.secretsAcceptes(choix.stream().filter(f -> f.type() != Type.SUPPRIME).map(Fichier::chemin).toList())) return;
        String m = titre.getText().strip() + (details.getText().isBlank() ? "" : "\n\n" + details.getText().strip());
        var p = c.local();
        c.travail("Commit", () -> { p.commit(choix, m); return null; }, x -> {
            titre.clear();
            details.clear();
            c.apresCommit("Commit fait.");
        });
    }

    private void annuler() {
        List<Fichier> l = coches();
        if (l.isEmpty()) return;
        if (c.etat().fusionEnCours()) { c.dire("Termine ou abandonne d'abord la fusion."); return; }
        if (!Dialogues.confirmer(getScene().getWindow(), "Annuler " + l.size() + (l.size() > 1 ? " fichiers ?" : " fichier ?"),
                "Les fichiers cochés reviennent à leur dernier commit ; les nouveaux sont retirés du projet.\nUne copie est gardée dans la corbeille de FanouTeam (menu ☰).", "Annuler ces modifications")) return;
        var p = c.local();
        c.travail("Annulation", () -> { p.annuler(l); return null; }, x -> { c.dire("Modifications annulées, copie gardée dans la corbeille."); c.rafraichir(); });
    }

    private void regler(int choix) {
        Fichier f = choisi();
        if (f == null || f.type() != Type.CONFLIT) { c.dire("Choisis dans la liste un fichier en conflit."); return; }
        var p = c.local();
        c.travail("Conflit", () -> {
            if (choix == 3) p.marquerRegle(f); else p.garder(f, choix == 1);
            return null;
        }, x -> { c.dire("« " + f.chemin() + " » est réglé."); c.rafraichir(); });
    }

    private void abandonner() {
        if (!Dialogues.confirmer(getScene().getWindow(), "Abandonner la fusion ?",
                "Le projet revient à ton dernier commit. Le travail de l'équipe reste sur GitHub : tu pourras refaire la fusion.", "Abandonner")) return;
        var p = c.local();
        c.travail("Abandon de la fusion", () -> { p.abandonnerFusion(); return null; }, x -> { titre.clear(); c.rafraichir(); });
    }

    private void ignorer(String motif) {
        Path f = c.local().racine().resolve(".gitignore");
        c.travail("Ajout à .gitignore", () -> {
            String s = Files.exists(f) ? Files.readString(f) : "";
            if (s.lines().noneMatch(motif::equals)) {
                Files.writeString(f, s + (s.isEmpty() || s.endsWith("\n") ? "" : "\n") + motif + "\n", StandardCharsets.UTF_8);
            }
            return null;
        }, x -> c.rafraichir());
    }

    private final class Cellule extends ListCell<Fichier> {
        private final CheckBox coche = new CheckBox();
        private final Label nom = new Label();
        private final Label type = pastille("", "neutre");
        private final HBox boite = new HBox(8, coche, nom, ressort(), type);

        Cellule() {
            boite.setAlignment(Pos.CENTER_LEFT);
            nom.setTextOverrun(javafx.scene.control.OverrunStyle.CENTER_ELLIPSIS);
            nom.setMinWidth(0);
            setPrefWidth(0);
            coche.setOnAction(e -> {
                if (coche.isSelected()) decoches.remove(getItem().chemin()); else decoches.add(getItem().chemin());
                boutons();
            });
        }

        @Override protected void updateItem(Fichier f, boolean vide) {
            super.updateItem(f, vide);
            setContextMenu(null);
            setGraphic(vide || f == null ? null : boite);
            if (vide || f == null) return;
            nom.setText(f.chemin());
            coche.setSelected(!decoches.contains(f.chemin()));
            coche.setDisable(c.etat().fusionEnCours());
            type.setText(f.type().libelle);
            type.getStyleClass().setAll("label", "pastille", switch (f.type()) {
                case NOUVEAU -> "vert"; case MODIFIE -> "bleu"; case SUPPRIME -> "gris"; case CONFLIT -> "rouge";
            });
            ContextMenu m = new ContextMenu();
            MenuItem ouvrir = new MenuItem("Ouvrir");
            ouvrir.setOnAction(e -> Navigateur.ouvrir(c.local().racine().resolve(f.chemin())));
            m.getItems().add(ouvrir);
            if (f.type() == Type.NOUVEAU) {
                MenuItem i = new MenuItem("Ne jamais envoyer ce fichier (.gitignore)");
                i.setOnAction(e -> ignorer("/" + f.chemin()));
                m.getItems().add(i);
                int k = f.chemin().lastIndexOf('/');
                if (k > 0) {
                    String d = "/" + f.chemin().substring(0, k + 1);
                    MenuItem j = new MenuItem("Ne jamais envoyer le dossier " + d);
                    j.setOnAction(e -> ignorer(d));
                    m.getItems().add(j);
                }
            }
            setContextMenu(m);
        }
    }
}
