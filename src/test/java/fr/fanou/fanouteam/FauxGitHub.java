package fr.fanou.fanouteam;

import com.google.gson.*;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executors;

/** Petit GitHub local pour les tests : l'API utile + Git en HTTP avec jeton obligatoire (git http-backend). */
public final class FauxGitHub implements AutoCloseable {
    public static final String JETON = "jeton-de-test";
    public final Path depots;
    public final List<String> refus = Collections.synchronizedList(new ArrayList<>());
    final HttpServer s;
    final JsonArray repos = new JsonArray(), issues = new JsonArray(), membres = new JsonArray(), invites = new JsonArray(), recues = new JsonArray();

    public FauxGitHub(Path dossier) throws IOException {
        depots = dossier;
        Files.createDirectories(depots);
        s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.setExecutor(Executors.newCachedThreadPool(r -> { Thread t = new Thread(r); t.setDaemon(true); return t; }));
        s.createContext("/api", this::api);
        s.createContext("/git", this::git);
        s.start();
        System.setProperty("fanouteam.api", url() + "/api");
        System.setProperty("fanouteam.git", url());
        membres.add(o("{'login':'fanou27','role_name':'admin'}"));
    }

    public String url() { return "http://127.0.0.1:" + s.getAddress().getPort(); }
    static JsonObject o(String j) { return JsonParser.parseString(j.replace('\'', '"')).getAsJsonObject(); }

    public String depot(String nom, String desc) throws IOException {
        Path p = depots.resolve(nom + ".git");
        run(depots, "git", "init", "-q", "--bare", "-b", "main", p.toString());
        run(p, "git", "config", "http.receivepack", "true");
        JsonObject r = o("{'name':'" + nom + "','owner':{'login':'fanou27','type':'User'},'private':true,'default_branch':'main','permissions':{'push':true,'admin':true}}");
        r.addProperty("description", desc);
        r.addProperty("clone_url", url() + "/git/" + nom + ".git");
        r.addProperty("html_url", "https://github.com/fanou27/" + nom);
        repos.add(r);
        return r.get("clone_url").getAsString();
    }

    public static String run(Path dir, String... cmd) throws IOException {
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try { if (p.waitFor() != 0) throw new IOException(String.join(" ", cmd) + "\n" + out); } catch (InterruptedException e) { throw new IOException(e); }
        return out;
    }

    private void api(HttpExchange x) throws IOException {
        try (x) {
            String m = x.getRequestMethod(), p = x.getRequestURI().getPath().substring(4), q = String.valueOf(x.getRequestURI().getQuery());
            if (!("Bearer " + JETON).equals(x.getRequestHeaders().getFirst("Authorization"))) { rep(x, 401, o("{'message':'Bad credentials'}")); return; }
            String c = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            JsonObject b = c.isBlank() ? new JsonObject() : JsonParser.parseString(c).getAsJsonObject();
            if (p.equals("/user")) rep(x, 200, o("{'id':27,'login':'fanou27','name':'Fanou'}"));
            else if (p.equals("/user/repos") && m.equals("GET")) rep(x, 200, repos);
            else if (p.equals("/user/repos")) { depot(b.get("name").getAsString(), b.get("description").getAsString()); rep(x, 201, repos.get(repos.size() - 1)); }
            else if (p.equals("/user/repository_invitations")) rep(x, 200, recues);
            else if (p.endsWith("/collaborators")) rep(x, 200, membres);
            else if (p.endsWith("/invitations")) rep(x, 200, invites);
            else if (p.contains("/collaborators/") && m.equals("PUT")) {
                invites.add(o("{'id':" + (invites.size() + 1) + ",'invitee':{'login':'" + p.substring(p.lastIndexOf('/') + 1) + "'}}")); rep(x, 201, null);
            } else if (p.endsWith("/issues") && m.equals("GET")) {
                JsonArray a = new JsonArray();
                for (JsonElement e : issues) if (q.contains("state=" + e.getAsJsonObject().get("state").getAsString())) a.add(e);
                rep(x, 200, a);
            } else if (p.endsWith("/issues")) {
                JsonObject i = o("{'state':'open','labels':[],'html_url':'https://github.com'}");
                i.addProperty("number", issues.size() + 1);
                maj(i, b); issues.add(i); rep(x, 201, i);
            } else if (p.contains("/issues/")) {
                String[] t = p.split("/");
                JsonObject i = issues.get(Integer.parseInt(t[5]) - 1).getAsJsonObject();
                if (p.endsWith("/labels")) { JsonObject l = new JsonObject(); l.add("name", b.getAsJsonArray("labels").get(0)); i.getAsJsonArray("labels").add(l); }
                else if (p.contains("/labels/")) { if (i.getAsJsonArray("labels").isEmpty()) { rep(x, 404, o("{'message':'Label does not exist'}")); return; } i.add("labels", new JsonArray()); }
                else maj(i, b);
                rep(x, 200, i);
            } else rep(x, 404, o("{'message':'Not Found'}"));
        } catch (RuntimeException e) { e.printStackTrace(); }
    }

    private static void maj(JsonObject i, JsonObject b) {
        for (String k : List.of("title", "body", "state")) if (b.has(k)) i.add(k, b.get(k));
        if (b.has("assignees")) { JsonArray a = new JsonArray(); for (JsonElement e : b.getAsJsonArray("assignees")) { JsonObject l = new JsonObject(); l.add("login", e); a.add(l); } i.add("assignees", a); }
    }

    private static void rep(HttpExchange x, int code, JsonElement j) throws IOException {
        byte[] b = j == null ? new byte[0] : j.toString().getBytes(StandardCharsets.UTF_8);
        x.sendResponseHeaders(code, b.length == 0 ? -1 : b.length);
        x.getResponseBody().write(b);
    }

    private void git(HttpExchange x) throws IOException {
        try (x) {
            byte[] corps = x.getRequestBody().readAllBytes();
            String attendu = "Basic " + Base64.getEncoder().encodeToString(("fanou27:" + JETON).getBytes());
            if (!attendu.equals(x.getRequestHeaders().getFirst("Authorization"))) {
                refus.add(x.getRequestURI().toString());
                x.getResponseHeaders().add("WWW-Authenticate", "Basic realm=\"GitHub\"");
                x.sendResponseHeaders(401, -1);
                return;
            }
            ProcessBuilder pb = new ProcessBuilder("git", "http-backend");
            Map<String, String> e = pb.environment();
            e.put("GIT_PROJECT_ROOT", depots.toString());
            e.put("GIT_HTTP_EXPORT_ALL", "1");
            e.put("REMOTE_USER", "fanou27");
            e.put("PATH_INFO", x.getRequestURI().getPath().substring(4));
            e.put("QUERY_STRING", Objects.requireNonNullElse(x.getRequestURI().getQuery(), ""));
            e.put("REQUEST_METHOD", x.getRequestMethod());
            e.put("CONTENT_TYPE", Objects.requireNonNullElse(x.getRequestHeaders().getFirst("Content-Type"), ""));
            e.put("CONTENT_LENGTH", "" + corps.length);
            String enc = x.getRequestHeaders().getFirst("Content-Encoding"), proto = x.getRequestHeaders().getFirst("Git-Protocol");
            if (enc != null) e.put("HTTP_CONTENT_ENCODING", enc);
            if (proto != null) e.put("GIT_PROTOCOL", proto);
            Process p = pb.start();
            Thread t = new Thread(() -> { try (OutputStream o = p.getOutputStream()) { o.write(corps); } catch (IOException ignore) { } });
            t.start();
            byte[] r = p.getInputStream().readAllBytes();
            String s = new String(r, StandardCharsets.ISO_8859_1);
            int fin = s.indexOf("\r\n\r\n"), code = 200;
            for (String l : s.substring(0, fin).split("\r\n")) {
                String[] kv = l.split(": ", 2);
                if (kv[0].equalsIgnoreCase("Status")) code = Integer.parseInt(kv[1].substring(0, 3));
                else x.getResponseHeaders().add(kv[0], kv[1]);
            }
            int n = r.length - fin - 4;
            x.sendResponseHeaders(code, n == 0 ? -1 : n);
            if (n > 0) x.getResponseBody().write(r, fin + 4, n);
        }
    }

    @Override public void close() { s.stop(0); }
}
