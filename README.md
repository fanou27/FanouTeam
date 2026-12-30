# FanouTeam 1.0.0

Gérer ses projets en équipe sur GitHub, sans ligne de commande. JavaFX + JGit : **aucun logiciel git à installer**.
Il faut Java 21 ou plus et Maven.

## Installer

    unzip FanouTeam-1.0.0.zip
    cd FanouTeam
    ./installer.sh

FanouTeam apparaît dans le menu Programmation. Sans l'installer : `./lancer.sh`, ou `lancer.bat` sous Windows.

## Se connecter

GitHub n'accepte pas le mot de passe pour Git en HTTPS : il faut un jeton d'accès personnel **(classic)**, droits `repo` et `read:org`.
Le lien « Créer un jeton sur GitHub » ouvre la bonne page, cases déjà cochées. Chaque étudiant crée le sien.
Le type « fine-grained » ne convient pas : il ne permet pas de contribuer au dépôt de quelqu'un d'autre où l'on est simple collaborateur.

Par défaut le jeton reste en mémoire et disparaît à la fermeture (à préférer sur un poste partagé).
Il peut être gardé dans `~/.fanouteam/jeton.enc`, chiffré en AES-256-GCM par une phrase secrète. Il n'est donné qu'à github.com.

## Utiliser

| Onglet | Ce qu'on y fait |
|---|---|
| Modifications | cocher les fichiers, lire les différences, écrire le commentaire, commit ; régler les conflits |
| Ajouter un ZIP | déposer un ZIP, vérifier l'aperçu, importer + commit + envoi en un clic |
| Historique | les commits de l'équipe et leur contenu ; « pas envoyé » = encore seulement sur ce PC |
| Tâches | À faire / En cours / Terminé. Ce sont les *issues* GitHub du dépôt |
| Équipe | inviter ou retirer un coéquipier |

**Push automatique** (par projet, actif au départ) : chaque commit récupère d'abord le travail de l'équipe, le fusionne, puis envoie.
En cas de conflit, rien n'est envoyé tant qu'il n'est pas réglé.

**ZIP** : `target`, `node_modules`, `.git`… sont laissés de côté. « Remplacer » supprime aussi du projet les fichiers suivis par Git absents du ZIP
(`.gitignore`, `.gitattributes` et `.github` sont gardés). L'aperçu montre tout avant la copie.

**Corbeille** : ce qui n'était pas dans un commit et qui est écrasé ou annulé est copié dans `~/.fanouteam/corbeille`
(menu ☰). Elle n'est jamais vidée toute seule.

## Limites

- Un dépôt créé depuis FanouTeam l'est sur ton compte, pas dans une organisation (ceux des organisations se clonent normalement).
- Fichiers de plus de 100 Mo refusés, comme sur GitHub. Pas de Git LFS ni de sous-modules.

## Code

    config/  réglages, jeton chiffré
    github/  API REST (dépôts, équipe, tâches)
    git/     ProjetLocal : toutes les opérations Git
    zip/     ImportZip : analyser, puis appliquer
    ui/      écrans ; Fond exécute les opérations longues hors du fil JavaFX

`mvn test` lance les tests contre un faux GitHub local (il leur faut le logiciel git).
