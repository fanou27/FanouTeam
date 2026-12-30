package fr.fanou.fanouteam.github;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.fanou.fanouteam.github.Modeles.*;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Client minimal de l'API REST de GitHub (https://api.github.com). */
public final class GitHubApi {
    /** Étiquette GitHub qui range une tâche dans la colonne « En cours ». */
    public static final String EN_COURS = "en cours";

    /** Page GitHub de création du jeton, droits déjà cochés. */
    public static final String PAGE_JETON =
            "https://github.com/settings/tokens/new?scopes=repo,read:org&description=FanouTeam";

    private final String base;
    private final String jeton;
    private final HttpClient http;

    public GitHubApi(String jeton) {
        this(System.getProperty("fanouteam.api", "https://api.github.com"), jeton);
    }

    public GitHubApi(String base, String jeton) {
        this.base = base;
        this.jeton = jeton;
        HttpClient.Builder b = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15));
        if (ProxySelector.getDefault() != null) b.proxy(ProxySelector.getDefault());
        this.http = b.build();
    }

    // ---- Compte et dépôts ----

    public Compte compte() throws IOException, GitHubException {
        JsonObject o = appel("GET", "/user", null).getAsJsonObject();
        String login = texte(o, "login");
        String nom = texte(o, "name");
        return new Compte(o.get("id").getAsLong(), login, nom.isBlank() ? login : nom);
    }

    /** Dépôts à moi, partagés avec moi, et ceux de mes organisations ; le plus récent d'abord. */
    public List<Depot> depots() throws IOException, GitHubException {
        List<Depot> l = new ArrayList<>();
        for (JsonElement e : pages("/user/repos?sort=pushed&affiliation=owner,collaborator,organization_member")) {
            l.add(depot(e.getAsJsonObject()));
        }
        return l;
    }

    public Depot creerDepot(String nom, String description, boolean prive) throws IOException, GitHubException {
        JsonObject o = new JsonObject();
        o.addProperty("name", nom);
        o.addProperty("description", description);
        o.addProperty("private", prive);
        o.addProperty("auto_init", true); // un README : la branche principale existe tout de suite
        return depot(appel("POST", "/user/repos", o).getAsJsonObject());
    }

    private static Depot depot(JsonObject o) {
        JsonObject droits = o.has("permissions") && o.get("permissions").isJsonObject() ? o.getAsJsonObject("permissions") : new JsonObject();
        JsonObject prop = o.getAsJsonObject("owner");
        return new Depot(texte(prop, "login"), texte(o, "name"), texte(o, "description"),
                vrai(o, "private"), texte(o, "clone_url"), texte(o, "html_url"),
                o.has("default_branch") ? texte(o, "default_branch") : "main",
                vrai(droits, "push"), vrai(droits, "admin"), "Organization".equals(texte(prop, "type")));
    }

    // ---- Équipe ----

    public List<Membre> membres(Depot d) throws IOException, GitHubException {
        List<Membre> l = new ArrayList<>();
        for (JsonElement e : pages(chemin(d) + "/collaborators")) {
            JsonObject o = e.getAsJsonObject();
            l.add(new Membre(texte(o, "login"), role(texte(o, "role_name")), false));
        }
        if (d.admin()) {
            for (JsonElement e : pages(chemin(d) + "/invitations")) {
                JsonObject o = e.getAsJsonObject();
                if (o.has("invitee") && o.get("invitee").isJsonObject()) {
                    l.add(new Membre(texte(o.getAsJsonObject("invitee"), "login"), "invitation envoyée", true));
                }
            }
        }
        return l;
    }

    public void inviter(Depot d, String login) throws IOException, GitHubException {
        JsonObject o = new JsonObject();
        o.addProperty("permission", "push");
        appel("PUT", chemin(d) + "/collaborators/" + enc(login), o);
    }

    public void retirer(Depot d, Membre m) throws IOException, GitHubException {
        if (m.invitation()) {
            for (JsonElement e : pages(chemin(d) + "/invitations")) {
                JsonObject o = e.getAsJsonObject();
                if (o.get("invitee").isJsonObject() && m.login().equals(texte(o.getAsJsonObject("invitee"), "login"))) {
                    appel("DELETE", chemin(d) + "/invitations/" + o.get("id").getAsLong(), null);
                }
            }
        } else {
            appel("DELETE", chemin(d) + "/collaborators/" + enc(m.login()), null);
        }
    }

    public List<Invitation> mesInvitations() throws IOException, GitHubException {
        List<Invitation> l = new ArrayList<>();
        for (JsonElement e : pages("/user/repository_invitations")) {
            JsonObject o = e.getAsJsonObject();
            String par = o.has("inviter") && o.get("inviter").isJsonObject() ? texte(o.getAsJsonObject("inviter"), "login") : "?";
            l.add(new Invitation(o.get("id").getAsLong(), texte(o.getAsJsonObject("repository"), "full_name"), par));
        }
        return l;
    }

    public void repondre(Invitation i, boolean accepter) throws IOException, GitHubException {
        appel(accepter ? "PATCH" : "DELETE", "/user/repository_invitations/" + i.id(), null);
    }

    // ---- Tâches (= « issues » GitHub) ----

    public List<Tache> taches(Depot d) throws IOException, GitHubException {
        List<Tache> l = new ArrayList<>();
        for (JsonElement e : pages(chemin(d) + "/issues?state=open")) ajouter(l, e.getAsJsonObject());
        // Les terminées : seulement les 100 dernières modifiées.
        for (JsonElement e : appel("GET", chemin(d) + "/issues?state=closed&sort=updated&per_page=100", null).getAsJsonArray()) {
            ajouter(l, e.getAsJsonObject());
        }
        return l;
    }

    private static void ajouter(List<Tache> l, JsonObject o) {
        if (!o.has("pull_request")) l.add(tache(o)); // GitHub mélange tâches et demandes de fusion
    }

    public Tache creerTache(Depot d, String titre, String texte, String responsable) throws IOException, GitHubException {
        JsonObject o = new JsonObject();
        o.addProperty("title", titre);
        o.addProperty("body", texte);
        o.add("assignees", responsables(responsable));
        return tache(appel("POST", chemin(d) + "/issues", o).getAsJsonObject());
    }

    public void modifierTache(Depot d, Tache t, String titre, String texte, String responsable) throws IOException, GitHubException {
        JsonObject o = new JsonObject();
        o.addProperty("title", titre);
        o.addProperty("body", texte);
        // On ne touche aux responsables que si le choix a changé (une tâche peut en avoir plusieurs sur GitHub).
        String avant = t.responsables().isEmpty() ? "" : t.responsables().get(0);
        if (!avant.equals(responsable == null ? "" : responsable)) o.add("assignees", responsables(responsable));
        appel("PATCH", chemin(d) + "/issues/" + t.numero(), o);
    }

    public void deplacer(Depot d, Tache t, Colonne vers) throws IOException, GitHubException {
        String issue = chemin(d) + "/issues/" + t.numero();
        if (vers == Colonne.EN_COURS) {
            JsonObject o = new JsonObject();
            JsonArray a = new JsonArray();
            a.add(EN_COURS);
            o.add("labels", a);
            appel("POST", issue + "/labels", o); // crée l'étiquette si besoin, garde les autres
        } else {
            try {
                appel("DELETE", issue + "/labels/" + enc(EN_COURS), null);
            } catch (GitHubException e) {
                if (e.code() != 404) throw e; // l'étiquette n'était pas posée
            }
        }
        JsonObject o = new JsonObject();
        o.addProperty("state", vers == Colonne.TERMINE ? "closed" : "open");
        appel("PATCH", issue, o);
    }

    private static JsonArray responsables(String login) {
        JsonArray a = new JsonArray();
        if (login != null && !login.isBlank()) a.add(login);
        return a;
    }

    private static Tache tache(JsonObject o) {
        List<String> resp = new ArrayList<>();
        if (o.has("assignees")) for (JsonElement a : o.getAsJsonArray("assignees")) resp.add(texte(a.getAsJsonObject(), "login"));
        Colonne etat = Colonne.A_FAIRE;
        for (JsonElement a : o.getAsJsonArray("labels")) {
            if (a.isJsonObject() && EN_COURS.equalsIgnoreCase(texte(a.getAsJsonObject(), "name"))) etat = Colonne.EN_COURS;
        }
        if ("closed".equals(texte(o, "state"))) etat = Colonne.TERMINE;
        return new Tache(o.get("number").getAsInt(), texte(o, "title"), texte(o, "body"), resp, etat, texte(o, "html_url"));
    }

    // ---- Transport ----

    private List<JsonElement> pages(String chemin) throws IOException, GitHubException {
        List<JsonElement> tout = new ArrayList<>();
        String sep = chemin.contains("?") ? "&" : "?";
        for (int page = 1; page <= 50; page++) {
            JsonArray a = appel("GET", chemin + sep + "per_page=100&page=" + page, null).getAsJsonArray();
            a.forEach(tout::add);
            if (a.size() < 100) break;
        }
        return tout;
    }

    private JsonElement appel(String methode, String chemin, JsonObject corps) throws IOException, GitHubException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + chemin))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + jeton)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "FanouTeam")
                .method(methode, corps == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(corps.toString(), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> r;
        try {
            r = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Appel interrompu", e);
        }
        String s = r.body() == null ? "" : r.body();
        if (r.statusCode() >= 300) throw erreur(r.statusCode(), s);
        try {
            return s.isBlank() ? new JsonObject() : JsonParser.parseString(s);
        } catch (com.google.gson.JsonParseException e) {
            throw new IOException("Réponse inattendue : un proxy ou un portail bloque peut-être l'accès à GitHub.", e);
        }
    }

    private static GitHubException erreur(int code, String corps) {
        String detail = "";
        try {
            JsonObject o = JsonParser.parseString(corps).getAsJsonObject();
            detail = texte(o, "message");
            if (o.has("errors") && o.get("errors").isJsonArray()) {
                for (JsonElement e : o.getAsJsonArray("errors")) {
                    String m = e.isJsonObject() ? texte(e.getAsJsonObject(), "message") : e.getAsString();
                    if (!m.isBlank()) detail += " — " + m;
                }
            }
        } catch (RuntimeException e) {
            // réponse non JSON : le code suffit
        }
        String m = switch (code) {
            case 401 -> "Jeton refusé par GitHub : il est faux, expiré ou révoqué.";
            case 403 -> detail.toLowerCase().contains("rate limit") ? "Trop de demandes à GitHub : réessaie dans quelques minutes."
                    : "GitHub refuse l'action : ton compte ou ton jeton n'a pas ce droit.";
            case 404 -> "Introuvable sur GitHub, ou accès non autorisé.";
            case 422 -> "GitHub refuse les données envoyées.";
            default -> "Erreur GitHub " + code + ".";
        };
        return new GitHubException(code, detail.isBlank() ? m : m + "\n(" + detail + ")");
    }

    private static String chemin(Depot d) { return "/repos/" + enc(d.proprietaire()) + "/" + enc(d.nom()); }
    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }
    private static boolean vrai(JsonObject o, String c) { return o.has(c) && !o.get(c).isJsonNull() && o.get(c).getAsBoolean(); }
    private static String texte(JsonObject o, String c) { return o.has(c) && !o.get(c).isJsonNull() ? o.get(c).getAsString() : ""; }
    private static String role(String r) {
        return switch (r) {
            case "admin" -> "administrateur";
            case "maintain" -> "mainteneur";
            case "write" -> "écriture";
            case "triage" -> "tri des tâches";
            case "read" -> "lecture seule";
            default -> r;
        };
    }
}
