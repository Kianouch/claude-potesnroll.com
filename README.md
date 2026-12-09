# Potes'n'Roll — appli Android

Appli Android du forum SMF [www.potesnroll.com](https://www.potesnroll.com).

## Fonctions

- Le forum dans l'appli, avec le thème SMF actuel
- **Mode jour / nuit** : automatique (comme le téléphone), jour ou nuit forcé, via l'icône 🌙
- **Notifications Android** : alertes SMF (réponses, citations, mentions, j'aime), messages privés, et en option tous les nouveaux messages
- Tirer pour rafraîchir, bouton retour, liens externes dans le navigateur
- Envoi de photos et fichiers (galerie ou appareil photo), téléchargements
- Vidéos YouTube en plein écran
- Raccourcis (appui long sur l'icône) : Non lus, Réponses, MP, Alertes
- Les liens potesnroll.com reçus ailleurs s'ouvrent dans l'appli
- Réglages : taille du texte, page d'ouverture, fréquence des notifications

## Comment marchent les notifications

Pas de serveur relais : l'appli vérifie le forum en arrière-plan (toutes les 15 min par défaut)
avec la session de l'utilisateur, et lit les compteurs d'alertes et de MP de SMF.

- Il faut être connecté dans l'appli avec **« Rester connecté »** coché.
- Délai : jusqu'à 15 min (limite Android). Si ça traîne, *Réglages → Optimisation de la batterie*.
- *Réglages → Vérifier maintenant* affiche un diagnostic en notification.
- L'option « Tous les nouveaux messages » utilise le flux Atom de SMF : il doit être activé
  (*Admin → Configuration → Fonctionnalités → Flux RSS*).

## Construire l'APK

GitHub Actions construit l'APK à chaque push (onglet **Actions → artefact**).
Changer le numéro dans `version.txt` et pousser sur `main` publie une nouvelle release avec l'APK.

Secrets à créer (*Settings → Secrets and variables → Actions*) pour une signature stable :

| Secret | Contenu |
|---|---|
| `KEYSTORE_BASE64` | le keystore encodé en base64 |
| `KEYSTORE_PASSWORD` | son mot de passe |

Sans ces secrets, l'APK est signée avec une clé temporaire : on ne pourra pas mettre à jour par-dessus.

## Liens qui s'ouvrent dans l'appli (optionnel)

Copier `server/.well-known/assetlinks.json` dans le DocumentRoot du forum, pour qu'il réponde sur
`https://www.potesnroll.com/.well-known/assetlinks.json`.
