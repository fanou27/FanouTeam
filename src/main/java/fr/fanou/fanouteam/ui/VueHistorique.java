package fr.fanou.fanouteam.ui;

import static fr.fanou.fanouteam.ui.Outils.*;

import fr.fanou.fanouteam.git.ModelesGit.Commit;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Les 300 derniers commits de la branche, et leur contenu. */
final class VueHistorique extends SplitPane {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());
    private final Contexte c;
    private final ListView<Commit> liste = new ListView<>();
    private final VueDiff diff = new VueDiff();

    VueHistorique(Contexte c) {
        this.c = c;
        liste.setPlaceholder(label("Pas encore de commit.", "discret"));
        liste.setCellFactory(v -> new ListCell<>() {
            { setPrefWidth(0); }
            @Override protected void updateItem(Commit k, boolean vide) {
                super.updateItem(k, vide);
                if (vide || k == null) { setGraphic(null); return; }
                Label t = label(k.titre(), "gras");
                t.setMinWidth(0);
                HBox l1 = new HBox(8, t, ressort());
                if (!k.envoye()) l1.getChildren().add(pastille("pas envoyé", "orange"));
                setGraphic(new VBox(2, l1, label(k.auteur() + " · " + DATE.format(k.date()) + " · " + k.court(), "discret")));
            }
        });
        liste.getSelectionModel().selectedItemProperty().addListener((o, a, k) -> {
            if (k == null) { diff.getItems().clear(); return; }
            var p = c.local();
            c.fond().lire(() -> p.detail(k), s -> { if (k.equals(liste.getSelectionModel().getSelectedItem())) diff.montrer(s); });
        });
        getItems().addAll(liste, diff);
        setDividerPositions(0.4);
    }

    void vider() { liste.getItems().clear(); }

    void afficher(List<Commit> l) {
        if (liste.getItems().equals(l)) return;
        liste.getItems().setAll(l);
        if (!l.isEmpty()) liste.getSelectionModel().select(0);
    }
}
