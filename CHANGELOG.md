# Changelog

Toutes les versions de l'appli Android Potes'n'Roll.
Le numéro de version publié est celui de `version.txt`.

## [0.4.1] - 2026-12-13

- Aucun changement visible : l'appli devient adaptable à n'importe quel forum SMF 2.1. Toute la configuration propre au forum est dans `forum.properties` (voir `docs/ADAPTER.md`).

## [0.4.0] - 2026-12-13

Refonte complète de l'interface.

- **Barre d'onglets en bas** : Accueil, Non lus, Alertes, Messages et Plus, avec les pastilles de non-lus en direct. La feuille « Plus » reprend le menu du forum (Rechercher, Membres, Admin…), ton profil, l'apparence et les réglages.
- **Vrai thème sombre** pour le forum, écrit pour le thème SMF (fini l'assombrissement approximatif d'Android), et affichage retouché pour le téléphone : pleine largeur, en-tête du forum masqué une fois connecté.
- **Nouvelle icône** (médiator « P'n'R ») et **écran de démarrage** : plus de flash blanc à l'ouverture.
- **Visionneuse d'images** : touche une image d'un message pour l'ouvrir en grand, zoomer, l'enregistrer ou la partager. Appui long sur un lien ou une image : copier, partager, ouvrir.
- **Connexion** : la durée « Toujours » est choisie d'office, pour rester connecté.
- **Notifications** : regroupées par type, avec un extrait du message et un bouton **Marquer comme lu** pour les alertes.
- **Réglages simplifiés** : l'essentiel sur un écran, le technique dans « Réglages avancés ».
- **Premier lancement guidé** : bienvenue, notifications, batterie.
- Nouvelle page « Forum injoignable » avec un bouton Réessayer.
- **Appli plus de deux fois plus légère** : 2,5 Mo au lieu de 6 Mo.
- Serveur : `pnr-push` envoie l'extrait des messages (à mettre à jour sur le serveur du forum).

## [0.3.3] - 2026-12-12

- Correctif d'affichage du menu en mode jour

## [0.3.2] - 2026-12-12

- Correctif des mises à jour automatiques (dépôt renommé)

## [0.3.1] - 2026-12-12

- Modification mineure sur le système de notifications

## [0.3.0] - 2026-12-12

- **Push instantané** (Firebase) : alertes et MP arrivent en quelques secondes, via le service `pnr-push` sur le serveur du forum. La vérification toutes les 15 min reste en secours, sans doublons.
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
