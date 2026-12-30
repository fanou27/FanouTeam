package fr.fanou.fanouteam.ui;

import java.io.PrintWriter;
import java.io.StringWriter;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/** « Oups... y'a comme un bug ! » */
public final class FenetrePlantage {
    private static boolean ouverte; // un bug en rafale n'ouvre qu'une fenêtre

    private FenetrePlantage() { }

    public static void montrer(Window w, Throwable e) {
        e.printStackTrace();
        if (ouverte) return;
        ouverte = true;
        try {
            StringWriter s = new StringWriter();
            e.printStackTrace(new PrintWriter(s));
            Dialog<ButtonType> d = new Dialog<>();
            Dialogues.habiller(d, w != null && w.isShowing() ? w : null);
            d.setTitle("FanouTeam");
            Label t = new Label("Oups... y'a comme un bug !");
            t.getStyleClass().add("titre");
            Label x = new Label("Tes fichiers et tes commits sont toujours sur le disque. Copie le détail ci-dessous pour signaler le problème.");
            x.setWrapText(true);
            x.setMaxWidth(380);
            TextArea detail = new TextArea(s.toString());
            detail.setEditable(false);
            detail.getStyleClass().add("mono");
            d.getDialogPane().setContent(new VBox(14, new HBox(18, new Husky(110, true), new VBox(10, t, x)), detail));
            ButtonType copier = new ButtonType("Copier le détail", javafx.scene.control.ButtonBar.ButtonData.LEFT);
            d.getDialogPane().getButtonTypes().addAll(copier, Dialogues.FERMER);
            d.getDialogPane().lookupButton(copier).addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
                ClipboardContent c = new ClipboardContent();
                c.putString(s.toString());
                Clipboard.getSystemClipboard().setContent(c);
                ev.consume();
            });
            d.showAndWait();
        } finally {
            ouverte = false;
        }
    }
}
