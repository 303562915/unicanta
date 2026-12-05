<div align="center">

# Canta · unicanta

**Désinstaller les applications système sans root**

[简体中文](README.zh-CN.md) | [English](README.md) | [繁體中文](README.zh-TW.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Русский](README.ru.md) | [Español](README.es.md) | **Français** | [Deutsch](README.de.md) | [Português (BR)](README.pt-BR.md) | [Tiếng Việt](README.vi.md) | [Türkçe](README.tr.md) | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

Basé sur le projet amont Canta, avec l'autorisation de [Shizuku](https://shizuku.rikka.app/),
nom de paquet `io.github.a303562915.unicanta`, nom de code interne **unicanta**.

</div>

---

## Ce que ce fork apporte

Le Canta amont, c'est « choisir une app → appuyer sur la corbeille → désinstaller ». Cette branche ajoute
trois choses **avant et après la désinstallation** : savoir ce que vous supprimez (règles par appareil +
plans de la communauté), pouvoir repérer une erreur (signaux de sauvetage en cas de bootloop + garde-fous
pour les lots), et **ne pas dépendre des serveurs amont** (backend de télémétrie maison, entièrement
auto-hébergeable hors ligne).

| Axe | Amont | Ce fork |
|---|---|---|
| Langue de l'interface | Surtout l'anglais | Traduction complète en chinois, noms d'applications et libellés de réglages en chinois |
| ID de l'application | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| Backend de télémétrie | Serveur amont | Projet Supabase maison, ou `server/node` auto-hébergé en un seul fichier |
| Recommandations de désinstallation | Listes de debloat génériques | Règles de sécurité selon **marque / modèle / version de ROM** |
| Signal de sauvetage | Aucun | Nouvel événement `restored` (build inchangé mais paquet réinstallé = sauvetage manuel), compté à part dans le score |
| Désinstallation en masse | Exécution directe | Alerte avant les gros lots, avec la liste des « paquets installés depuis le lot précédent » |
| Plans de la communauté | Aucun | Envoi / lecture / votes / commentaires, déduplication par identité d'installation |
| Adaptation ROM | Certaines ROM ne donnent pas la liste des paquets | Contournement et point d'entrée d'autorisation pour la liste masquée sous HyperOS / MIUI |

---

## Principaux changements

### 1. Backend de télémétrie maison

Le client `util/Telemetry.kt` ne connaît que quatre RPC, changer de backend revient donc à changer deux constantes :

| RPC | Requête | Réponse |
|---|---|---|
| `challenge` | `{}` | `{challenge, sig}`, à usage unique, valable 10 minutes |
| `record` | `{payload, challenge, sig, x}` | `{ok, accepted}` |
| `package_scores` | `{}` | agrégat global par paquet |
| `package_scores_for` | `{p_rom, p_rom_version}` | agrégat de la ROM indiquée (`-1` = niveau famille) |

Deux implémentations du serveur, protocole strictement identique. Le dépôt public ne publie que la version
auto-hébergée ; **le côté base de données hébergée (schema, migrations, fixtures de scoring et instructions
de déploiement) n'est pas publié avec le dépôt**, il reste uniquement en local chez l'auteur.

- **Auto-hébergé en un seul fichier** : `server/node/server.mjs`, SQLite intégré (`node:sqlite`, sans compilation
  de modules natifs), `node server.mjs` suffit à démarrer, variables d'environnement `PORT` / `DB_PATH` / `RETENTION_DAYS` / `POW_K`.

Le client pointe par défaut vers le projet maison. La compilation n'a lieu que dans **GitHub Actions** et se
déclenche à chaque push (tests → Debug APK → Release APK, voir `.github/workflows/build.yml`) ; **aucune
compilation locale**, pour changer de backend de télémétrie il suffit de passer
`-Pcanta.telemetry.baseUrl` / `-Pcanta.telemetry.apiKey` dans Actions.

**La Proof of Work est identique à celle du client dans `util/Pow.kt`**, le serveur n'a pas besoin de faire
confiance à ce que rapporte le client :

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
通过条件：sha256(prefix) 前 8 字节大端 < floor(2^64 / (10000 * 事件数))
```

Un même challenge rejoué est refusé, et si le payload est altéré la vérification PoW échoue.

### 2. Événement `restored` et garde-fous des désinstallations en masse

Types d'événement : `uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**.

`restored` est nouveau dans ce fork : le paquet est réinstallé alors que le numéro de build n'a pas changé,
seul un humain peut l'avoir fait à la main. C'est la seule source de données pour « ce lot de désinstallations
a évité un bootloop », et le signal de plus fort poids dans le score.

Comportement d'interface associé : quand le lot est trop gros, `UnsafeSelectionDialog` s'affiche d'abord ;
les paquets apparus depuis le lot précédent sont nommés, et les lots récupérés ressortent à part dans la
liste (`RestoreSuspectsDialog`).

Seuils de score (définis par ce projet, l'amont ne les publie pas) :

```
uninstalls < 5                              -> INSUFFICIENT
restored / uninstalls >= 15%                -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% 且上面 <= 2%                -> SAFE
其余                                         -> UNCLEAR
```

### 3. Page de sécurité de l'appareil et règles de désinstallation

`util/SafetyRules.kt` fait passer la question « ce paquet peut-il être supprimé ? » du nom de paquet à une
**décision par appareil** : les règles viennent de `files/safety_rules.json`, sont croisées par
`brand / model / rom / romVersion` et produisent trois niveaux `SAFE` / `RISKY` / `CRITICAL`. Le profil de
l'appareil (fingerprint compris) ne sert que localement et **n'est pas envoyé** — c'est précisément ce que
la télémétrie promet de ne pas transmettre.

`SafetyRulesScreen` comporte deux onglets : les règles qui correspondent à cet appareil + l'entrée vers les
plans de la communauté.

### 4. Plans de la communauté

`data/community/PlanRepository.kt` : un plan est un lot de paquets supprimés sur un téléphone et déjà validé
par un redémarrage. Envoi, lecture complète, votes et commentaires sont pris en charge ; chaque installation
a une identité propre et seul l'auteur peut supprimer son plan ; les envois de test sont marqués et n'entrent
pas dans le classement normal. Ces objets sont fournis par la base de données du serveur, dont le schema
n'est pas publié avec le dépôt.

### 5. Refonte de l'interface

- Barre inférieure flottante en capsule `FloatingPillBar` : coins arrondis givrés, icône en haut et texte en bas, quatre entrées avec libellés chinois permanents ;
- Le premier onglet devient un **classement des désinstallations par votes** ;
- Lignes de liste plus denses, état sélectionné en capsule plus large ;
- **Page astuces système** (`TweaksScreen` + `util/RomTweaks.kt`) : tri en cinq groupes Xiaomi / OPPO / vivo / Huawei / Samsung,
  le groupe de l'appareil courant en premier, le titre indique directement « Disponible sur cet appareil » au lieu du nom du fabricant suivi d'une ligne « votre système » ; uniquement ces cinq groupes, sans « autres » ni « général » ; le groupe contient des fonctions cliquables :
  restaurer toutes les applications désinstallées, un appui affiche d'abord un rappel pour confirmer combien seront réinstallées, puis elles sont restaurées une par une, avec la commande équivalente `pm install-existing` ;
- Page de détail d'un plan, boîte d'envoi, liste des commentaires.

### 6. Adaptation ROM et permissions

- `hasInstalledAppsPermission()` passe explicitement par `packageManager.checkPermission(...)`,
  sinon sur certaines ROM la vérification de permission renvoie toujours `false` ;
- Demande de `com.android.permission.GET_INSTALLED_APPS` à l'exécution ;
- La liste des paquets est lue en priorité depuis le runtime privilégié ; si ce n'est pas possible, une boîte de dialogue guide l'activation de l'interrupteur « liste des paquets » de la ROM (HyperOS / MIUI) ;
- Ce point d'entrée d'autorisation reste visible en permanence dans l'interface, il n'est pas enfoui dans les réglages.

### 7. Build et CI

- `applicationId` propre, R8 activé en release avec les règles keep manquantes ajoutées ;
- Délai ajouté au téléchargement du wrapper Gradle pour éviter que la CI reste bloquée sur la distribution ;
- **Aucune compilation locale** : `build.yml` compile automatiquement à **chaque push** — tests → Debug APK →
  Release APK (uniquement si une clé de signature est configurée), les artefacts et rapports de tests sont conservés en artifact ;
- `fork-ci.yml` lance les tests communs sur **chaque branche** et produit un debug APK ; en `workflow_dispatch`,
  il permet de remplacer l'endpoint et la key de télémétrie (`telemetry_base_url` / `telemetry_api_key`).

---

## Installation

Comme en amont : Shizuku est nécessaire (sur Android 16, la [version fork](https://github.com/thedjchi/Shizuku) est conseillée).

1. Installez et activez [Shizuku](https://shizuku.rikka.app/guide/setup/) ;
2. Installez l'APK produit par ce dépôt — prenez le paquet signé directement sur la
   [page de téléchargement](https://303562915.github.io/unicanta/) ou dans les
   [Releases](https://github.com/303562915/unicanta/releases), inutile de compiler vous-même ;
3. Choisissez une app → appuyez sur la corbeille.

> [!Warning]
> **Avertissement** : utilisation à vos risques et périls. Désinstaller une **application critique** provoque
> un bootloop, et seule une réinitialisation d'usine permet de s'en sortir.
> Certaines applications oplus sont connues pour refuser la désinstallation, voir l'issue #338 en amont.

## Compilation

**Aucune compilation locale** : toute la compilation a lieu dans GitHub Actions et **se déclenche automatiquement
à chaque push** (`push` sur n'importe quelle branche, y compris le déclenchement manuel `workflow_dispatch`).

Voir [`.github/workflows/build.yml`](.github/workflows/build.yml), une compilation complète comprend :

1. **Tests** : `:composeApp:desktopTest`, un échec bloque la suite ;
2. **Debug APK** : `:androidApp:assembleDebug`, artefact et SHA-256 envoyés en artifact ;
3. **Release APK** : `:androidApp:assembleRelease` (compression R8), exécuté seulement si le dépôt a configuré
   la clé de signature `CANTA_KEYSTORE_BASE64` (avec en plus `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`) ;
   sans configuration, la tâche est automatiquement ignorée et les tests ainsi que le Debug APK sont produits
   normalement. **Lors d'un push sur master, ce job ne tourne pas** : dans le même push, `development-release.yml`
   produit déjà un APK signé, recompiler ne ferait que brûler un runner pour rien ; un `workflow_dispatch`
   manuel le lance quand même.

Pour pointer temporairement vers un autre backend de télémétrie, utilisez les deux entrées de dispatch de
`fork-ci.yml` : `telemetry_base_url` / `telemetry_api_key` (`build.yml` n'a pas ce groupe d'entrées). Inutile
de préparer un JDK ou un cache Gradle en local.

## Régression locale

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

Couvre : écriture normale, rejeu de challenge refusé, payload altéré → échec PoW, type d'événement invalide,
les cinq verdict, requêtes au niveau version de ROM et au niveau famille, `purge_raw_events`.

Les tests de migration côté base de données hébergée (PGlite + migrations + assertions sur les plans/commentaires)
se font en local et ne sont pas publiés avec le dépôt.

## Confidentialité

- Seuls `brand` / famille de ROM / version majeure de ROM / SDK sont stockés, ainsi que le type d'événement et le seau du lot ;
- Modèle, numéro de build, fingerprint et ID d'installation ne sont **jamais envoyés** ;
- Les événements bruts sont supprimés au bout de 35 jours par `purge_raw_events()`, seuls les agrégats restent ;
- Les tables brutes ont RLS activé et **aucune policy** : anon ne peut appeler que des RPC, une lecture directe
  de la table ne donne rien ; les fonctions internes ne sont pas ouvertes à `anon` / `authenticated`.

## Arborescence

| Chemin | Contenu |
|---|---|
| `composeApp/` | UI et logique métier partagées (Compose Multiplatform) |
| `androidApp/` | Enveloppe Android, manifeste, icônes |
| `desktopApp/` `webApp/` | Enveloppe bureau et web |
| `server/node/` | Backend auto-hébergé en un seul fichier + tests e2e |
| `docs/` | Site de documentation VitePress |
| `packages/` | Paquets auxiliaires liés à la plateforme |

## À faire connu

- Ce fork n'assure ni signature ni distribution de release ; `build.yml` sait déjà produire un Release APK
  une fois les secrets comme `CANTA_KEYSTORE_BASE64` configurés, et ignore automatiquement cette tâche sinon.

## Remerciements

- **Canta** : la base de ce projet ;
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/) : source des listes de debloat et des recommandations de sécurité ;
  > Le client **ne se connecte pas directement** à l'amont : `bloat-list-sync.yml` synchronise chaque semaine
  > le `uad_lists.json` amont vers `site/bloat/bloat_list.json` de ce dépôt (avec un `_sync_meta.json` qui note
  > le commit amont), et l'application lit par défaut cette copie hébergée par nous.
  > Les contestations de niveau ne vont ni en amont ni dans la base de données, elles passent par
  > `site/bloat/level_fixes.json` de ce dépôt : pour demander un changement, ouvrez une issue selon
  > `.github/ISSUE_TEMPLATE/level-correction.md`, le mainteneur pose le label `level-fix-confirm`,
  > `bloat-corrections.yml` vérifie puis fusionne dans ce fichier, et en une semaine le changement s'applique
  > automatiquement sur tous les téléphones, sans publier de version.
- [@RikkaApps](https://github.com/RikkaApps) : Shizuku ;
- Icônes issues de [icon kitchen](https://icon.kitchen).

Empreinte SHA-256 du certificat du paquet de distribution amont (sert à vérifier le paquet **amont**, pas les artefacts de ce fork) :

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## Captures d'écran

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| Interface principale | Recherche | Désinstallation |

Les captures viennent de la version amont ; l'interface de ce fork est passée à une barre inférieure en capsule et à des libellés chinois.
