package fr.fanou.fanouteam.ui;

import fr.fanou.fanouteam.App;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

public final class Dialogues {
    static final ButtonType FERMER = new ButtonType("Fermer", ButtonBar.ButtonData.CANCEL_CLOSE);

    private Dialogues() { }

    private static Window fenetre(Window w) {
        return w != null ? w : Window.getWindows().stream().filter(Window::isFocused).findFirst()
                .orElseGet(() -> Window.getWindows().isEmpty() ? null : Window.getWindows().get(0));
    }

    static void habiller(Dialog<?> d, Window w) {
        d.initOwner(fenetre(w));
        DialogPane p = d.getDialogPane();
        p.getStylesheets().add(App.class.getResource("style.css").toExternalForm());
        p.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        p.setPrefWidth(520);
    }

    private static Alert alerte(Window w, Alert.AlertType type, String titre, String texte) {
        Alert a = new Alert(type);
        habiller(a, w);
        a.setTitle("FanouTeam");
        a.setHeaderText(titre);
        a.setContentText(texte);
        return a;
    }

    public static void erreur(Window w, String texte) { alerte(w, Alert.AlertType.WARNING, "Ça n'a pas marché", texte).showAndWait(); }

    public static void info(Window w, String titre, String texte) { alerte(w, Alert.AlertType.INFORMATION, titre, texte).showAndWait(); }

    /** Le bouton par défaut est « Annuler » : on ne confirme pas par accident avec Entrée. */
    public static boolean confirmer(Window w, String titre, String texte, String action) {
        Alert a = alerte(w, Alert.AlertType.CONFIRMATION, titre, texte);
        ButtonType oui = new ButtonType(action, ButtonBar.ButtonData.OTHER);
        a.getButtonTypes().setAll(oui, new ButtonType("Annuler", ButtonBar.ButtonData.CANCEL_CLOSE));
        return a.showAndWait().filter(b -> b == oui).isPresent();
    }

    /** Formulaire : paires étiquette, champ. @return vrai si validé. */
    public static boolean formulaire(Window w, String titre, String action, javafx.beans.value.ObservableValue<Boolean> invalide, Object... champs) {
        Dialog<ButtonType> d = new Dialog<>();
        habiller(d, w);
        d.setTitle("FanouTeam");
        d.setHeaderText(titre);
        GridPane g = new GridPane(12, 10);
        g.setPadding(new Insets(6));
        for (int i = 0; i < champs.length; i += 2) {
            Label l = new Label((String) champs[i]);
            l.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            Node n = (Node) champs[i + 1];
            l.setLabelFor(n);
            GridPane.setHgrow(n, Priority.ALWAYS);
            g.addRow(i / 2, l, n);
        }
        d.getDialogPane().setContent(g);
        ButtonType ok = new ButtonType(action, ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().setAll(ok, new ButtonType("Annuler", ButtonBar.ButtonData.CANCEL_CLOSE));
        if (invalide != null) d.getDialogPane().lookupButton(ok).disableProperty().bind(invalide);
        d.setOnShown(e -> ((Node) champs[1]).requestFocus());
        Optional<ButtonType> r = d.showAndWait();
        return r.isPresent() && r.get() == ok;
    }

    public static void aPropos(Window w) {
        Dialog<ButtonType> d = new Dialog<>();
        habiller(d, w);
        d.setTitle("À propos de FanouTeam");
        Label nom = new Label("FanouTeam " + App.VERSION);
        nom.getStyleClass().add("titre");
        Label t = new Label("Gérer ses projets en équipe sur GitHub.\n\nStéphane ALONSO « Fanou »\naidé par l'IA Claude (Anthropic) : une partie du code a été générée par IA.\n\n"
                + "Bibliothèques : JavaFX, Eclipse JGit, Gson.");
        t.setWrapText(true);
        HBox h = new HBox(20, new Husky(110, false), new VBox(8, nom, t));
        HBox.setHgrow(h.getChildren().get(1), Priority.ALWAYS);
        d.getDialogPane().setContent(h);
        d.getDialogPane().getButtonTypes().add(FERMER);
        d.showAndWait();
    }

    static TextArea zone(String texte, int lignes) {
        TextArea a = new TextArea(texte);
        a.setPrefRowCount(lignes);
        a.setWrapText(true);
        return a;
    }
}
