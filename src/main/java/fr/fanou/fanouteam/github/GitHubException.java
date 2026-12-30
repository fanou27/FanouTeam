package fr.fanou.fanouteam.github;

/** Erreur renvoyée par l'API GitHub, avec un message compréhensible. */
public class GitHubException extends Exception {
    private final int code;
    public GitHubException(int code, String message) { super(message); this.code = code; }
    public int code() { return code; }
}
