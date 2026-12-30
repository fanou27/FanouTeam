package fr.fanou.fanouteam.ui;

import static fr.fanou.fanouteam.ui.Outils.*;

import fr.fanou.fanouteam.github.Modeles.*;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Tableau des tâches. Chaque tâche est une « issue » GitHub : l'équipe la voit aussi sur le site. */
final class VueTaches extends VBox {
    private static final Map<Colonne, String> NOMS = Map.of(Colonne.A_FAIRE, "À faire", Colonne.EN_COURS, "En cours", Colonne.TERMINE, "Terminé");
    private static final String PERSONNE = "(personne)";
    private final Contexte c;
    private final Map<Colonne, ListView<Tache>> listes = new EnumMap<>(Colonne.class);
    private final Map<Colonne, Label> titres = new EnumMap<>(Colonne.class);
    private Tache glissee;

    VueTaches(Contexte c) {
        this.c = c;
        getStyleClass().add("panneau");
        setSpacing(12);
        HBox colonnes = new HBox(14);
        VBox.setVgrow(colonnes, Priority.ALWAYS);
        for (Colonne k : Colonne.values()) {
            ListView<Tache> l = new ListView<>();
            l.getStyleClass().add("cartes");
            l.setPlaceholder(label(k == Colonne.A_FAIRE ? "Rien à faire pour l'instant." : "Glisse une tâche ici.", "discret"));
            l.setCellFactory(v -> new Cellule());
            l.setOnDragOver(e -> { if (glissee != null && glissee.etat() != k) e.acceptTransferModes(TransferMode.MOVE); e.consume(); });
            l.setOnDragDropped(e -> { Tache t = glissee; e.setDropCompleted(t != null); e.consume(); if (t != null) deplacer(t, k); });
            VBox.setVgrow(l, Priority.ALWAYS);
            Label t = label(NOMS.get(k), "gras");
            VBox b = new VBox(8, t, l);
            HBox.setHgrow(b, Priority.ALWAYS);
            b.setPrefWidth(200);
            listes.put(k, l);
            titres.put(k, t);
            colonnes.getChildren().add(b);
        }
        Label aide = label("Double-clic pour modifier, glisser pour changer de colonne.", "discret");
        HBox haut = new HBox(10, bouton("Nouvelle tâche…", () -> editer(null), "principal"), bouton("Actualiser", this::charger), ressort(), aide);
        haut.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        getChildren().addAll(haut, colonnes);
    }

    void vider() { poser(List.of()); }

    private void poser(List<Tache> tout) {
        for (Colonne k : Colonne.values()) {
            List<Tache> l = tout.stream().filter(t -> t.etat() == k).toList();
            listes.get(k).getItems().setAll(l);
            titres.get(k).setText(NOMS.get(k) + "  " + l.size());
        }
    }

    void charger() {
        Depot d = c.depot();
        if (d != null) c.travail("Lecture des tâches", () -> c.session().api().taches(d), this::poser);
    }

    private void deplacer(Tache t, Colonne vers) {
        Depot d = c.depot();
        c.travail("Déplacement de la tâche", () -> {
            c.session().api().deplacer(d, t, vers);
            return c.session().api().taches(d);
        }, this::poser);
    }

    private void editer(Tache t) {
        Depot d = c.depot();
        c.travail("Lecture de l'équipe", () -> {
            List<String> l = new ArrayList<>(List.of(PERSONNE));
            try {
                c.session().api().membres(d).stream().filter(m -> !m.invitation()).forEach(m -> l.add(m.login()));
            } catch (fr.fanou.fanouteam.github.GitHubException e) {
                l.add(c.session().compte().login()); // sans droit d'écriture, GitHub cache la liste
            }
            return l;
        }, membres -> {
            TextField titre = new TextField(t == null ? "" : t.titre());
            TextArea texte = Dialogues.zone(t == null ? "" : t.texte(), 6);
            ComboBox<String> qui = new ComboBox<>();
            qui.getItems().setAll(membres);
            String actuel = t == null || t.responsables().isEmpty() ? PERSONNE : t.responsables().get(0);
            if (!qui.getItems().contains(actuel)) qui.getItems().add(actuel);
            qui.setValue(actuel);
            if (!Dialogues.formulaire(getScene().getWindow(), t == null ? "Nouvelle tâche" : "Tâche n° " + t.numero(), t == null ? "Créer" : "Enregistrer",
                    titre.textProperty().map(String::isBlank), "Titre", titre, "Description", texte, "Responsable", qui)) return;
            String r = PERSONNE.equals(qui.getValue()) ? "" : qui.getValue();
            c.travail("Enregistrement de la tâche", () -> {
                var api = c.session().api();
                if (t == null) api.creerTache(d, titre.getText().strip(), texte.getText(), r);
                else api.modifierTache(d, t, titre.getText().strip(), texte.getText(), r);
                return api.taches(d);
            }, this::poser);
        });
    }

    private final class Cellule extends ListCell<Tache> {
        Cellule() {
            setPrefWidth(0);
            setOnMouseClicked(e -> { if (e.getClickCount() == 2 && getItem() != null) editer(getItem()); });
            setOnDragDetected(e -> {
                if (getItem() == null) return;
                glissee = getItem();
                ClipboardContent k = new ClipboardContent();
                k.putString("#" + getItem().numero());
                startDragAndDrop(TransferMode.MOVE).setContent(k);
                e.consume();
            });
            setOnDragDone(e -> glissee = null);
        }

        @Override protected void updateItem(Tache t, boolean vide) {
            super.updateItem(t, vide);
            setContextMenu(null);
            if (vide || t == null) { setGraphic(null); return; }
            Label titre = label(t.titre(), "gras");
            titre.setWrapText(true);
            VBox b = new VBox(4, titre, label("n° " + t.numero() + (t.responsables().isEmpty() ? "" : " · " + String.join(", ", t.responsables())), "discret"));
            b.getStyleClass().add("carte");
            setGraphic(b);
            ContextMenu m = new ContextMenu();
            for (Colonne k : Colonne.values()) {
                if (k == t.etat()) continue;
                MenuItem i = new MenuItem("Passer en « " + NOMS.get(k) + " »");
                i.setOnAction(e -> deplacer(t, k));
                m.getItems().add(i);
            }
            MenuItem web = new MenuItem("Voir sur GitHub (commentaires)");
            web.setOnAction(e -> Navigateur.ouvrir(t.url()));
            m.getItems().add(web);
            setContextMenu(m);
        }
    }
}
