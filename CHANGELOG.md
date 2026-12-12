# Changelog

Toutes les versions de l'appli Android Potes'n'Roll.
Le numéro de version publié est celui de `version.txt`.

## [0.3.1] - 2026-12-12

- Réglages : « Fréquence de vérification » devient **« Vérification de secours »**, avec une explication claire (elle ne sert que si le push ne fonctionne pas, ou pour « Tous les nouveaux messages »).
- Quand le push est actif, la vérification de secours passe automatiquement à **une fois par heure** (moins de batterie) ; elle revient à ton choix si le push tombe.
- Le statut du push est affiché en tête de la section Notifications.

## [0.3.0] - 2026-12-12

- **Push instantané** (Firebase) : alertes et MP arrivent en quelques secondes, via le service `pnr-push` sur SuperNAS. La vérification toutes les 15 min reste en secours, sans doublons.
- Le bouton **« Répondre »** apparaît sur les notifications de réponses, citations, mentions et MP.
- Réglages : statut du push (appuyer pour relancer l'enregistrement).

## [0.2.0] - 2026-12-12

- **Mises à jour automatiques** : l'appli vérifie chaque jour s'il existe une nouvelle version, prévient par une notification, puis la télécharge et l'installe en un appui. *Cette version est la dernière à installer à la main.*
- **Photos réduites avant l'envoi** : redimensionnées en JPEG (2048 px par défaut, réglable), orientation corrigée. Plus rapide, et fini la limite de taille des pièces jointes. Les GIF et les autres fichiers ne sont pas modifiés.
- **Répondre depuis la notification** : bouton « Répondre » sur les réponses, citations et mentions, et sur les MP, avec saisie directe dans la notification. *Disponible avec le push instantané.*
- **Pastille de non-lus** sur l'icône (alertes + MP).
- **Widget d'écran d'accueil** : compteurs d'alertes et de MP, et les 5 derniers messages du forum.
- Réglages : sections « Photos » et « Mises à jour ».

## [0.1.0] - 2026-12-09

Première version.

- Le forum dans l'appli, avec le thème SMF actuel
- Mode jour / nuit : automatique, jour ou nuit forcé (icône 🌙)
- Notifications Android : alertes SMF, messages privés, nouveaux messages en option (vérification toutes les 15 min)
- Tirer pour rafraîchir, retour arrière, liens externes dans le navigateur
- Envoi de photos et fichiers (galerie ou appareil photo), téléchargements, YouTube en plein écran
- Raccourcis sur l'icône : Non lus, Réponses, MP, Alertes
- Les liens potesnroll.com s'ouvrent dans l'appli
- Réglages : taille du texte, page d'ouverture, fréquence des notifications
- Icône provisoire
