# Adapter l'appli à ton forum SMF

Ce dépôt est l'appli Android du forum Potes'n'Roll, mais tout ce qui est propre à ce forum
tient dans **un seul fichier** : `forum.properties`. Tu peux en faire l'appli de ton forum.

## Ce qu'il te faut

- Un forum **SMF 2.1** en **HTTPS**, avec le **thème par défaut** (l'habillage et le mode nuit sont faits pour lui).
- Un compte GitHub (la compilation se fait toute seule sur GitHub Actions, gratuitement).
- Pour les notifications push (facultatif) : un accès root au serveur du forum (Debian/Ubuntu, MySQL ou MariaDB) et un compte Google pour Firebase.

L'appli est en français. Elle n'a été utilisée que sur un forum : attends-toi à quelques retouches.

## 1. Copier le dépôt

Sur GitHub : **Fork** (ou *Use this template*), puis dans ton dépôt, onglet **Actions** → active les workflows.

## 2. Remplir `forum.properties`

| Clé | Rôle |
|---|---|
| `app_name` | Nom affiché sous l'icône |
| `tagline` | Phrase d'accueil du premier lancement |
| `application_id` | Identifiant Android unique, par exemple `com.monforum.app`. **Ne le change plus ensuite.** |
| `forum_url` | Adresse du forum (le `boardurl` de `Settings.php`) |
| `extra_hosts` | Autre domaine du même forum (avec ou sans `www`), sinon vide |
| `github_repo` | `tonCompte/tonDepot` : sert aux mises à jour automatiques. Vide = désactivées |
| `color_brand`, `color_accent` | Fond de l'icône et couleur d'accent, en `#RRGGBB` |
| `icon_letters` | Lettres de l'icône (5 au plus). Vide = tu fournis ta propre icône (`ic_launcher_foreground.xml`) |
| `apk_name`, `key_alias` | Nom du fichier APK et alias de ta clé de signature |
| `user_agent_tag` | Marque ajoutée au User-Agent de l'appli |

## 3. Créer ta clé de signature

Sans clé stable, impossible de mettre à jour l'appli par-dessus une ancienne version.

```bash
keytool -genkeypair -keystore release.jks -storetype PKCS12 -alias MON_ALIAS \
  -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.jks > keystore-base64.txt
```

Dans ton dépôt : *Settings → Secrets and variables → Actions*, crée `KEYSTORE_BASE64` (contenu de
`keystore-base64.txt`) et `KEYSTORE_PASSWORD`. Mets le même alias dans `key_alias`.
**Garde `release.jks` en lieu sûr et ne le mets jamais dans le dépôt.**

## 4. Retirer ce qui appartient à Potes'n'Roll

- `app/google-services.json` : supprime-le (ou remplace-le par le tien, étape 6). S'il ne correspond pas à ton `application_id`, le push est simplement désactivé.
- `server/.well-known/assetlinks.json` : contient l'empreinte de la clé de Potes'n'Roll, remplace-la par la tienne (`keytool -list -v -keystore release.jks`).
- `docs/INSTALLATION.md`, `README.md`, `CHANGELOG.md` : à adapter pour tes membres.

## 5. Publier

Mets un numéro dans `version.txt` (par exemple `1.0.0`) et pousse sur `main`.
GitHub compile l'APK et la publie dans **Releases**. Chaque nouveau numéro publie une nouvelle version,
que les applis installées proposent toutes seules.

## 6. Notifications push (facultatif)

Sans cette étape, l'appli vérifie quand même le forum toutes les 15 minutes.

1. [Console Firebase](https://console.firebase.google.com) : crée un projet, ajoute une appli Android avec ton `application_id`, télécharge `google-services.json` et mets-le dans `app/`.
2. *Paramètres du projet → Comptes de service → Générer une nouvelle clé privée*. Copie ce fichier **sur le serveur du forum uniquement**, dans `/etc/pnr-push/service-account.json`.
3. Sur le serveur, en root :
   ```bash
   git clone https://github.com/tonCompte/tonDepot.git && cd tonDepot
   bash server/push/install.sh /chemin/du/forum
   ```
   Le script installe le service `pnr-push`, qui lit les alertes et les messages privés dans la base SMF
   et les envoie aux téléphones. Vérification : `pnr-push --tokens`, `pnr-push --test PSEUDO`.

## 7. Ouvrir les liens du forum dans l'appli (facultatif)

Copie ton `assetlinks.json` à la racine du site, pour qu'il réponde sur
`https://ton-forum/.well-known/assetlinks.json`.

## Limites connues

- **Thème** : seul le thème par défaut de SMF 2.1 (Curve2) est habillé. Avec un autre thème, le mode nuit sera approximatif : régénère `pnr-dark.css` avec `tools/make_dark_css.py` à partir des CSS de ton thème.
- **Base de données** : le service push ne gère que MySQL/MariaDB.
- **Flux RSS** : l'option « Tous les nouveaux messages » et le widget demandent les flux activés dans SMF.
