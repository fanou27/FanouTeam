package fr.fanou.fanouteam;

import static org.junit.jupiter.api.Assertions.*;

import fr.fanou.fanouteam.config.CoffreJeton;
import fr.fanou.fanouteam.git.*;
import fr.fanou.fanouteam.git.ModelesGit.*;
import fr.fanou.fanouteam.github.*;
import fr.fanou.fanouteam.github.Modeles.*;
import fr.fanou.fanouteam.zip.ImportZip;
import fr.fanou.fanouteam.zip.ImportZip.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.zip.*;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class FanouTeamTest {
    static FauxGitHub hub;
    @TempDir static Path base;
    static int n;
    Path tmp;
    ProjetLocal ali, bea;
    String url, nom;

    @BeforeAll static void demarrer() throws IOException {
        try { FauxGitHub.run(base, "git", "--version"); } catch (IOException e) { Assumptions.abort("git absent"); }
        hub = new FauxGitHub(base.resolve("hub"));
    }
    @AfterAll static void arreter() { if (hub != null) hub.close(); }

    @BeforeEach void preparer() throws Exception {
        nom = "projet" + (++n);
        tmp = Files.createDirectory(base.resolve("t" + n));
        url = hub.depot(nom, "test");
        ali = cloner("ali");
        ecrire(ali, "README.md", "un\ndeux\ntrois\n");
        commit(ali, "premier");
        assertEquals(new Bilan(Issue.ENVOYE, 0, 1), ali.envoyer());
        bea = cloner("bea");
    }

    ProjetLocal cloner(String qui) throws Exception {
        return ProjetLocal.cloner(url, tmp.resolve(qui), "main", new AccesGitHub("fanou27", FauxGitHub.JETON), tmp.resolve("corbeille"), NullProgressMonitor.INSTANCE);
    }
    static void ecrire(ProjetLocal p, String f, String s) throws IOException {
        Path c = p.racine().resolve(f); Files.createDirectories(c.getParent()); Files.writeString(c, s);
    }
    static String lire(ProjetLocal p, String f) throws IOException { return Files.readString(p.racine().resolve(f)); }
    static void commit(ProjetLocal p, String m) throws Exception { p.commit(p.etat().fichiers(), m); }
    static Fichier f(ProjetLocal p, String c) throws Exception { return p.etat().fichiers().stream().filter(x -> x.chemin().equals(c)).findFirst().orElseThrow(); }

    Path zip(String... nomContenu) throws IOException {
        Path z = Files.createTempFile(tmp, "s", ".zip");
        try (ZipOutputStream o = new ZipOutputStream(Files.newOutputStream(z))) {
            for (int i = 0; i < nomContenu.length; i += 2) { o.putNextEntry(new ZipEntry(nomContenu[i])); o.write(nomContenu[i + 1].getBytes()); }
        }
        return z;
    }

    @Test void travailCroiseFusionneTout() throws Exception {
        ecrire(ali, "a.txt", "a"); commit(ali, "a"); ali.envoyer();
        ecrire(bea, "b.txt", "b"); commit(bea, "b");
        assertEquals(new Bilan(Issue.ENVOYE, 1, 2), bea.envoyer());
        assertTrue(Files.exists(bea.racine().resolve("a.txt")));
        assertEquals(0, bea.etat().aEnvoyer());
        ali.recevoir();
        assertEquals("b", lire(ali, "b.txt"));
        assertTrue(ali.historique(10).stream().allMatch(Commit::envoye));
    }

    @Test void commitSeulementLesFichiersCoches() throws Exception {
        ecrire(ali, "oui.txt", "1"); ecrire(ali, "non.txt", "2"); Files.delete(ali.racine().resolve("README.md"));
        ali.commit(List.of(f(ali, "oui.txt"), f(ali, "README.md")), "choix");
        assertEquals(List.of(new Fichier("non.txt", Type.NOUVEAU)), ali.etat().fichiers());
        assertFalse(ali.historique(1).get(0).envoye());
        assertTrue(ali.detail(ali.historique(1).get(0)).contains("+1"));
    }

    @Test void conflitPuisChoix() throws Exception {
        for (boolean mienne : new boolean[] {true, false}) {
            ali.recevoir(); bea.recevoir();
            ecrire(ali, "README.md", "ali" + mienne + "\n"); commit(ali, "ali"); ali.envoyer();
            ecrire(bea, "README.md", "bea" + mienne + "\n"); commit(bea, "bea");
            assertEquals(Issue.CONFLIT, bea.envoyer().issue());
            assertTrue(bea.etat().conflits());
            assertThrows(GitException.class, () -> bea.marquerRegle(f(bea, "README.md")));
            assertThrows(GitException.class, () -> bea.recevoir());
            bea.garder(f(bea, "README.md"), mienne);
            assertTrue(bea.etat().fusionEnCours());
            bea.commit(bea.etat().fichiers(), "fusion");
            assertEquals(Issue.ENVOYE, bea.envoyer().issue());
            assertEquals((mienne ? "bea" : "ali") + mienne + "\n", lire(bea, "README.md"));
        }
    }

    @Test void conflitSuppressionEtAbandon() throws Exception {
        Files.delete(ali.racine().resolve("README.md")); commit(ali, "suppr"); ali.envoyer();
        ecrire(bea, "README.md", "bea\n"); commit(bea, "bea");
        assertEquals(Issue.CONFLIT, bea.recevoir().issue());
        bea.abandonnerFusion();
        assertFalse(bea.etat().fusionEnCours());
        assertEquals("bea\n", lire(bea, "README.md"));
        assertEquals(Issue.CONFLIT, bea.recevoir().issue());
        bea.garder(f(bea, "README.md"), false);
        assertFalse(Files.exists(bea.racine().resolve("README.md")));
        bea.commit(List.of(), "fusion");
        assertEquals(Issue.ENVOYE, bea.envoyer().issue());
    }

    @Test void travailNonCommiteJamaisEcrase() throws Exception {
        ecrire(ali, "README.md", "ali\n"); commit(ali, "ali"); ali.envoyer();
        ecrire(bea, "README.md", "en cours\n");
        assertThrows(GitException.class, () -> bea.recevoir());
        assertEquals("en cours\n", lire(bea, "README.md"));
        bea.annuler(bea.etat().fichiers());
        assertEquals("un\ndeux\ntrois\n", lire(bea, "README.md"));
        try (var s = Files.walk(tmp.resolve("corbeille"))) { assertTrue(s.anyMatch(p -> p.endsWith("README.md"))); }
        bea.recevoir();
        assertEquals("ali\n", lire(bea, "README.md"));
    }

    @Test void branches() throws Exception {
        ali.creerBranche("menu"); ecrire(ali, "m.txt", "m"); commit(ali, "m");
        assertEquals(1, ali.etat().aEnvoyer());
        ali.envoyer();
        bea.recuperer();
        assertEquals(List.of("main", "menu"), bea.branches());
        bea.changerBranche("menu");
        assertEquals("m", lire(bea, "m.txt"));
        bea.changerBranche("main");
        assertTrue(bea.fusionnerBranche("menu"));
        assertEquals("m", lire(bea, "m.txt"));
        assertThrows(GitException.class, () -> ali.creerBranche("a b"));
    }

    @Test void differences() throws Exception {
        ecrire(ali, "README.md", "un\nDEUX\ntrois\n"); ecrire(ali, "é.txt", "neuf\n");
        assertTrue(ali.difference(f(ali, "README.md")).contains("+DEUX"));
        assertTrue(ali.difference(f(ali, "é.txt")).contains("+neuf"));
    }

    @Test void zipAjouteRemplaceSupprime() throws Exception {
        ecrire(ali, "src/Vieux.java", "v"); ecrire(ali, ".gitignore", "target/\n"); commit(ali, "base");
        ecrire(ali, "README.md", "pas encore commité");
        ecrire(ali, "perso.txt", "jamais suivi");
        Path z = zip("app-2/README.md", "nouveau", "app-2/src/Neuf.java", "n", "app-2/lancer.sh", "#!/bin/bash\n", "app-2/target/x.class", "x", "app-2/.git/config", "piege");
        Plan p = ImportZip.analyser(z, ali, new Options("", true, true, true));
        assertEquals(2, p.nombre(Action.AJOUT));
        assertEquals(1, p.nombre(Action.REMPLACE));
        assertEquals(1, p.nombre(Action.SUPPRIME));
        assertEquals(2, p.nombre(Action.IGNORE));
        Path sac = ImportZip.appliquer(p, ali);
        assertEquals("pas encore commité", Files.readString(sac.resolve("README.md")));
        assertEquals("nouveau", lire(ali, "README.md"));
        assertTrue(Files.isExecutable(ali.racine().resolve("lancer.sh")));
        assertFalse(Files.exists(ali.racine().resolve("src/Vieux.java")));
        assertTrue(Files.exists(ali.racine().resolve(".gitignore")) && Files.exists(ali.racine().resolve("perso.txt")));
        assertFalse(lire(ali, ".git/config").contains("piege"));
        commit(ali, "import"); assertEquals(Issue.ENVOYE, ali.envoyer().issue());
        assertTrue(ImportZip.analyser(z, ali, new Options("", true, false, true)).rien());
        assertTrue(ImportZip.analyser(z, ali, new Options("lib/v2", false, false, false)).lignes().stream().anyMatch(l -> l.chemin().equals("lib/v2/app-2/README.md")));
    }

    @Test void zipPiegeRefuse() throws Exception {
        Options o = new Options("", false, false, true);
        for (String mauvais : List.of("../evade.txt", "a/../../evade.txt", "/etc/x", "C:\\x", "..\\evade.txt"))
            assertThrows(GitException.class, () -> ImportZip.analyser(zip(mauvais, "x"), ali, o), mauvais);
        assertThrows(GitException.class, () -> ImportZip.analyser(zip("a.txt", "x"), ali, new Options("../ailleurs", false, false, true)));
        Files.createSymbolicLink(ali.racine().resolve("lien"), tmp);
        assertThrows(GitException.class, () -> ImportZip.analyser(zip("lien/evade.txt", "x"), ali, o));
        assertThrows(GitException.class, () -> ImportZip.analyser(zip("lien", "x"), ali, o));
        assertEquals(1, ImportZip.analyser(zip("s/.GIT/hooks/x", "x", "a", "a"), ali, o).nombre(Action.IGNORE));
        assertThrows(GitException.class, () -> ImportZip.analyser(ali.racine().resolve("README.md"), ali, o));
    }

    @Test void jetonJamaisDonneAilleurs() throws Exception {
        var a = new AccesGitHub("x", "secret");
        var i = new org.eclipse.jgit.transport.CredentialItem.Password();
        assertFalse(a.get(new org.eclipse.jgit.transport.URIish("https://exemple.org/a.git"), i));
        assertNull(i.getValue());
        var mauvais = new AccesGitHub("fanou27", "faux");
        GitException e = assertThrows(GitException.class, () -> ProjetLocal.cloner(url, tmp.resolve("z"), "main", mauvais, tmp, NullProgressMonitor.INSTANCE));
        assertTrue(e.getMessage().contains("refuse l'accès"), e.getMessage());
        assertFalse(lire(ali, ".git/config").contains(FauxGitHub.JETON));
        assertEquals("fanou27/Jeu", ProjetLocal.nomGitHub("git@github.com:fanou27/Jeu.git"));
        assertNull(ProjetLocal.nomGitHub("https://github.com.pirate.org/a/b.git"));
    }

    @Test void coffre() throws Exception {
        CoffreJeton c = new CoffreJeton(tmp);
        c.enregistrer("ghp_abc", "phrase".toCharArray());
        assertEquals("ghp_abc", c.ouvrir("phrase".toCharArray()));
        assertNull(c.ouvrir("autre".toCharArray()));
        assertFalse(new String(Files.readAllBytes(tmp.resolve("jeton.enc")), "ISO-8859-1").contains("ghp_"));
    }

    @Test void api() throws Exception {
        GitHubApi g = new GitHubApi(FauxGitHub.JETON);
        assertEquals("27+fanou27@users.noreply.github.com", g.compte().emailPrive());
        assertEquals(401, assertThrows(GitHubException.class, () -> new GitHubApi("faux").compte()).code());
        Depot d = g.depots().get(0);
        Tache t = g.creerTache(d, "Écran titre", "à dessiner", "fanou27");
        g.deplacer(d, t, Colonne.EN_COURS);
        assertEquals(Colonne.EN_COURS, g.taches(d).get(0).etat());
        g.deplacer(d, t, Colonne.TERMINE);
        assertEquals(Colonne.TERMINE, g.taches(d).get(0).etat());
        g.deplacer(d, t, Colonne.A_FAIRE);
        assertEquals(Colonne.A_FAIRE, g.taches(d).get(0).etat());
        g.inviter(d, "bea-27");
        assertTrue(g.membres(d).stream().anyMatch(m -> m.login().equals("bea-27") && m.invitation()));
    }
}
