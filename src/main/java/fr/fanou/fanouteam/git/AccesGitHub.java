package fr.fanou.fanouteam.git;

import org.eclipse.jgit.errors.UnsupportedCredentialItem;
import org.eclipse.jgit.transport.CredentialItem;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.URIish;

/** Donne le jeton à Git, mais seulement pour https://github.com : jamais à un autre serveur. */
public final class AccesGitHub extends CredentialsProvider {
    private static final URIish AUTORISE;
    static {
        try {
            AUTORISE = new URIish(System.getProperty("fanouteam.git", "https://github.com"));
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private final String login, jeton;

    public AccesGitHub(String login, String jeton) { this.login = login; this.jeton = jeton; }

    static boolean autorise(URIish u) {
        return AUTORISE.getScheme().equalsIgnoreCase(u.getScheme()) && AUTORISE.getHost().equalsIgnoreCase(u.getHost()) && AUTORISE.getPort() == u.getPort();
    }

    @Override public boolean isInteractive() { return false; }

    @Override public boolean supports(CredentialItem... items) {
        for (CredentialItem i : items) {
            if (!(i instanceof CredentialItem.Username) && !(i instanceof CredentialItem.Password)) return false;
        }
        return true;
    }

    @Override public boolean get(URIish uri, CredentialItem... items) throws UnsupportedCredentialItem {
        if (!autorise(uri)) return false;
        for (CredentialItem i : items) {
            if (i instanceof CredentialItem.Username u) u.setValue(login);
            else if (i instanceof CredentialItem.Password p) p.setValue(jeton.toCharArray());
            else throw new UnsupportedCredentialItem(uri, i.getPromptText());
        }
        return true;
    }
}
