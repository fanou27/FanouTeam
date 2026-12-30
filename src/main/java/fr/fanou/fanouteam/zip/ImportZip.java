package fr.fanou.fanouteam.zip;

import fr.fanou.fanouteam.git.GitException;
import fr.fanou.fanouteam.git.ProjetLocal;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Copie les sources d'un ZIP dans un projet. Deux temps : {@link #analyser} montre ce qui va changer,
 * {@link #appliquer} écrit sur le disque.
 */
public final class ImportZip {
    public static final long TAILLE_TOTALE_MAX = 2L * 1024 * 1024 * 1024;
    public static final int ENTREES_MAX = 100_000;
    /** Dossiers fabriqués par les outils : inutiles sur GitHub. */
    private static final Set<String> FABRIQUES = Set.of("target", "node_modules", "__macosx", "__pycache__", ".gradle", ".idea");
    /** Fichiers du dépôt que le mode « remplacer » ne supprime jamais. */
    private static final Set<String> PROTEGES = Set.of(".gitignore", ".gitattributes");

    public enum Action {
        AJOUT("nouveau"), REMPLACE("remplacé"), IDENTIQUE("identique"), SUPPRIME("supprimé"), IGNORE("ignoré");
        public final String libelle;
        Action(String l) { libelle = l; }
    }

    /** entree = nom dans le ZIP (null pour une suppression) ; chemin = destination dans le projet. */
    public record Ligne(String entree, String chemin, Action action) { }

    public record Plan(Path zip, List<Ligne> lignes) {
        public long nombre(Action a) { return lignes.stream().filter(l -> l.action() == a).count(); }
        public boolean rien() { return lignes.stream().allMatch(l -> l.action() == Action.IDENTIQUE || l.action() == Action.IGNORE); }
    }

    /**
     * @param sousDossier destination dans le projet ("" = racine)
     * @param sansRacine enlève le dossier unique qui contient tout (monprojet-1.0/…)
     * @param remplacer supprime du projet les fichiers suivis par Git qui ne sont plus dans le ZIP
     * @param sansFabriques ignore target/, node_modules/…
     */
    public record Options(String sousDossier, boolean sansRacine, boolean remplacer, boolean sansFabriques) { }

    private ImportZip() { }

    public static Plan analyser(Path zip, ProjetLocal projet, Options o) throws IOException, GitException {
        Path racine = projet.racine().toRealPath();
        String prefixe = normaliser(o.sousDossier());
        if (prefixe == null) throw new GitException("Sous-dossier non valable.");
        List<Ligne> lignes = new ArrayList<>();
        Set<String> cibles = new HashSet<>();
        try (ZipFile z = ouvrir(zip)) {
            List<ZipEntry> fichiers = new ArrayList<>();
            long total = 0;
            for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements();) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory()) continue;
                fichiers.add(e);
                total += Math.max(0, e.getSize());
                if (fichiers.size() > ENTREES_MAX || total > TAILLE_TOTALE_MAX) throw new GitException("ZIP trop gros (plus de 2 Go ou de 100 000 fichiers une fois ouvert).");
            }
            if (fichiers.isEmpty()) throw new GitException("Ce ZIP ne contient aucun fichier.");
            String commun = o.sansRacine() ? racineCommune(fichiers) : "";
            for (ZipEntry e : fichiers) {
                String nom = normaliser(e.getName());
                if (nom == null || nom.isEmpty()) throw new GitException("ZIP refusé : il contient un chemin dangereux (« " + e.getName() + " »).");
                if (!commun.isEmpty() && nom.startsWith(commun)) nom = nom.substring(commun.length());
                String chemin = prefixe.isEmpty() ? nom : prefixe + "/" + nom;
                if (interne(chemin) || (o.sansFabriques() && fabrique(nom))) {
                    lignes.add(new Ligne(e.getName(), chemin, Action.IGNORE));
                    continue;
                }
                if (!cibles.add(chemin)) throw new GitException("ZIP refusé : « " + chemin + " » y figure deux fois.");
                Path cible = cible(racine, chemin);
                Action a = !Files.exists(cible, LinkOption.NOFOLLOW_LINKS) ? Action.AJOUT
                        : identique(z, e, cible) ? Action.IDENTIQUE : Action.REMPLACE;
                lignes.add(new Ligne(e.getName(), chemin, a));
            }
        }
        if (o.remplacer()) {
            for (String s : projet.suivi().suivis()) {
                boolean dedans = prefixe.isEmpty() || s.startsWith(prefixe + "/");
                String base = s.substring(s.lastIndexOf('/') + 1);
                if (dedans && !cibles.contains(s) && !PROTEGES.contains(base) && !s.startsWith(".github/") && Files.exists(racine.resolve(s))) {
                    lignes.add(new Ligne(null, s, Action.SUPPRIME));
                }
            }
        }
        TreeMap<String, Ligne> tri = new TreeMap<>();
        lignes.forEach(l -> tri.put(l.action().ordinal() + l.chemin(), l));
        return new Plan(zip, new ArrayList<>(tri.values()));
    }

    /**
     * Écrit le plan. Tout fichier écrasé ou supprimé qui n'est pas déjà dans un commit est d'abord copié dans la corbeille.
     * @return dossier de la corbeille utilisé, ou null si rien n'a eu besoin d'être sauvé
     */
    public static Path appliquer(Plan plan, ProjetLocal projet) throws IOException, GitException {
        Path racine = projet.racine().toRealPath();
        Set<String> propres = projet.suivi().propres();
        Path sac = projet.nouvelleCorbeille();
        for (Ligne l : plan.lignes()) {
            if ((l.action() == Action.REMPLACE || l.action() == Action.SUPPRIME) && !propres.contains(l.chemin())) projet.sauver(l.chemin(), sac);
        }
        long total = 0;
        try (ZipFile z = ouvrir(plan.zip())) {
            for (Ligne l : plan.lignes()) {
                Path cible = cible(racine, l.chemin());
                if (l.action() == Action.SUPPRIME) {
                    Files.deleteIfExists(cible);
                    menage(cible.getParent(), racine);
                } else if (l.action() == Action.AJOUT || l.action() == Action.REMPLACE) {
                    ZipEntry e = z.getEntry(l.entree());
                    if (e == null) throw new GitException("Le ZIP a changé depuis l'analyse : relance-la.");
                    total += copier(z, e, cible, TAILLE_TOTALE_MAX - total);
                }
            }
        }
        return Files.exists(sac) ? sac : null;
    }

    private static long copier(ZipFile z, ZipEntry e, Path cible, long reste) throws IOException, GitException {
        Files.createDirectories(cible.getParent());
        Path tmp = Files.createTempFile(cible.getParent(), ".fanouteam", ".tmp");
        try {
            long n = 0;
            boolean script = false;
            try (InputStream in = z.getInputStream(e); var out = Files.newOutputStream(tmp)) {
                byte[] t = new byte[65536];
                for (int lu; (lu = in.read(t)) > 0;) {
                    if (n == 0) script = lu > 2 && t[0] == '#' && t[1] == '!';
                    n += lu;
                    // La taille annoncée dans un ZIP peut mentir : on compte ce qui sort vraiment.
                    if (n > reste) throw new GitException("ZIP trop gros une fois ouvert : import arrêté.");
                    out.write(t, 0, lu);
                }
            }
            boolean executable = script || (Files.exists(cible) && Files.isExecutable(cible));
            if (cible.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(tmp, java.nio.file.attribute.PosixFilePermissions.fromString(executable ? "rwxr-xr-x" : "rw-r--r--"));
            }
            Files.move(tmp, cible, StandardCopyOption.REPLACE_EXISTING);
            return n;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** Vérifie que la destination reste dans le projet, même si un lien symbolique se trouve sur le chemin. */
    private static Path cible(Path racine, String chemin) throws IOException, GitException {
        Path p;
        try {
            p = racine.resolve(chemin).normalize();
        } catch (java.nio.file.InvalidPathException e) {
            throw new GitException("Nom de fichier impossible sur ce système : « " + chemin + " ».");
        }
        if (!p.startsWith(racine) || p.equals(racine)) throw new GitException("ZIP refusé : chemin hors du projet (« " + chemin + " »).");
        if (Files.isSymbolicLink(p)) throw new GitException("« " + chemin + " » est un lien symbolique dans le projet : import refusé.");
        if (Files.isDirectory(p)) throw new GitException("« " + chemin + " » est un dossier dans le projet et un fichier dans le ZIP.");
        Path parent = p.getParent();
        while (!Files.exists(parent, LinkOption.NOFOLLOW_LINKS)) parent = parent.getParent();
        if (!Files.isDirectory(parent)) throw new GitException("« " + racine.relativize(parent) + " » est un fichier dans le projet et un dossier dans le ZIP.");
        if (!parent.toRealPath().startsWith(racine)) throw new GitException("« " + chemin + " » sort du projet par un lien symbolique : import refusé.");
        return p;
    }

    /** Chemin relatif propre avec des /, ou null s'il est dangereux (absolu, « .. », lecteur Windows). */
    static String normaliser(String nom) {
        String n = nom.replace('\\', '/');
        if (n.startsWith("/") || n.indexOf('\0') >= 0 || n.matches("^[A-Za-z]:.*")) return null;
        List<String> morceaux = new ArrayList<>();
        for (String m : n.split("/")) {
            if (m.isEmpty() || m.equals(".")) continue;
            if (m.equals("..")) return null;
            morceaux.add(m);
        }
        return String.join("/", morceaux);
    }

    /** Tout ce qui vise un dossier .git (y compris ses variantes Windows « .git. », « git~1 ») est écarté. */
    private static boolean interne(String chemin) {
        for (String m : chemin.toLowerCase(Locale.ROOT).split("/")) {
            String s = m.replaceAll("[. ]+$", "");
            if (s.equals(".git") || s.equals("git~1") || s.startsWith(".git:")) return true;
        }
        return false;
    }

    private static boolean fabrique(String nom) {
        String[] m = nom.toLowerCase(Locale.ROOT).split("/");
        for (int i = 0; i < m.length - 1; i++) if (FABRIQUES.contains(m[i])) return true;
        return m[m.length - 1].equals(".ds_store") || m[m.length - 1].equals("thumbs.db");
    }

    private static String racineCommune(List<ZipEntry> l) {
        String r = null;
        for (ZipEntry e : l) {
            String n = normaliser(e.getName());
            if (n == null) return "";
            if (n.toLowerCase(Locale.ROOT).startsWith("__macosx/")) continue;
            int i = n.indexOf('/');
            if (i < 0) return "";
            String d = n.substring(0, i + 1);
            if (r == null) r = d;
            else if (!r.equals(d)) return "";
        }
        return r == null ? "" : r;
    }

    private static boolean identique(ZipFile z, ZipEntry e, Path f) throws IOException {
        if (!Files.isRegularFile(f) || (e.getSize() >= 0 && e.getSize() != Files.size(f))) return false;
        try (InputStream a = new BufferedInputStream(z.getInputStream(e)); InputStream b = new BufferedInputStream(Files.newInputStream(f))) {
            int x;
            do {
                x = a.read();
                if (x != b.read()) return false;
            } while (x >= 0);
            return true;
        }
    }

    private static void menage(Path d, Path racine) throws IOException {
        while (d != null && !d.equals(racine) && d.startsWith(racine)) {
            try (var s = Files.list(d)) {
                if (s.findAny().isPresent()) return;
            }
            Files.delete(d);
            d = d.getParent();
        }
    }

    private static ZipFile ouvrir(Path zip) throws IOException, GitException {
        try {
            return new ZipFile(zip.toFile(), StandardCharsets.UTF_8);
        } catch (ZipException e) {
            try { // vieux ZIP Windows : noms accentués en CP850
                return new ZipFile(zip.toFile(), Charset.forName("IBM850"));
            } catch (ZipException | IllegalArgumentException e2) {
                throw new GitException("Ce fichier n'est pas un ZIP lisible.", e);
            }
        }
    }
}
