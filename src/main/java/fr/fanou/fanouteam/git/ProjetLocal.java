package fr.fanou.fanouteam.git;

import fr.fanou.fanouteam.git.ModelesGit.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.eclipse.jgit.api.AddCommand;
import org.eclipse.jgit.api.CheckoutCommand;
import org.eclipse.jgit.api.CreateBranchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ListBranchCommand;
import org.eclipse.jgit.api.LogCommand;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.api.errors.CheckoutConflictException;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.lib.BranchConfig;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.ProgressMonitor;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.RevWalkUtils;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.PushResult;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.filter.PathFilter;

/** Un projet cloné sur le PC. Toutes les opérations Git passent par ici (JGit : aucun logiciel git à installer). */
public final class ProjetLocal implements AutoCloseable {
    /** GitHub refuse les fichiers de plus de 100 Mo. */
    public static final long TAILLE_MAX = 100L * 1024 * 1024;
    private static final int DELAI = 60;
    private static final int DIFF_MAX = 300_000;

    private final Git git;
    private final Repository depot;
    private final Path racine;
    private final CredentialsProvider acces;
    private final Path corbeille;
    private String nomAuteur = "FanouTeam", emailAuteur = "fanouteam@localhost";

    private ProjetLocal(Git git, CredentialsProvider acces, Path corbeille) {
        this.git = git;
        this.depot = git.getRepository();
        this.racine = depot.getWorkTree().toPath();
        this.acces = acces;
        this.corbeille = corbeille;
    }

    public static ProjetLocal ouvrir(Path dossier, CredentialsProvider acces, Path corbeille) throws IOException {
        return new ProjetLocal(Git.open(dossier.toFile()), acces, corbeille);
    }

    public static ProjetLocal cloner(String url, Path dossier, String brancheDefaut, CredentialsProvider acces,
                                     Path corbeille, ProgressMonitor suivi) throws GitException, IOException {
        if (Files.exists(dossier)) throw new GitException("Le dossier « " + dossier.getFileName() + " » existe déjà dans ton répertoire de travail.");
        try {
            Git g = Git.cloneRepository().setURI(url).setDirectory(dossier.toFile())
                    .setCredentialsProvider(acces).setTimeout(DELAI).setProgressMonitor(suivi).call();
            ProjetLocal p = new ProjetLocal(g, acces, corbeille);
            if (p.depot.resolve(Constants.HEAD) == null) { // dépôt GitHub encore vide
                String b = brancheDefaut == null || brancheDefaut.isBlank() ? "main" : brancheDefaut;
                p.depot.updateRef(Constants.HEAD).link(Constants.R_HEADS + b);
            }
            return p;
        } catch (GitAPIException e) {
            throw traduire(e);
        }
    }

    public static boolean estProjet(Path d) { return Files.exists(d.resolve(".git")); }

    /** Auteur des prochains commits, fusions comprises. */
    public void auteur(String nom, String email) { nomAuteur = nom; emailAuteur = email; }

    public Path racine() { return racine; }

    public String urlDistante() {
        String u = depot.getConfig().getString("remote", "origin", "url");
        return u == null ? "" : u;
    }

    /** « proprietaire/nom » si origin est sur GitHub (https ou ssh), sinon null. */
    public static String nomGitHub(String url) {
        var m = java.util.regex.Pattern.compile("(?:https://(?:[^/@]*@)?github\\.com/|git@github\\.com:|ssh://git@github\\.com/)([^/]+)/([^/]+?)(?:\\.git)?/?").matcher(url);
        return m.matches() ? m.group(1) + "/" + m.group(2) : null;
    }

    public void changerUrl(String url) throws IOException {
        StoredConfig c = depot.getConfig();
        c.setString("remote", "origin", "url", url);
        c.unset("remote", "origin", "pushurl");
        c.save();
    }

    // ---- État ----

    public Etat etat() throws GitException, IOException {
        try {
            Status s = git.status().call();
            TreeMap<String, Type> m = new TreeMap<>();
            s.getUntracked().forEach(c -> m.put(c, Type.NOUVEAU));
            s.getAdded().forEach(c -> m.put(c, Type.NOUVEAU));
            s.getModified().forEach(c -> m.merge(c, Type.MODIFIE, (a, b) -> a == Type.NOUVEAU ? a : b));
            s.getChanged().forEach(c -> m.put(c, Type.MODIFIE));
            s.getMissing().forEach(c -> m.put(c, Type.SUPPRIME));
            s.getRemoved().forEach(c -> m.put(c, Files.exists(racine.resolve(c)) ? Type.MODIFIE : Type.SUPPRIME));
            s.getConflicting().forEach(c -> m.put(c, Type.CONFLIT));
            List<Fichier> l = new ArrayList<>();
            m.forEach((c, t) -> l.add(new Fichier(c, t)));
            int[] e = ecart();
            RepositoryState rs = depot.getRepositoryState();
            boolean fusion = rs == RepositoryState.MERGING || rs == RepositoryState.MERGING_RESOLVED;
            String msg = fusion ? depot.readMergeCommitMsg() : null;
            if (msg != null) msg = msg.lines().filter(x -> !x.startsWith("#")).findFirst().orElse("");
            return new Etat(branche(), l, e[0], e[1], fusion, distante() != null, msg);
        } catch (GitAPIException e) {
            throw traduire(e);
        }
    }

    public String branche() throws IOException {
        String b = depot.getBranch();
        return b == null ? "?" : b;
    }

    private ObjectId distante() throws IOException { return depot.resolve(Constants.R_REMOTES + "origin/" + branche()); }

    /** {commits à envoyer, commits à recevoir}. */
    private int[] ecart() throws IOException {
        ObjectId ici = depot.resolve(Constants.HEAD), la = distante();
        if (ici == null) return new int[] {0, la == null ? 0 : 1};
        try (RevWalk w = new RevWalk(depot)) {
            RevCommit a = w.parseCommit(ici);
            if (la == null) { // branche jamais envoyée : on compte ce qu'aucune branche distante ne connaît
                w.markStart(a);
                for (Ref r : depot.getRefDatabase().getRefsByPrefix(Constants.R_REMOTES)) {
                    if (!r.isSymbolic()) w.markUninteresting(w.parseCommit(r.getObjectId()));
                }
                int n = 0;
                while (w.next() != null) n++;
                return new int[] {n, 0};
            }
            RevCommit b = w.parseCommit(la);
            return new int[] {RevWalkUtils.count(w, a, base(w, a, b)), RevWalkUtils.count(w, b, base(w, a, b))};
        }
    }

    private static RevCommit base(RevWalk w, RevCommit a, RevCommit b) throws IOException {
        w.reset();
        w.setRevFilter(org.eclipse.jgit.revwalk.filter.RevFilter.MERGE_BASE);
        w.markStart(a);
        w.markStart(b);
        RevCommit m = w.next();
        w.reset();
        w.setRevFilter(org.eclipse.jgit.revwalk.filter.RevFilter.ALL);
        return m;
    }

    /** Différence d'un fichier entre le dernier commit et le dossier de travail. */
    public String difference(Fichier f) throws IOException {
        Path p = racine.resolve(f.chemin());
        if (Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS) && Files.size(p) > 5_000_000) return "(fichier trop gros pour être affiché)";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DiffFormatter df = new DiffFormatter(out)) {
            df.setRepository(depot);
            df.setPathFilter(PathFilter.create(f.chemin()));
            FileTreeIterator travail = new FileTreeIterator(depot);
            ObjectId tete = depot.resolve("HEAD^{tree}");
            AbstractTreeIterator avant;
            if (tete == null) {
                avant = new EmptyTreeIterator();
            } else {
                var c = new org.eclipse.jgit.treewalk.CanonicalTreeParser();
                try (var lecteur = depot.newObjectReader()) { c.reset(lecteur, tete); }
                avant = c;
            }
            df.format(df.scan(avant, travail));
        }
        return couper(out);
    }

    private static String couper(ByteArrayOutputStream out) {
        String s = out.toString(StandardCharsets.UTF_8);
        if (s.isBlank()) return "(aucune différence de contenu)";
        return s.length() > DIFF_MAX ? s.substring(0, DIFF_MAX) + "\n… (suite coupée)" : s;
    }

    // ---- Commit ----

    public void commit(Collection<Fichier> choix, String message) throws GitException, IOException {
        if (message.isBlank()) throw new GitException("Écris un commentaire de commit.");
        for (Fichier f : choix) {
            Path p = racine.resolve(f.chemin());
            if (f.type() != Type.SUPPRIME && Files.isRegularFile(p) && Files.size(p) > TAILLE_MAX) {
                throw new GitException("« " + f.chemin() + " » dépasse 100 Mo : GitHub le refuserait. Décoche-le.");
            }
        }
        boolean fusion = depot.getRepositoryState() == RepositoryState.MERGING_RESOLVED;
        if (depot.getRepositoryState() == RepositoryState.MERGING) throw new GitException("Règle d'abord les conflits.");
        if (choix.isEmpty() && !fusion) throw new GitException("Coche au moins un fichier.");
        try {
            if (!fusion) desindexer(choix); // l'index ne doit contenir que les fichiers cochés
            AddCommand ajout = git.add(), suivi = git.add().setUpdate(true);
            boolean a = false, s = false;
            for (Fichier f : choix) {
                if (f.type() == Type.SUPPRIME) { suivi.addFilepattern(f.chemin()); s = true; }
                else { ajout.addFilepattern(f.chemin()); a = true; }
            }
            if (a) ajout.call();
            if (s) suivi.call();
            valider(message.strip());
        } catch (GitAPIException e) {
            throw traduire(e);
        }
    }

    /** Sans signature : la configuration Git du PC peut en demander une que JGit ne sait pas faire. */
    private void valider(String message) throws GitAPIException {
        PersonIdent qui = new PersonIdent(nomAuteur, emailAuteur);
        git.commit().setMessage(message).setAuthor(qui).setCommitter(qui).setSign(false).call();
    }

    private void desindexer(Collection<Fichier> choix) throws GitAPIException, IOException {
        Status s = git.status().call();
        Set<String> dedans = new TreeSet<>(s.getAdded());
        dedans.addAll(s.getChanged());
        dedans.addAll(s.getRemoved());
        choix.forEach(f -> dedans.remove(f.chemin()));
        if (dedans.isEmpty()) return;
        if (depot.resolve(Constants.HEAD) == null) {
            var rm = git.rm().setCached(true);
            dedans.forEach(rm::addFilepattern);
            rm.call();
        } else {
            ResetCommand r = git.reset();
            dedans.forEach(r::addPath);
            r.call();
        }
    }

    /** Remet un fichier comme au dernier commit. Une copie part d'abord dans la corbeille de FanouTeam. */
    public void annuler(Collection<Fichier> choix) throws GitException, IOException {
        Path sac = nouvelleCorbeille();
        try {
            for (Fichier f : choix) {
                sauver(f.chemin(), sac);
                Path p = racine.resolve(f.chemin());
                if (depot.resolve(Constants.HEAD) != null) git.reset().addPath(f.chemin()).call();
                else git.rm().setCached(true).addFilepattern(f.chemin()).call();
                if (f.type() == Type.NOUVEAU) Files.deleteIfExists(p);
                else git.checkout().addPath(f.chemin()).call();
            }
        } catch (GitAPIException e) {
            throw traduire(e);
        }
    }

    public Path nouvelleCorbeille() {
        return corbeille.resolve(racine.getFileName() + "-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS")));
    }

    public void sauver(String chemin, Path sac) throws IOException {
        Path p = racine.resolve(chemin);
        if (!Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) return;
        Path copie = sac.resolve(chemin);
        Files.createDirectories(copie.getParent());
        Files.copy(p, copie, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Fichiers suivis par Git, et ceux d'entre eux qui n'ont pas bougé depuis le dernier commit. */
    public record Suivi(Set<String> suivis, Set<String> propres) { }

    public Suivi suivi() throws IOException, GitException {
        Set<String> suivis = new TreeSet<>();
        DirCache index = depot.readDirCache();
        for (int i = 0; i < index.getEntryCount(); i++) suivis.add(index.getEntry(i).getPathString());
        Set<String> propres = new TreeSet<>(suivis);
        etat().fichiers().forEach(f -> propres.remove(f.chemin()));
        return new Suivi(suivis, propres);
    }

    // ---- Échanges avec GitHub ----

    public void recuperer() throws GitException, IOException {
        try {
            git.fetch().setRemote("origin").setCredentialsProvider(acces).setTimeout(DELAI).setRemoveDeletedRefs(true).call();
        } catch (GitAPIException e) {
            // Un dépôt vide n'a rien à donner : ce n'est pas une erreur.
            if (depot.resolve(Constants.HEAD) == null && e.getMessage() != null && e.getMessage().contains("Nothing to fetch")) return;
            throw traduire(e);
        }
    }

    /** Récupère le travail de l'équipe et le fusionne. */
    public Bilan recevoir() throws GitException, IOException {
        verifierPasDeFusion();
        recuperer();
        int n = ecart()[1];
        if (n == 0) return new Bilan(Issue.A_JOUR, 0, 0);
        return fusionner(distante(), "origin/" + branche()) ? new Bilan(Issue.A_JOUR, n, 0) : new Bilan(Issue.CONFLIT, n, 0);
    }

    /** Récupère, fusionne, puis envoie. Recommence si un coéquipier a envoyé entre-temps. */
    public Bilan envoyer() throws GitException, IOException {
        int recus = 0;
        for (int essai = 0; essai < 3; essai++) {
            Bilan b = recevoir();
            recus += b.recus();
            if (b.issue() == Issue.CONFLIT) return new Bilan(Issue.CONFLIT, recus, 0);
            if (depot.resolve(Constants.HEAD) == null) return new Bilan(Issue.A_JOUR, recus, 0);
            int n = ecart()[0];
            if (n == 0 && distante() != null) return new Bilan(Issue.A_JOUR, recus, 0);
            if (pousser()) return new Bilan(Issue.ENVOYE, recus, n);
        }
        throw new GitException("L'équipe envoie en même temps que toi : réessaie dans un instant.");
    }

    /** @return false si GitHub a reçu d'autres commits entre-temps. */
    private boolean pousser() throws GitException, IOException {
        String ref = Constants.R_HEADS + branche();
        try {
            for (PushResult r : git.push().setRemote("origin").setRefSpecs(new RefSpec(ref + ":" + ref))
                    .setCredentialsProvider(acces).setTimeout(DELAI).call()) {
                for (RemoteRefUpdate u : r.getRemoteUpdates()) {
                    switch (u.getStatus()) {
                        case OK, UP_TO_DATE -> { }
                        case REJECTED_NONFASTFORWARD, REJECTED_REMOTE_CHANGED -> { return false; }
                        default -> throw new GitException("GitHub a refusé l'envoi" + (u.getMessage() == null ? "." : " : " + u.getMessage())
                                + (r.getMessages().isBlank() ? "" : "\n" + r.getMessages().strip()));
                    }
                }
            }
        } catch (GitAPIException e) {
            throw traduire(e);
        }
        suivreDistante(branche());
        return true;
    }

    private void suivreDistante(String b) throws IOException {
        StoredConfig c = depot.getConfig();
        if (new BranchConfig(c, b).getTrackingBranch() != null) return;
        c.setString(ConfigConstants.CONFIG_BRANCH_SECTION, b, "remote", "origin");
        c.setString(ConfigConstants.CONFIG_BRANCH_SECTION, b, "merge", Constants.R_HEADS + b);
        c.save();
    }

    // ---- Fusion et conflits ----

    private void verifierPasDeFusion() throws GitException {
        RepositoryState s = depot.getRepositoryState();
        if (s == RepositoryState.MERGING || s == RepositoryState.MERGING_RESOLVED) {
            throw new GitException("Une fusion est en cours : termine-la (onglet Modifications) avant de continuer.");
        }
        if (s != RepositoryState.SAFE) throw new GitException("Une opération Git commencée avec un autre outil est en cours dans ce projet : termine-la d'abord.");
    }

    private boolean fusionner(ObjectId autre, String nom) throws GitException, IOException {
        ObjectId tete = depot.resolve(Constants.HEAD);
        boolean direct;
        try (RevWalk w = new RevWalk(depot)) {
            direct = tete == null || w.isMergedInto(w.parseCommit(tete), w.parseCommit(autre));
        }
        try {
            if (!direct && git.status().call().hasUncommittedChanges()) {
                throw new GitException("L'équipe a envoyé du travail à fusionner, mais tu as encore des modifications sans commit.\n"
                        + "Fais un commit de ces fichiers (ou annule-les), puis synchronise.");
            }
            MergeResult r = git.merge().include(nom, autre).setFastForward(MergeCommand.FastForwardMode.FF)
                    .setCommit(direct).setMessage(direct ? null : "Fusion de " + nom + " dans " + branche()).call();
            return switch (r.getMergeStatus()) {
                case CONFLICTING -> false;
                case CHECKOUT_CONFLICT, FAILED -> throw bloque(r.getCheckoutConflicts() != null ? r.getCheckoutConflicts()
                        : r.getFailingPaths() != null ? r.getFailingPaths().keySet() : List.of());
                case NOT_SUPPORTED, ABORTED -> throw new GitException("Fusion impossible.");
                case MERGED_NOT_COMMITTED -> { valider("Fusion de " + nom + " dans " + branche()); yield true; }
                default -> true;
            };
        } catch (CheckoutConflictException e) {
            throw bloque(e.getConflictingPaths());
        } catch (GitAPIException e) {
            throw traduire(e);
        }
    }

    private static GitException bloque(Collection<String> chemins) {
        return new GitException("Ces fichiers ont changé chez toi et dans la version à recevoir :\n  "
                + String.join("\n  ", chemins) + "\nFais-en un commit (ou annule-les), puis recommence. Rien n'a été écrasé.");
    }

    /** Fusionne une autre branche dans la branche courante. @return false s'il y a des conflits. */
    public boolean fusionnerBranche(String nom) throws GitException, IOException {
        verifierPasDeFusion();
        ObjectId o = depot.resolve(Constants.R_HEADS + nom);
        if (o == null) o = depot.resolve(Constants.R_REMOTES + "origin/" + nom);
        if (o == null) throw new GitException("Branche introuvable : " + nom);
        return fusionner(o, nom);
    }

    /** Règle un conflit en gardant une des deux versions entières. */
    public void garder(Fichier f, boolean laMienne) throws GitException, IOException {
        int etape = laMienne ? DirCacheEntry.STAGE_2 : DirCacheEntry.STAGE_3;
        boolean existe = false;
        DirCache index = depot.readDirCache();
        for (int i = 0; i < index.getEntryCount(); i++) {
            DirCacheEntry e = index.getEntry(i);
            if (e.getPathString().equals(f.chemin()) && e.getStage() == etape) existe = true;
        }
        try {
            if (existe) {
                git.checkout().addPath(f.chemin())
                        .setStage(laMienne ? CheckoutCommand.Stage.OURS : CheckoutCommand.Stage.THEIRS).call();
                git.add().addFilepattern(f.chemin()).call();
            } else { // ce côté avait supprimé le fichier
                git.rm().addFilepattern(f.chemin()).call();
                Files.deleteIfExists(racine.resolve(f.chemin()));
            }
        } catch (GitAPIException e) {
            throw traduire(e);
        }
    }

    /** Le fichier a été corrigé à la main dans un éditeur. */
    public void marquerRegle(Fichier f) throws GitException, IOException {
        Path p = racine.resolve(f.chemin());
        if (Files.isRegularFile(p) && Files.size(p) < 10_000_000) {
            String s = Files.readString(p, StandardCharsets.ISO_8859_1);
            if (s.lines().anyMatch(l -> l.startsWith("<<<<<<< ") || l.startsWith(">>>>>>> "))) {
                throw new GitException("Il reste des repères <<<<<<< ou >>>>>>> dans « " + f.chemin() + " ». Corrige le fichier, enregistre-le, puis recommence.");
            }
        }
        try {
            if (Files.exists(p)) git.add().addFilepattern(f.chemin()).call();
            else git.rm().addFilepattern(f.chemin()).call();
        } catch (GitAPIException e) {
            throw traduire(e);
        }
    }

    public void abandonnerFusion() throws GitException, IOException {
        try {
            Path sac = nouvelleCorbeille();
            for (Fichier f : etat().fichiers()) if (f.type() != Type.NOUVEAU) sauver(f.chemin(), sac);
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef(Constants.HEAD).call();
            depot.writeMergeCommitMsg(null);
            depot.writeMergeHeads(null);
        } catch (GitAPIException e) {
            throw traduire(e);
        }
    }

    // ---- Branches ----

    public List<String> branches() throws GitException, IOException {
        Set<String> l = new TreeSet<>();
        l.add(branche());
        try {
            for (Ref r : git.branchList().setListMode(ListBranchCommand.ListMode.ALL).call()) {
                String n = r.getName();
                if (r.isSymbolic()) continue;
                if (n.startsWith(Constants.R_HEADS)) l.add(n.substring(Constants.R_HEADS.length()));
                else if (n.startsWith(Constants.R_REMOTES + "origin/")) l.add(n.substring((Constants.R_REMOTES + "origin/").length()));
            }
        } catch (GitAPIException e) {
            throw traduire(e);
        }
        return new ArrayList<>(l);
    }

    public void changerBranche(String nom) throws GitException, IOException {
        verifierPasDeFusion();
        try {
            if (depot.resolve(Constants.R_HEADS + nom) != null) {
                git.checkout().setName(nom).call();
            } else {
                git.checkout().setCreateBranch(true).setName(nom).setStartPoint("origin/" + nom)
                        .setUpstreamMode(CreateBranchCommand.SetupUpstreamMode.TRACK).call();
            }
        } catch (CheckoutConflictException e) {
            throw bloque(e.getConflictingPaths());
        } catch (GitAPIException e) {
            throw traduire(e);
        }
    }

    public void creerBranche(String nom) throws GitException, IOException {
        verifierPasDeFusion();
        if (!Repository.isValidRefName(Constants.R_HEADS + nom) || nom.startsWith("-")) throw new GitException("Nom de branche non valable : pas d'espace ni de caractère spécial.");
        if (branches().contains(nom)) throw new GitException("La branche « " + nom + " » existe déjà.");
        if (depot.resolve(Constants.HEAD) == null) throw new GitException("Fais un premier commit avant de créer une branche.");
        try {
            git.checkout().setCreateBranch(true).setName(nom).call();
        } catch (GitAPIException e) {
            throw traduire(e);
        }
    }

    // ---- Historique ----

    public List<Commit> historique(int max) throws GitException, IOException {
        List<Commit> l = new ArrayList<>();
        ObjectId tete = depot.resolve(Constants.HEAD);
        if (tete == null) return l;
        Set<ObjectId> locaux = new java.util.HashSet<>();
        try (RevWalk w = new RevWalk(depot)) {
            w.markStart(w.parseCommit(tete));
            for (Ref r : depot.getRefDatabase().getRefsByPrefix(Constants.R_REMOTES)) {
                if (!r.isSymbolic()) w.markUninteresting(w.parseCommit(r.getObjectId()));
            }
            for (RevCommit c : w) locaux.add(c.getId());
        }
        try {
            LogCommand log = git.log().add(tete).setMaxCount(max);
            for (RevCommit c : log.call()) {
                l.add(new Commit(c.getName(), c.getShortMessage(), c.getFullMessage(), c.getAuthorIdent().getName(),
                        c.getAuthorIdent().getWhenAsInstant(), !locaux.contains(c.getId())));
            }
        } catch (GitAPIException e) {
            throw traduire(e);
        }
        return l;
    }

    public String detail(Commit c) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DiffFormatter df = new DiffFormatter(out); RevWalk w = new RevWalk(depot)) {
            df.setRepository(depot);
            df.setDetectRenames(true);
            RevCommit rc = w.parseCommit(ObjectId.fromString(c.id()));
            RevCommit parent = rc.getParentCount() == 0 ? null : w.parseCommit(rc.getParent(0).getId());
            List<DiffEntry> d = df.scan(parent == null ? null : parent.getTree(), rc.getTree());
            StringBuilder s = new StringBuilder(c.message().strip()).append("\n\n")
                    .append(c.auteur()).append(" · ").append(c.court()).append(" · ").append(d.size()).append(" fichier(s)\n\n");
            out.writeBytes(s.toString().getBytes(StandardCharsets.UTF_8));
            for (DiffEntry e : d) {
                df.format(e);
                df.flush();
                if (out.size() > DIFF_MAX) break;
            }
        }
        return couper(out);
    }

    // ---- Divers ----

    static GitException traduire(GitAPIException e) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        String bas = m.toLowerCase();
        if (e instanceof TransportException || bas.contains("transport")) {
            if (bas.contains("not authorized") || bas.contains("no credentialsprovider") || bas.contains("authentication")) {
                return new GitException("GitHub refuse l'accès : jeton expiré, droit « repo » manquant, ou tu n'es pas membre de ce projet.", e);
            }
            if (bas.contains("not permitted") || bas.contains("403")) return new GitException("Tu n'as pas le droit d'écrire dans ce dépôt GitHub.", e);
            if (bas.contains("not found")) return new GitException("Dépôt introuvable sur GitHub, ou accès non autorisé.", e);
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof java.net.UnknownHostException || t instanceof java.net.ConnectException
                        || t instanceof java.net.SocketTimeoutException || t instanceof java.net.NoRouteToHostException) {
                    return new GitException("GitHub est injoignable : vérifie la connexion Internet (ou le proxy).", e);
                }
            }
        }
        return new GitException("Git : " + m, e);
    }

    @Override public void close() { git.close(); }
}
