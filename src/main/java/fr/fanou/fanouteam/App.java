package fr.fanou.fanouteam;

import fr.fanou.fanouteam.config.Reglages;
import fr.fanou.fanouteam.ui.Dialogues;
import fr.fanou.fanouteam.ui.FenetrePlantage;
import fr.fanou.fanouteam.ui.FenetrePrincipale;
import fr.fanou.fanouteam.ui.Fond;
import fr.fanou.fanouteam.ui.Session;
import fr.fanou.fanouteam.ui.VueConnexion;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

public final class App extends Application {
    public static final String VERSION = "1.0.0";
    private final Fond fond = new Fond();
    private final Reglages reglages = new Reglages();
    private Scene scene;
    private FenetrePrincipale principale;

    public static void demarrer(String[] args) { launch(App.class, args); }

    @Override public void start(Stage stage) {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> Platform.runLater(() -> FenetrePlantage.montrer(stage, e)));
        scene = new Scene(new StackPane(), 1240, 780);
        scene.getStylesheets().add(App.class.getResource("style.css").toExternalForm());
        stage.setTitle("FanouTeam");
        stage.getIcons().add(fr.fanou.fanouteam.ui.Husky.icone());
        stage.setMinWidth(980);
        stage.setMinHeight(620);
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> {
            if (fond.occupe().get() && !Dialogues.confirmer(stage, "Quitter ?",
                    "Une opération est en cours. Quitter maintenant peut l'interrompre.", "Quitter quand même")) e.consume();
        });
        connexion();
        stage.show();
    }

    private void connexion() {
        if (principale != null) principale.fermer();
        principale = null;
        poser(new VueConnexion(reglages, fond, this::ouvrir));
    }

    private void ouvrir(Session s) {
        principale = new FenetrePrincipale(s, reglages, fond, this::connexion);
        poser(principale);
    }

    private void poser(Parent p) { scene.setRoot(p); }

    @Override public void stop() { fond.arreter(); }
}
