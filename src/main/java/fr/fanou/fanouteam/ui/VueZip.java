package fr.fanou.fanouteam.ui;

import static fr.fanou.fanouteam.ui.Outils.*;

import fr.fanou.fanouteam.git.ModelesGit.Fichier;
import fr.fanou.fanouteam.zip.ImportZip;
import fr.fanou.fanouteam.zip.ImportZip.*;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

/** Ajout de sources venues d'un ZIP : aperçu, copie, commit et envoi. */
final class VueZip extends VBox {
    private final Contexte c;
    private final Label depose = label("Dépose un fichier ZIP ici", "gras");
    private final TextField dossier = new TextField();
    private final CheckBox racine = new CheckBox("Enlever le dossier qui contient tout le ZIP");
    private final CheckBox fabriques = new CheckBox("Laisser de côté target, node_modules, .idea…");
    private final CheckBox remplacer = new CheckBox("Remplacer : supprimer du projet ce qui n'est plus dans le ZIP");
    private final ListView<Ligne> liste = new ListView<>();
    private final Label resume = label("", "gras");
    private final TextField message = new TextField();
    private final Button importer = bouton("", () -> importer(true), "principal");
    private final Button sansCommit = bouton("Copier sans commit", () -> importer(false));
    private final HBox bas;
    private Path zip;
    private Plan plan;
    private Path dernierDossier;

    VueZip(Contexte c) {
        this.c = c;
        getStyleClass().add("panneau");
        setSpacing(12);
        racine.setSelected(true);
        fabriques.setSelected(true);
        dossier.setPromptText("racine du projet");
        dossier.setPrefColumnCount(18);
        message.setPromptText("Commentaire du commit");
        HBox.setHgrow(message, Priority.ALWAYS);

        VBox zone = new VBox(8, depose, label("ou", "discret"), bouton("Choisir un ZIP…", this::choisir));
        zone.setAlignment(Pos.CENTER);
        zone.getStyleClass().add("depot-zip");
        zone.setOnDragOver(e -> { if (zipDe(e.getDragboard().getFiles()) != null) e.acceptTransferModes(TransferMode.COPY); e.consume(); });
        zone.setOnDragDropped(e -> {
            File f = zipDe(e.getDragboard().getFiles());
            e.setDropCompleted(f != null);
            e.consume();
            if (f != null) prendre(f.toPath());
        });

        for (CheckBox b : List.of(racine, fabriques, remplacer)) {
            b.setMnemonicParsing(false); // sinon le _ de node_modules disparaît
            b.setOnAction(e -> analyser());
        }
        dossier.setOnAction(e -> analyser());
        dossier.focusedProperty().addListener((o, a, f) -> { if (!f) analyser(); });
        HBox dest = new HBox(8, new Label("Copier dans"), dossier);
        dest.setAlignment(Pos.CENTER_LEFT);
        VBox options = new VBox(8, dest, racine, fabriques, remplacer);
        HBox haut = new HBox(24, zone, options);
        haut.setMinHeight(USE_PREF_SIZE);
        HBox.setHgrow(zone, Priority.ALWAYS);

        liste.setPlaceholder(label("L'aperçu des changements s'affiche ici avant toute copie.", "discret"));
        liste.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(Ligne l, boolean vide) {
                super.updateItem(l, vide);
                if (vide || l == null) { setGraphic(null); return; }
                HBox h = new HBox(10, pastille(l.action().libelle, switch (l.action()) {
                    case AJOUT -> "vert"; case REMPLACE -> "bleu"; case SUPPRIME -> "rouge"; case IDENTIQUE, IGNORE -> "gris";
                }), new Label(l.chemin()));
                h.setAlignment(Pos.CENTER_LEFT);
                setGraphic(h);
            }
        });
        VBox.setVgrow(liste, Priority.ALWAYS);
        message.textProperty().addListener((o, a, b) -> boutons());
        bas = new HBox(8, message, sansCommit, importer);
        bas.setMinHeight(USE_PREF_SIZE);
        getChildren().addAll(haut, resume, liste, bas);
        boutons();
    }

    private static File zipDe(List<File> l) {
        return l != null && l.size() == 1 && l.get(0).getName().toLowerCase().endsWith(".zip") ? l.get(0) : null;
    }

    private void choisir() {
        FileChooser f = new FileChooser();
        f.setTitle("Choisir un ZIP de sources");
        f.getExtensionFilters().add(new FileChooser.ExtensionFilter("Archives ZIP", "*.zip", "*.ZIP"));
        if (dernierDossier != null && dernierDossier.toFile().isDirectory()) f.setInitialDirectory(dernierDossier.toFile());
        File z = f.showOpenDialog(getScene().getWindow());
        if (z != null) prendre(z.toPath());
    }

    void prendre(Path z) {
        zip = z;
        dernierDossier = z.toAbsolutePath().getParent();
        depose.setText(z.getFileName().toString());
        message.setText("Import de " + z.getFileName());
        analyser();
    }

    void vider() {
        zip = null;
        depose.setText("Dépose un fichier ZIP ici");
        dossier.clear();
        remplacer.setSelected(false);
        message.clear();
        poser(null);
    }

    private void poser(Plan p) {
        plan = p;
        if (p == null) {
            liste.getItems().clear();
            resume.setText("");
        } else {
            liste.getItems().setAll(p.lignes());
            liste.scrollTo(0);
            StringBuilder s = new StringBuilder();
            for (Action a : List.of(Action.AJOUT, Action.REMPLACE, Action.SUPPRIME, Action.IDENTIQUE, Action.IGNORE)) {
                long n = p.nombre(a);
                if (n > 0) s.append(s.isEmpty() ? "" : "   ·   ").append(n).append(' ').append(n < 2 ? a.libelle : a == Action.AJOUT ? "nouveaux" : a.libelle + "s");
            }
            resume.setText(p.rien() ? "Rien à importer : le projet contient déjà tout ce ZIP." : s.toString());
        }
        boutons();
    }

    private void analyser() {
        if (zip == null || c.local() == null) return;
        poser(null);
        Path z = zip;
        var p = c.local();
        Options o = new Options(dossier.getText().strip(), racine.isSelected(), remplacer.isSelected(), fabriques.isSelected());
        c.travail("Lecture du ZIP", () -> ImportZip.analyser(z, p, o), x -> { if (z.equals(zip)) poser(x); });
    }

    private void boutons() {
        boolean non = plan == null || plan.rien() || c.etat() == null || c.etat().fusionEnCours();
        importer.setText(c.pushAuto() ? "Importer, commit et envoi" : "Importer et commit");
        importer.setDisable(non || message.getText().isBlank());
        sansCommit.setDisable(non);
    }

    void reglagesChanges() { boutons(); }

    private void importer(boolean commit) {
        Plan pl = plan;
        var p = c.local();
        long s = pl.nombre(Action.SUPPRIME);
        if (s > 0 && !Dialogues.confirmer(getScene().getWindow(), "Supprimer " + s + (s > 1 ? " fichiers" : " fichier") + " du projet ?",
                "Le mode « Remplacer » retire les fichiers absents du ZIP (en rouge dans l'aperçu). Leurs anciennes versions restent dans l'historique Git.", "Importer et supprimer")) return;
        Set<String> touches = pl.lignes().stream().filter(l -> l.action() != Action.IGNORE && l.action() != Action.IDENTIQUE).map(Ligne::chemin).collect(Collectors.toSet());
        if (commit && !c.secretsAcceptes(pl.lignes().stream().filter(l -> l.action() == Action.AJOUT || l.action() == Action.REMPLACE).map(Ligne::chemin).toList())) return;
        String m = message.getText();
        c.travail("Import du ZIP", () -> {
            Path sac = ImportZip.appliquer(pl, p);
            boolean fait = false;
            if (commit) {
                // Ce que .gitignore écarte n'apparaît pas dans l'état : ce n'est donc pas envoyé.
                List<Fichier> l = p.etat().fichiers().stream().filter(f -> touches.contains(f.chemin())).toList();
                if (!l.isEmpty()) { p.commit(l, m); fait = true; }
            }
            return new Object[] {sac, fait};
        }, r -> {
            vider();
            String fin = r[0] == null ? "" : " Tes versions sans commit sont dans la corbeille (menu ☰).";
            if ((boolean) r[1]) c.apresCommit("ZIP importé et commit fait." + fin);
            else { c.dire("ZIP importé." + (commit ? " Rien à mettre dans un commit." : "") + fin); c.rafraichir(); }
        });
    }
}
