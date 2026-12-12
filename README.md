# Potes'n'Roll — appli Android

Appli Android du forum SMF [www.potesnroll.com](https://www.potesnroll.com).

**📥 Télécharger : [dernière version](https://github.com/Kianouch/potesnroll.com-Android/releases/latest)** (fichier `.apk`, Android 8 minimum)

**📲 Première installation ? Suis le guide pas à pas : [Installer l'appli sur ton téléphone](docs/INSTALLATION.md)**
(ce qu'il faut autoriser pour une appli hors Play Store, Play Protect, batterie, mises à jour)

## Nouveautés

| Version | Date | Principaux changements |
|---|---|---|
| 0.3.3 | 12/12/2026 | Correctif d'affichage du menu en mode jour |
| 0.3.2 | 12/12/2026 | Correctif des mises à jour automatiques |
| 0.3.1 | 12/12/2026 | Modification mineure sur le système de notifications |
| 0.3.0 | 12/12/2026 | Push instantané (Firebase), bouton Répondre dans les notifications |
| 0.2.0 | 12/12/2026 | Mises à jour automatiques, photos réduites, réponse depuis la notification, pastille et widget |
| 0.1.0 | 09/12/2026 | Première version : forum, mode jour/nuit, notifications, raccourcis |

Détail complet : [CHANGELOG.md](CHANGELOG.md)

## Fonctions

- Le forum dans l'appli, avec le thème SMF actuel
- **Mode jour / nuit** : automatique (comme le téléphone), jour ou nuit forcé, via l'icône 🌙
- **Notifications Android** : alertes SMF (réponses, citations, mentions, j'aime), messages privés, et en option tous les nouveaux messages
- Tirer pour rafraîchir, bouton retour, liens externes dans le navigateur
- Envoi de photos et fichiers (galerie ou appareil photo), téléchargements
- Vidéos YouTube en plein écran
- Raccourcis (appui long sur l'icône) : Non lus, Réponses, MP, Alertes
- Les liens potesnroll.com reçus ailleurs s'ouvrent dans l'appli
- **Mises à jour automatiques** de l'appli (vérification quotidienne, installation en un appui)
- **Photos réduites** avant l'envoi (taille réglable)
- **Répondre depuis la notification** (alertes de sujet et MP, avec le push)
- **Pastille de non-lus** et **widget** d'écran d'accueil (compteurs + derniers messages)
- Réglages : taille du texte, page d'ouverture, fréquence des notifications, photos, mises à jour

## Comment marchent les notifications

**Push instantané (FCM)** — si `app/google-services.json` est présent au build :
l'appli envoie son jeton à `https://www.potesnroll.com/pnr-push/register.php` (session SMF),
et le service `pnr-push` de SuperNAS surveille la base SMF (alertes, MP) et pousse chaque
nouveauté via Firebase en quelques secondes. Installation : voir `server/push/` ci-dessous.

**Vérification de secours** : l'appli vérifie aussi le forum en arrière-plan avec la session de
l'utilisateur (15 min par défaut, 1 fois par heure quand le push est actif). Les deux sont dédoublonnés.
Seule l'option « Tous les nouveaux messages » dépend uniquement de cette vérification.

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

## Service push sur SuperNAS

1. Clé du compte de service Firebase (console Firebase → Paramètres du projet → Comptes de service
   → Générer une nouvelle clé privée) copiée dans `/etc/pnr-push/service-account.json`.
   **Ne jamais la committer.**
2. En root :
   ```bash
   cd /root && git clone https://github.com/Kianouch/potesnroll.com-Android.git
   bash potesnroll.com-Android/server/push/install.sh /opt/sites/potesnroll.com/www
   ```
3. Vérifier : `journalctl -fu pnr-push`, `pnr-push --tokens`, `pnr-push --test PSEUDO`.

Mise à jour : `cd /root/potesnroll.com-Android && git pull && bash server/push/install.sh`
(sur SuperNAS, le clone d'origine s'appelle `/root/claude-potesnroll.com` : même commande dans ce dossier).

## Liens qui s'ouvrent dans l'appli (optionnel)

Copier `server/.well-known/assetlinks.json` dans le DocumentRoot du forum, pour qu'il réponde sur
`https://www.potesnroll.com/.well-known/assetlinks.json`.
