package fr.fanou.fanouteam.ui;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** Petits composants partagés par les vues. */
final class Outils {
    private Outils() { }

    static Button bouton(String texte, Runnable action, String... styles) {
        Button b = new Button(texte);
        b.setOnAction(e -> action.run());
        b.getStyleClass().addAll(styles);
        b.setMinWidth(Region.USE_PREF_SIZE);
        return b;
    }

    static Label label(String texte, String... styles) {
        Label l = new Label(texte);
        l.getStyleClass().addAll(styles);
        return l;
    }

    static Label pastille(String texte, String style) {
        Label l = label(texte, "pastille", style);
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    static Region ressort() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    static void visible(Node n, boolean v) {
        n.setVisible(v);
        n.setManaged(v);
    }

    /** Affiche une différence Git : ajouts en vert, retraits en rouge. */
    static final class VueDiff extends ListView<String> {
        VueDiff() {
            getStyleClass().add("diff");
            setFocusTraversable(false);
            setCellFactory(v -> new ListCell<>() {
                @Override protected void updateItem(String s, boolean vide) {
                    super.updateItem(s, vide);
                    getStyleClass().removeAll("ajout", "retrait", "repere");
                    setText(vide ? null : s);
                    if (vide || s == null) return;
                    if (s.startsWith("@@") || s.startsWith("diff --git") || s.startsWith("+++") || s.startsWith("---")) getStyleClass().add("repere");
                    else if (s.startsWith("+")) getStyleClass().add("ajout");
                    else if (s.startsWith("-")) getStyleClass().add("retrait");
                }
            });
        }

        void montrer(String texte) {
            getItems().setAll(texte.lines().map(l -> l.replace("\t", "    ")).toList());
            scrollTo(0);
        }
    }
}
