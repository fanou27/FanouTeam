package fr.fanou.fanouteam.ui;

import fr.fanou.fanouteam.git.AccesGitHub;
import fr.fanou.fanouteam.github.GitHubApi;
import fr.fanou.fanouteam.github.Modeles.Compte;

/** Compte connecté. Le jeton ne vit qu'en mémoire. */
public record Session(Compte compte, GitHubApi api, AccesGitHub acces) {
    public static Session ouvrir(String jeton) throws Exception {
        GitHubApi api = new GitHubApi(jeton);
        Compte c = api.compte();
        return new Session(c, api, new AccesGitHub(c.login(), jeton));
    }
}
