package fr.fanou.fanouteam.git;

/** Problème Git expliqué en français pour l'utilisateur. */
public class GitException extends Exception {
    public GitException(String message) { super(message); }
    public GitException(String message, Throwable cause) { super(message, cause); }
}
