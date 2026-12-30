package fr.fanou.fanouteam.ui;

import static fr.fanou.fanouteam.ui.Outils.*;

import fr.fanou.fanouteam.config.CoffreJeton;
import fr.fanou.fanouteam.config.Reglages;
import fr.fanou.fanouteam.git.GitException;
import fr.fanou.fanouteam.git.ModelesGit.*;
import fr.fanou.fanouteam.git.ProjetLocal;
import fr.fanou.fanouteam.github.Modeles.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.util.Duration;

/** Liste des projets à gauche, projet ouvert à droite. */
public final class FenetrePrincipale extends BorderPane implements Contexte {
    /** Un dépôt GitHub et, s'il est cloné, son dossier local. */
    record Element(Depot depot, Path dossier) { }

    private static final Pattern SECRET = Pattern.compile(
            "(?i)(^|.*/)(\\.env(\\..+)?|id_(rsa|dsa|ecdsa|ed25519)|.*\\.(pem|key|p12|pfx|jks|keystore|kdbx)|credentials(\\.json)?|\\.netrc|\\.git-credentials)$");

    private final Session session;
    private final Reglages reglages;
    private final Fond fond;
    private final Runnable deconnecter;

    private final ObservableList<Element> elements = FXCollections.observableArrayList();
    private final FilteredList<Element> filtres = new FilteredList<>(elements);
    private final ListView<Element> liste = new ListView<>(filtres);
    private final Label espace = label("", "discret");
    private final Button invitations = bouton("", this::voirInvitations, "invitations");
    private List<Invitation> recues = List.of();

    private final StackPane centre = new StackPane();
    private final BorderPane projet = new BorderPane();
    private final Label nom = label("", "titre");
    private final Label description = label("", "discret");
    private final ComboBox<String> branches = new ComboBox<>();
    private final Button recevoir = bouton("", this::recevoir);
    private final Button envoyer = bouton("", this::envoyer, "principal");
    private final CheckBox pushAuto = new CheckBox("Push automatique");
    private final TabPane onglets = new TabPane();
    private final Label message = label("", "message");
    private boolean remplissage;

    private final VueModifications vueModifs = new VueModifications(this);
    private final VueZip vueZip = new VueZip(this);
    private final VueHistorique vueHistorique = new VueHistorique(this);
    private final VueTaches vueTaches = new VueTaches(this);
    private final VueEquipe vueEquipe = new VueEquipe(this);
    private final Tab ongletModifs = onglet("Modifications", vueModifs), ongletZip = onglet("Ajouter un ZIP", vueZip),
            ongletHistorique = onglet("Historique", vueHistorique), ongletTaches = onglet("Tâches", vueTaches), ongletEquipe = onglet("Équipe", vueEquipe);

    private Element courant;
    private ProjetLocal local;
    private Etat etat;
    private final Timeline surveillance;

    public FenetrePrincipale(Session session, Reglages reglages, Fond fond, Runnable deconnecter) {
        this.session = session;
        this.reglages = reglages;
        this.fond = fond;
        this.deconnecter = deconnecter;
        if (reglages.nomAuteur().isBlank()) reglages.auteur(session.compte().nom(), session.compte().emailPrive());
        setLeft(barreProjets());
        construireProjet();
        setCenter(centre);
        setBottom(barreEtat());

        surveillance = new Timeline(new KeyFrame(Duration.minutes(2), e -> surveiller()));
        surveillance.setCycleCount(Animation.INDEFINITE);
        surveillance.play();
        // De retour de NetBeans : on relit les fichiers modifiés.
        sceneProperty().addListener((o, a, s) -> {
            if (s != null) s.getWindow().focusedProperty().addListener((o2, a2, f) -> { if (f && getScene() != null) relire(false); });
        });

        if (reglages.espaceTravail() == null || !Files.isDirectory(reglages.espaceTravail())) accueilEspace();
        else { vide(); charger(); }
    }

    public void fermer() {
        surveillance.stop();
        if (local != null) local.close();
        local = null;
        courant = null;
    }

    // ---- Construction ----

    private VBox barreProjets() {
        TextField recherche = new TextField();
        recherche.setPromptText("Chercher un projet");
        recherche.textProperty().addListener((o, a, t) -> filtres.setPredicate(x -> x.depot().nomComplet().toLowerCase().contains(t.strip().toLowerCase())));
        liste.setCellFactory(v -> new ListCell<>() {
            { setPrefWidth(0); }
            @Override protected void updateItem(Element x, boolean vide) {
                super.updateItem(x, vide);
                if (vide || x == null) { setGraphic(null); return; }
                Label n = label(x.depot().nom(), "gras");
                n.setMinWidth(0);
                HBox h = new HBox(6, n, ressort());
                if (x.dossier() != null) h.getChildren().add(pastille("sur ce PC", "clair"));
                setGraphic(new VBox(1, h, label(x.depot().proprietaire() + (x.depot().prive() ? " · privé" : " · public"), "discret")));
            }
        });
        liste.setPlaceholder(label("Aucun projet.", "discret"));
        liste.getSelectionModel().selectedItemProperty().addListener((o, a, x) -> { if (!remplissage && x != null) ouvrir(x); });
        VBox.setVgrow(liste, Priority.ALWAYS);

        MenuButton menu = new MenuButton("☰");
        menu.setAccessibleText("Menu");
        CheckMenuItem suivre = new CheckMenuItem("Surveiller GitHub toutes les 2 minutes");
        suivre.setSelected(reglages.surveillance());
        suivre.setOnAction(e -> reglages.surveillance(suivre.isSelected()));
        menu.getItems().addAll(
                item("Changer de répertoire de travail…", this::choisirEspace),
                item("Auteur des commits…", this::auteur),
                suivre,
                item("Ouvrir la corbeille", this::ouvrirCorbeille),
                new SeparatorMenuItem(),
                item("Se déconnecter", this::deconnexion),
                item("À propos", () -> Dialogues.aPropos(getScene().getWindow())));
        HBox tete = new HBox(10, new Husky(34, false), label("FanouTeam", "marque"), ressort(), menu);
        tete.setAlignment(Pos.CENTER_LEFT);
        Button nouveau = bouton("Nouveau projet…", this::nouveau, "principal"), actualiser = bouton("Actualiser", this::charger);
        HBox.setHgrow(nouveau, Priority.ALWAYS);
        nouveau.setMaxWidth(Double.MAX_VALUE);
        visible(invitations, false);
        invitations.setMaxWidth(Double.MAX_VALUE);
        espace.setTextOverrun(javafx.scene.control.OverrunStyle.LEADING_ELLIPSIS);
        VBox v = new VBox(12, tete, recherche, invitations, liste, new HBox(8, nouveau, actualiser), new VBox(2, label("Répertoire de travail", "discret"), espace));
        v.getStyleClass().add("barre");
        v.setPrefWidth(312);
        v.setMinWidth(312);
        return v;
    }

    private static MenuItem item(String t, Runnable r) {
        MenuItem m = new MenuItem(t);
        m.setOnAction(e -> r.run());
        return m;
    }

    private static Tab onglet(String t, javafx.scene.Node n) {
        Tab x = new Tab(t, n);
        x.setClosable(false);
        return x;
    }

    private void construireProjet() {
        branches.setOnAction(e -> {
            String b = branches.getValue();
            if (remplissage || b == null || etat == null || b.equals(etat.branche())) return;
            ProjetLocal p = local;
            travail("Changement de branche", () -> { p.changerBranche(b); return null; }, x -> { dire("Branche « " + b + " »."); rafraichir(); });
        });
        pushAuto.setOnAction(e -> {
            reglages.pushAuto(courant.depot().nomComplet(), pushAuto.isSelected());
            vueModifs.reglagesChanges();
            vueZip.reglagesChanges();
        });
        MenuButton plus = new MenuButton("Plus");
        plus.getItems().addAll(
                item("Nouvelle branche…", this::nouvelleBranche),
                item("Fusionner une branche dans celle-ci…", this::fusionner),
                new SeparatorMenuItem(),
                item("Ouvrir le dossier", () -> Navigateur.ouvrir(local.racine())),
                item("Voir sur GitHub", () -> Navigateur.ouvrir(courant.depot().urlWeb())));
        nom.setMinWidth(0);
        description.setMinWidth(0);
        VBox textes = new VBox(2, nom, description);
        HBox.setHgrow(textes, Priority.ALWAYS);
        textes.setMinWidth(60);
        branches.setPrefWidth(130);
        branches.setMinWidth(130);
        branches.setAccessibleText("Branche");
        pushAuto.setMinWidth(USE_PREF_SIZE);
        plus.setMinWidth(USE_PREF_SIZE);
        HBox h = new HBox(10, textes, branches, pushAuto, recevoir, envoyer, plus);
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("entete");
        onglets.getTabs().addAll(ongletModifs, ongletZip, ongletHistorique, ongletTaches, ongletEquipe);
        onglets.getSelectionModel().selectedItemProperty().addListener((o, a, t) -> chargerOnglet());
        projet.setTop(h);
        projet.setCenter(onglets);
    }

    private HBox barreEtat() {
        ProgressBar b = new ProgressBar(-1);
        b.setPrefWidth(120);
        b.visibleProperty().bind(fond.occupe());
        Label t = label("", "discret");
        t.textProperty().bind(fond.texte());
        t.setMinWidth(USE_PREF_SIZE);
        HBox h = new HBox(12, message, ressort(), t, b, label(session.compte().login(), "discret"));
        h.setAlignment(Pos.CENTER_LEFT);
        h.getStyleClass().add("etat");
        return h;
    }

    // ---- Répertoire de travail ----

    private VBox panneauCentral(String titre, String texte, Button... actions) {
        Label t = label(texte, "discret");
        t.setWrapText(true);
        t.setMaxWidth(460);
        t.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        HBox b = new HBox(10, actions);
        b.setAlignment(Pos.CENTER);
        VBox v = new VBox(14, new Husky(90, false), label(titre, "titre"), t, b);
        v.setAlignment(Pos.CENTER);
        return v;
    }

    private void vide() { centre.getChildren().setAll(panneauCentral("Choisis un projet", "La liste de gauche montre tes dépôts GitHub et ceux que l'on partage avec toi.")); }

    private void accueilEspace() {
        centre.getChildren().setAll(panneauCentral("Où ranger tes projets ?",
                "Choisis ton répertoire de travail. Chaque projet GitHub y aura son dossier, à ouvrir directement dans NetBeans.",
                bouton("Choisir le répertoire de travail…", this::choisirEspace, "principal")));
    }

    private void choisirEspace() {
        DirectoryChooser d = new DirectoryChooser();
        d.setTitle("Répertoire de travail");
        Path e = reglages.espaceTravail();
        if (e != null && Files.isDirectory(e)) d.setInitialDirectory(e.toFile());
        File f = d.showDialog(getScene().getWindow());
        if (f == null) return;
        if (ProjetLocal.estProjet(f.toPath())) {
            Dialogues.erreur(getScene().getWindow(), "« " + f.getName() + " » est déjà un projet Git. Choisis le dossier qui contient (ou contiendra) tes projets.");
            return;
        }
        reglages.espaceTravail(f.toPath());
        fermerProjet();
        vide();
        charger();
    }

    private void fermerProjet() {
        if (local != null) local.close();
        local = null;
        courant = null;
        etat = null;
        remplissage = true;
        liste.getSelectionModel().clearSelection();
        remplissage = false;
    }

    // ---- Liste des projets ----

    private record Chargement(List<Element> elements, List<Invitation> invitations) { }

    private void charger() {
        Path e = reglages.espaceTravail();
        if (e == null) { accueilEspace(); return; }
        espace.setText(e.toString());
        fond.lancer("Lecture des projets", () -> {
            List<Depot> depots = session.api().depots();
            Map<String, Path> dossiers = new HashMap<>();
            try (var s = Files.list(e)) {
                for (Path p : s.filter(ProjetLocal::estProjet).toList()) {
                    try (ProjetLocal l = ProjetLocal.ouvrir(p, session.acces(), corbeille())) {
                        String u = l.urlDistante(), n = ProjetLocal.nomGitHub(u);
                        dossiers.putIfAbsent((n == null ? u : n).toLowerCase(), p);
                    } catch (IOException | RuntimeException x) {
                        // dossier Git illisible : on ne le propose pas
                    }
                }
            }
            List<Element> l = new ArrayList<>();
            for (Depot d : depots) {
                Path p = dossiers.get(d.nomComplet().toLowerCase());
                l.add(new Element(d, p != null ? p : dossiers.get(d.urlClone().toLowerCase())));
            }
            l.sort(java.util.Comparator.comparing(x -> x.dossier() == null)); // ceux du PC d'abord
            return new Chargement(l, session.api().mesInvitations());
        }, r -> {
            poserListe(r.elements());
            recues = r.invitations();
            visible(invitations, !recues.isEmpty());
            invitations.setText(recues.size() == 1 ? "1 invitation reçue" : recues.size() + " invitations reçues");
        });
    }

    private void poserListe(List<Element> l) {
        remplissage = true;
        elements.setAll(l);
        if (courant != null) {
            for (Element x : l) if (x.depot().nomComplet().equals(courant.depot().nomComplet())) liste.getSelectionModel().select(x);
        }
        remplissage = false;
    }

    private void voirInvitations() {
        for (Invitation i : recues) {
            boolean oui = Dialogues.confirmer(getScene().getWindow(), "Rejoindre " + i.depot() + " ?", i.par() + " t'invite dans ce projet.", "Accepter");
            if (oui) fond.lancer("Invitation", () -> { session.api().repondre(i, true); return null; }, x -> { dire("Tu fais partie de " + i.depot() + "."); charger(); });
        }
    }

    private void nouveau() {
        if (reglages.espaceTravail() == null) { accueilEspace(); return; }
        TextField n = new TextField(), d = new TextField();
        n.setPromptText("MonProjet");
        CheckBox prive = new CheckBox("Visible par ton équipe seulement");
        prive.setSelected(true);
        if (!Dialogues.formulaire(getScene().getWindow(), "Nouveau projet sur GitHub", "Créer",
                n.textProperty().map(t -> !t.strip().matches("[A-Za-z0-9._-]{1,100}") || t.strip().matches("\\.+")), "Nom (sans espace ni accent)", n, "Description", d, "Privé", prive)) return;
        fond.lancer("Création du projet", () -> session.api().creerDepot(n.getText().strip(), d.getText().strip(), prive.isSelected()), dep -> {
            Element x = new Element(dep, null);
            elements.add(0, x);
            cloner(x);
        });
    }

    private void cloner(Element x) {
        Path cible = reglages.espaceTravail().resolve(x.depot().nom());
        fond.lancer("Clonage de " + x.depot().nom(), () -> {
            ProjetLocal.cloner(x.depot().urlClone(), cible, x.depot().brancheDefaut(), session.acces(), corbeille(),
                    org.eclipse.jgit.lib.NullProgressMonitor.INSTANCE).close();
            return new Element(x.depot(), cible);
        }, y -> {
            remplissage = true;
            int i = elements.indexOf(x);
            if (i >= 0) elements.set(i, y); else elements.add(0, y);
            liste.getSelectionModel().select(y);
            remplissage = false;
            dire("Projet cloné dans " + cible);
            ouvrir(y);
        });
    }

    // ---- Projet ouvert ----

    private void ouvrir(Element x) {
        if (local != null && courant != null && x.equals(courant)) return;
        if (local != null) { ProjetLocal ancien = local; fond.lire(() -> { ancien.close(); return null; }, r -> { }); }
        local = null;
        etat = null;
        courant = x;
        dire("");
        if (x.dossier() == null) {
            centre.getChildren().setAll(panneauCentral(x.depot().nomComplet(),
                    (x.depot().description().isBlank() ? "" : x.depot().description() + "\n\n") + "Ce projet n'est pas encore sur ce PC.",
                    bouton("Cloner dans mon répertoire de travail", () -> cloner(x), "principal"),
                    bouton("Voir sur GitHub", () -> Navigateur.ouvrir(x.depot().urlWeb()))));
            return;
        }
        centre.getChildren().setAll(label("Ouverture de " + x.depot().nom() + "…", "discret"));
        fond.lancer("Ouverture de " + x.depot().nom(), () -> {
            ProjetLocal p = ProjetLocal.ouvrir(x.dossier(), session.acces(), corbeille());
            p.auteur(reglages.nomAuteur(), reglages.emailAuteur());
            return p;
        }, p -> {
            if (courant != x) { p.close(); return; }
            String u = p.urlDistante();
            if (ProjetLocal.nomGitHub(u) != null && !u.startsWith("https://")) {
                if (!Dialogues.confirmer(getScene().getWindow(), "Passer ce projet en HTTPS ?",
                        "Son dossier est relié à GitHub en SSH (" + u + "). FanouTeam se connecte en HTTPS avec ton jeton : l'adresse du dépôt va être changée pour " + x.depot().urlClone() + ".", "Passer en HTTPS")) {
                    p.close();
                    fermerProjet();
                    vide();
                    return;
                }
                try { p.changerUrl(x.depot().urlClone()); } catch (IOException e) { Dialogues.erreur(null, Fond.message(e)); p.close(); return; }
            }
            local = p;
            nom.setText(x.depot().nom());
            description.setText(x.depot().description().isBlank() ? x.depot().nomComplet() : x.depot().description());
            pushAuto.setSelected(x.depot().ecriture() && reglages.pushAuto(x.depot().nomComplet()));
            pushAuto.setDisable(!x.depot().ecriture());
            vueModifs.vider();
            vueZip.vider();
            vueHistorique.vider();
            vueTaches.vider();
            vueEquipe.vider();
            onglets.getSelectionModel().select(ongletModifs);
            fond.lancer("Lecture du projet", () -> photo(p), f -> {
                if (p != local) return;
                poser(f);
                surveiller();
            });
        });
    }

    private void chargerOnglet() {
        if (local == null) return;
        Tab t = onglets.getSelectionModel().getSelectedItem();
        if (t == ongletTaches) vueTaches.charger();
        else if (t == ongletEquipe) vueEquipe.charger();
    }

    private record Photo(Etat etat, List<String> branches, List<Commit> commits) { }

    private static Photo photo(ProjetLocal p) throws GitException, IOException { return new Photo(p.etat(), p.branches(), p.historique(300)); }

    @Override public void rafraichir() { relire(true); }

    private void relire(boolean visible) {
        ProjetLocal p = local;
        if (p == null) return;
        Consumer<Photo> suite = x -> { if (p == local) poser(x); };
        if (visible) fond.lancer("Lecture du projet", () -> photo(p), suite);
        else fond.discret(() -> photo(p), suite);
    }

    private void poser(Photo x) {
        etat = x.etat();
        if (centre.getChildren().isEmpty() || centre.getChildren().get(0) != projet) centre.getChildren().setAll(projet);
        remplissage = true;
        branches.getItems().setAll(x.branches());
        branches.setValue(etat.branche());
        remplissage = false;
        recevoir.setText(etat.aRecevoir() > 0 ? "↓ Recevoir " + etat.aRecevoir() : "↓ Recevoir");
        envoyer.setText(etat.aEnvoyer() > 0 ? "↑ Envoyer " + etat.aEnvoyer() : "↑ Envoyer");
        recevoir.getStyleClass().remove("alerte");
        if (etat.aRecevoir() > 0) recevoir.getStyleClass().add("alerte");
        envoyer.setDisable(!courant.depot().ecriture() || etat.fusionEnCours());
        recevoir.setDisable(etat.fusionEnCours());
        int n = etat.fichiers().size();
        ongletModifs.setText(n == 0 ? "Modifications" : "Modifications (" + n + ")");
        vueModifs.afficher();
        vueZip.reglagesChanges();
        vueHistorique.afficher(x.commits());
    }

    private void recevoir() {
        ProjetLocal p = local;
        travail("Réception", p::recevoir, b -> bilan(b, ""));
    }

    private void envoyer() {
        ProjetLocal p = local;
        travail("Envoi vers GitHub", p::envoyer, b -> bilan(b, ""));
    }

    @Override public void apresCommit(String fait) {
        if (!pushAuto()) { dire(fait + " Il reste sur ce PC tant que tu n'envoies pas."); rafraichir(); return; }
        ProjetLocal p = local;
        dire(fait);
        fond.lancer("Envoi vers GitHub", p::envoyer, b -> { if (p == local) bilan(b, fait + " "); }, e -> {
            if (p == local) rafraichir();
            Dialogues.erreur(getScene().getWindow(), "Le commit est bien fait sur ce PC, mais l'envoi a échoué.\n\n" + Fond.message(e));
        });
    }

    @Override public void bilan(Bilan b, String debut) {
        String recus = b.recus() == 0 ? "" : b.recus() + (b.recus() > 1 ? " commits reçus" : " commit reçu");
        switch (b.issue()) {
            case ENVOYE -> dire(debut + (recus.isEmpty() ? "" : recus + ", ") + b.envoyes() + (b.envoyes() > 1 ? " commits envoyés" : " commit envoyé") + " sur GitHub.");
            case A_JOUR -> dire(debut + (recus.isEmpty() ? "Déjà à jour." : recus + "."));
            case CONFLIT -> {
                dire(debut + "Conflit à régler avant l'envoi.");
                onglets.getSelectionModel().select(ongletModifs);
            }
        }
        rafraichir();
    }

    private void surveiller() {
        ProjetLocal p = local;
        if (p == null || !reglages.surveillance()) return;
        int avant = etat == null ? 0 : etat.aRecevoir();
        fond.discret(() -> { p.recuperer(); return photo(p); }, x -> {
            if (p != local) return;
            poser(x);
            int n = x.etat().aRecevoir();
            if (n > avant) dire(n == 1 ? "L'équipe a envoyé 1 commit : clique sur Recevoir." : "L'équipe a envoyé " + n + " commits : clique sur Recevoir.");
        });
    }

    private void nouvelleBranche() {
        TextField t = new TextField();
        t.setPromptText("ecran-titre");
        if (!Dialogues.formulaire(getScene().getWindow(), "Nouvelle branche à partir de « " + etat.branche() + " »", "Créer", t.textProperty().map(String::isBlank), "Nom", t)) return;
        ProjetLocal p = local;
        String b = t.getText().strip();
        travail("Création de la branche", () -> { p.creerBranche(b); return null; }, x -> { dire("Branche « " + b + " » créée. Elle ira sur GitHub au prochain envoi."); rafraichir(); });
    }

    private void fusionner() {
        List<String> l = branches.getItems().stream().filter(b -> !b.equals(etat.branche())).toList();
        if (l.isEmpty()) { dire("Il n'y a pas d'autre branche."); return; }
        ChoiceDialog<String> d = new ChoiceDialog<>(l.get(0), l);
        Dialogues.habiller(d, getScene().getWindow());
        d.setTitle("FanouTeam");
        d.setHeaderText("Amener dans « " + etat.branche() + " » le travail de :");
        d.showAndWait().ifPresent(b -> {
            ProjetLocal p = local;
            travail("Fusion", () -> p.fusionnerBranche(b), ok -> {
                if (ok) apresCommit("Branche « " + b + " » fusionnée.");
                else { dire("Conflit à régler."); onglets.getSelectionModel().select(ongletModifs); rafraichir(); }
            });
        });
    }

    // ---- Menu ----

    private void auteur() {
        TextField n = new TextField(reglages.nomAuteur()), m = new TextField(reglages.emailAuteur());
        if (!Dialogues.formulaire(getScene().getWindow(), "Nom et adresse écrits dans tes commits", "Enregistrer",
                n.textProperty().map(String::isBlank), "Nom", n, "Adresse", m)) return;
        reglages.auteur(n.getText().strip(), m.getText().isBlank() ? session.compte().emailPrive() : m.getText().strip());
        if (local != null) local.auteur(reglages.nomAuteur(), reglages.emailAuteur());
    }

    private Path corbeille() { return reglages.dossier().resolve("corbeille"); }

    private void ouvrirCorbeille() {
        try {
            Files.createDirectories(corbeille());
            Navigateur.ouvrir(corbeille());
        } catch (IOException e) {
            Dialogues.erreur(null, Fond.message(e));
        }
    }

    private void deconnexion() {
        CoffreJeton coffre = new CoffreJeton(reglages.dossier());
        CheckBox oublier = new CheckBox("Effacer aussi le jeton enregistré sur ce PC");
        if (coffre.existe()) {
            if (!Dialogues.formulaire(getScene().getWindow(), "Se déconnecter ?", "Se déconnecter", null, "", oublier)) return;
            if (oublier.isSelected()) {
                try { coffre.effacer(); } catch (IOException e) { Dialogues.erreur(null, Fond.message(e)); }
            }
        }
        deconnecter.run();
    }

    // ---- Contexte des vues ----

    @Override public Session session() { return session; }
    @Override public Fond fond() { return fond; }
    @Override public ProjetLocal local() { return local; }
    @Override public Depot depot() { return courant == null ? null : courant.depot(); }
    @Override public Etat etat() { return etat; }
    @Override public boolean pushAuto() { return pushAuto.isSelected(); }
    @Override public void dire(String m) { message.setText(m); }

    @Override public <T> void travail(String libelle, Callable<T> t, Consumer<T> suite) {
        ProjetLocal p = local;
        fond.lancer(libelle, t, r -> { if (p == local) suite.accept(r); }, e -> {
            if (p == local) relire(true);
            Dialogues.erreur(getScene() == null ? null : getScene().getWindow(), Fond.message(e));
        });
    }

    @Override public boolean secretsAcceptes(List<String> chemins) {
        List<String> l = chemins.stream().filter(x -> SECRET.matcher(x).matches()).toList();
        return l.isEmpty() || Dialogues.confirmer(getScene().getWindow(), "Ces fichiers ressemblent à des secrets",
                "  " + String.join("\n  ", l.subList(0, Math.min(8, l.size()))) + "\n\nUn mot de passe ou une clé envoyés sur GitHub restent dans l'historique, même après suppression.", "Envoyer quand même");
    }
}
