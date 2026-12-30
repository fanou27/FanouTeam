package fr.fanou.fanouteam.ui;

import static fr.fanou.fanouteam.ui.Outils.*;

import fr.fanou.fanouteam.github.Modeles.*;
import java.util.List;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** Membres du projet et invitations. */
final class VueEquipe extends VBox {
    private final Contexte c;
    private final ListView<Membre> liste = new ListView<>();
    private final TextField login = new TextField();
    private final HBox inviter;
    private final Label note = label("", "discret");

    VueEquipe(Contexte c) {
        this.c = c;
        getStyleClass().add("panneau");
        setSpacing(12);
        login.setPromptText("identifiant GitHub du coéquipier");
        login.setPrefColumnCount(24);
        login.setOnAction(e -> inviter());
        Button b = bouton("Inviter", this::inviter, "principal");
        b.disableProperty().bind(login.textProperty().map(String::isBlank));
        inviter = new HBox(8, login, b);
        note.setWrapText(true);
        liste.setPlaceholder(label("Aucun membre à afficher.", "discret"));
        liste.setCellFactory(v -> new ListCell<>() {
            @Override protected void updateItem(Membre m, boolean vide) {
                super.updateItem(m, vide);
                if (vide || m == null) { setGraphic(null); return; }
                HBox h = new HBox(10, label(m.login(), "gras"), pastille(m.role(), m.invitation() ? "orange" : "gris"), ressort());
                h.setAlignment(Pos.CENTER_LEFT);
                boolean moi = m.login().equals(c.session().compte().login());
                if (c.depot().admin() && !moi && !m.login().equals(c.depot().proprietaire())) h.getChildren().add(bouton("Retirer", () -> retirer(m), "discret-bouton"));
                setGraphic(h);
            }
        });
        VBox.setVgrow(liste, Priority.ALWAYS);
        getChildren().addAll(inviter, note, liste);
    }

    void vider() { liste.getItems().clear(); login.clear(); }

    private void poser(List<Membre> l) { liste.getItems().setAll(l); }

    void charger() {
        Depot d = c.depot();
        if (d == null) return;
        visible(inviter, d.admin());
        note.setText(!d.admin() ? "Seul un administrateur du dépôt peut inviter ou retirer quelqu'un."
                : "La personne invitée reçoit un mail de GitHub ; elle peut aussi accepter depuis FanouTeam. Elle pourra lire et envoyer du code.");
        if (!d.ecriture()) { note.setText("Tu as un accès en lecture seule : GitHub ne montre pas la liste de l'équipe."); return; }
        c.travail("Lecture de l'équipe", () -> c.session().api().membres(d), this::poser);
    }

    private void inviter() {
        String l = login.getText().strip();
        Depot d = c.depot();
        if (l.isEmpty()) return;
        if (!Dialogues.confirmer(getScene().getWindow(), "Inviter « " + l + " » ?", "Cette personne pourra lire et modifier le dépôt " + d.nomComplet() + ".", "Envoyer l'invitation")) return;
        c.travail("Invitation", () -> { c.session().api().inviter(d, l); return c.session().api().membres(d); }, x -> {
            login.clear();
            c.dire("Invitation envoyée à " + l + ".");
            poser(x);
        });
    }

    private void retirer(Membre m) {
        Depot d = c.depot();
        if (!Dialogues.confirmer(getScene().getWindow(), "Retirer « " + m.login() + " » ?", "Cette personne n'aura plus accès au dépôt " + d.nomComplet() + ". Ses commits restent.", "Retirer")) return;
        c.travail("Retrait", () -> { c.session().api().retirer(d, m); return c.session().api().membres(d); }, this::poser);
    }
}
