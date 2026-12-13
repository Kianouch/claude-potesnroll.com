# Potes'n'Roll — appli Android

Appli Android du forum SMF [www.potesnroll.com](https://www.potesnroll.com).

**📥 Télécharger : [dernière version](https://github.com/Kianouch/potesnroll.com-Android/releases/latest)** (fichier `.apk`, Android 8 minimum)

**📲 Première installation ? Suis le guide pas à pas : [Installer l'appli sur ton téléphone](docs/INSTALLATION.md)**
(ce qu'il faut autoriser pour une appli hors Play Store, Play Protect, batterie, mises à jour)

## Nouveautés

| Version | Date | Principaux changements |
|---|---|---|
| 0.6.0 | 13/12/2026 | Partager vers le forum, brouillons, suivi des sujets, reprise de lecture |
| 0.5.0 | 13/12/2026 | Version stabilisée de la nouvelle interface |
| 0.4.0 | 13/12/2026 | Refonte : onglets en bas, vrai thème sombre, nouvelle icône, visionneuse d'images, notifications enrichies |
| 0.3.3 | 12/12/2026 | Correctif d'affichage du menu en mode jour |
| 0.3.2 | 12/12/2026 | Correctif des mises à jour automatiques |
| 0.3.1 | 12/12/2026 | Modification mineure sur le système de notifications |
| 0.3.0 | 12/12/2026 | Push instantané (Firebase), bouton Répondre dans les notifications |
| 0.2.0 | 12/12/2026 | Mises à jour automatiques, photos réduites, réponse depuis la notification, pastille et widget |
| 0.1.0 | 09/12/2026 | Première version : forum, mode jour/nuit, notifications, raccourcis |

Détail complet : [CHANGELOG.md](CHANGELOG.md)

## Fonctions

- **Le forum, habillé pour le téléphone** : barre d'onglets en bas (Accueil, Non lus, Alertes, Messages, Plus) avec les pastilles de non-lus, et le menu du forum dans la feuille « Plus »
- **Mode jour / nuit** : un vrai thème sombre pour le forum, automatique ou forcé (Plus → Apparence)
- **Notifications instantanées** (push) : réponses, citations, mentions, j'aime, messages privés, avec un extrait du message, les boutons **Répondre** et **Marquer comme lu**
- **Visionneuse d'images** : toucher une image d'un message l'ouvre en grand (zoom, enregistrer, partager)
- **Partager vers le forum** depuis une autre appli (lien, texte, photos)
- **Brouillons** gardés sur le téléphone, **suivi** d'un sujet ou d'une section, **reprise** de la lecture
- **Photos réduites** avant l'envoi, depuis la galerie ou l'appareil photo
- **Mises à jour automatiques** de l'appli
- **Widget** d'écran d'accueil, **raccourcis** sur l'icône, liens potesnroll.com ouverts dans l'appli
- Connexion gardée automatiquement (durée « Toujours »), tirer pour rafraîchir, vidéos en plein écran

## Comment marchent les notifications

**Push instantané (FCM)** — si `app/google-services.json` est présent au build :
l'appli envoie son jeton à `https://www.potesnroll.com/pnr-push/register.php` (session SMF),
et le service `pnr-push` de SuperNAS surveille la base SMF (alertes, MP) et pousse chaque
nouveauté via Firebase en quelques secondes. Installation : voir `server/push/` ci-dessous.

**Vérification de secours** : l'appli vérifie aussi le forum en arrière-plan avec la session de
l'utilisateur (15 min par défaut, 1 fois par heure quand le push est actif). Les deux sont dédoublonnés.
Seule l'option « Tous les nouveaux messages » dépend uniquement de cette vérification.

- Il faut être connecté au forum dans l'appli (elle choisit d'office la durée de connexion « Toujours »).
- Sans le push, le délai peut atteindre 15 min (limite Android).
- *Réglages → Réglages avancés → Tester les notifications* affiche un diagnostic.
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

## Développement

- `app/src/main/assets/` : l'habillage du forum dans l'appli — `pnr.css` (jour), `pnr-dark.css` (généré par
  `tools/make_dark_css.py` à partir du thème SMF par défaut), `pnr-dark-extra.css` (retouches), `inject.js`.
- `tools/render_mock.py` : rend une maquette SMF avec cet habillage, pour vérifier le CSS sans téléphone.
- `tools/make_icon.py` : génère l'icône (médiator « P'n'R »).
- **Captures automatiques** : à chaque push, GitHub lance l'appli dans un émulateur (`tools/shots.sh`) et
  affiche le forum avec l'habillage (`tools/web_shots.py`). Les images sont dans les branches
  [`captures-appli`](https://github.com/Kianouch/potesnroll.com-Android/tree/captures-appli) et
  [`captures-forum`](https://github.com/Kianouch/potesnroll.com-Android/tree/captures-forum).
