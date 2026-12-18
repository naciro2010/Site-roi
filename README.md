# R.O.I. · Run On Investment

Site officiel de **R.O.I — Run On Investment** : un événement de networking pour entrepreneurs, dirigeants, commerciaux et investisseurs. Le matin, une course de 5 ou 10 km entre les tours de Paris La Défense, départ commun à tous les participants. L'après-midi, des rencontres d'affaires dans Paris La Défense Arena, avec celles et ceux qui viennent de courir. Un seul dossard pour les deux. Première édition en septembre 2027.

> **R.O.I — Une course le matin. Des affaires l'après-midi.**

Le site est servi par **un backend Kotlin + Spring Boot** (`backend/`), qui porte aussi la préinscription, l'inscription, la connexion et l'espace personnel, sur une base **PostgreSQL**. Voir « La préinscription et la base de données », « Le backend » et « Le compte » plus bas.

## Identité visuelle : charte V4 (18/12/2026)

Le site applique la charte graphique V4 : celle de la V3 (craie, encre, terracotta, Archivo, le logotype), rendue plus sobre. Des titres en casse de phrase, de l'air, des cartes blanches aux angles adoucis, des filets fins qui prennent la couleur du texte, des ombres diffuses ; la terracotta devient un accent plutôt qu'un aplat (le hero est sur la craie, les sections alternent craie, papier et encre).

- **Palette** : craie `#EFEDE8`, encre `#111111`, terracotta `#B5412B` (accent sur fond clair et aplats), terracotta clair `#D9573C` (le même accent sur l'encre), gris `#8C877E`. Les cinq couleurs sont des variables CSS en tête de `assets/roi.css`.
- **Typographie** : une seule famille, Archivo variable, auto-hébergée (`fonts/`). 500-600 en largeur normale et casse de phrase pour les titres, 500 en petites capitales espacées pour les mentions, 400 pour le texte. JetBrains Mono n'est plus utilisée par ces pages.
- **Logotype** : `ROI`, sans points. R et I en Archivo 900 étendu, O en piste d'athlétisme à trois couloirs. Deux fichiers : `assets/logo.svg` (le dessin de référence, pour les grandes tailles) et `assets/logo-s.svg` (mêmes couloirs, intervalles élargis, pour la nav et le dossard, où le premier se boucherait). Les deux se posent en masque CSS par la classe `.logo` : le logo prend la couleur du texte, sa hauteur se règle par `height`. Le texte courant continue d'écrire « R.O.I. ».
- **Le dossard** : un prénom, un métier, une distance. Il se remplit pendant la saisie à l'inscription et se retrouve dans l'espace.
- **Nom** : le site dit « Run On Investment » partout (titres, métadonnées, pied de page, manifeste, image de partage) et signe « We run. We talk. We invest. ». Le compte Instagram garde son identifiant `runoninvest`.

**Le rythme (03/12/2026).** Le site était tassé : textes courants à 14–15 px dans un cadre de 1 320 px, blocs collés, moitié droite vide. Trois règles tiennent maintenant la page :

- **Une échelle d'espacement unique**, en variables CSS fluides (`--e-1` à `--e-5`, `--gouttiere`, en tête de `assets/roi.css`) : `--e-1` entre un titre et son texte, `--e-2` entre deux éléments d'un bloc, `--e-3` entre deux blocs, `--e-4` entre deux parties, `--e-5` en haut et en bas d'une section. Toute nouvelle marge verticale prend un de ces pas, jamais une valeur en pixels.
- **Un texte courant d'au moins 16 px**, en `rem` (il suit la taille choisie dans le navigateur) et fluide (`clamp`). Les mentions en capitales ne descendent pas sous 12 px.
- **La largeur sert** : l'en-tête d'une section (`.entete`) pose le titre à gauche et le chapô à droite sur grand écran ; les listes (`.rangee`) alignent numéro, libellé et texte sur trois colonnes ; les quatre règles (`.regles`) vont par deux.

Sur petit écran, les pastilles de la frise défilent sur une ligne (`.puces`) au lieu de s'empiler : la barre de défilement reste visible (fine), et un fondu aux bords indique qu'il y a une suite là où le navigateur sait l'animer au défilement. Le rappel fixe ne recouvre plus le pied de page. Le bloc de préinscription est un conteneur (`container-type`) : son titre et sa grille suivent sa largeur, pas celle de l'écran. Les sections sous la ligne de flottaison sont différées (`content-visibility:auto`, classe `.differee`).

**Où vit le style (08/12/2026).** Tout est dans `assets/roi.css`, et **le HTML ne porte plus aucun `style="…"`** (760 retirés). La feuille a trois couches (`@layer base, composants, utilitaires`) :

- **Jetons**, en tête de fichier. Espacement : `--p-1` à `--p-8` (4, 8, 12, 16, 24, 32, 48, 64 px) à l'intérieur d'un bloc, `--e-1` à `--e-5` entre les blocs. Texte : `--t-1` (12 px, le plancher) à `--t-9` (titre de page), plus `--t-chiffre` — dix tailles, contre vingt-neuf avant. Interlignes `--lh-*`, traits `--trait` / `--filet`, hauteurs de bouton `--h-btn` (52 px) et `--h-btn-s` (44 px). `--gris` ne sert plus qu'aux filets et au texte sur fond encre ; sur fond clair, le texte gris prend `--gris-texte` (`#66615A`, contraste 5,3:1).
- **Composants.** Titres nommés par rôle, sans trou : `titre-xl`, `titre-l`, `titre-m`, `titre-s`, `titre-xs`, et `chiffre` ; toute balise de titre en porte un. Mentions en capitales : `cap` et `cap-s`. Texte : `chapo`, `texte`, `note`. **Une seule famille de boutons** : `btn` + une couleur (`btn-terre`, `btn-craie`, `btn-contour`, `btn-contour-craie`, `btn-bascule`) + `btn-s` pour la petite taille ; `btn-lien` pour un bouton qui se lit comme un lien. Cases à cocher et boutons radio sont dessinés (`appearance:none`), avec leurs états. `onglet` ne désigne plus que les gros onglets 01/02/03 ; ceux de la maquette du téléphone sont `tel-onglet`.
- **Utilitaires** : une classe, une déclaration, toujours sur un jeton (`mt-3`, `gap-4`, `t-2`, `c-terre`, `trait-h`, `cols-l`…). Pour placer un bloc, on compose ces classes ; on n'ajoute ni style en ligne ni valeur en pixels.

Les seuls styles posés à l'exécution sont des largeurs calculées par le script (barre de progression de la nav, remplissage de la frise). Les créneaux de la frise ne sont plus des boutons sans nom : ce sont des décors cliquables, doublés par les pastilles, qui restent les vrais boutons. `v2/` (ancienne page) n'est pas concerné.

## Le positionnement : un événement de networking, pas une course avec afterwork

Le contenu dit d'abord ce qu'est R.O.I, en une phrase, dès le haut de page : un événement de networking pour entrepreneurs, dirigeants, commerciaux et investisseurs, qui commence par une course. Le ton est direct et professionnel : phrases courtes, peu de métaphores, une idée par paragraphe. La baseline des affiches (« L'impact après la ligne d'arrivée ») reste sur le sceau du concept ; la nav appelle la première section « Le concept ».

### Ce qu'on a emprunté aux formats qui existent déjà

Le contenu de l'accueil (programme de l'après-midi `04.2`, les règles de `04.3`, le laïus de `06`) adapte ce qui marche chez ceux qui courent déjà ensemble — sans les nommer sur le site :

| Format | Ce qu'on en garde |
|---|---|
| [Founders Running Club](https://foundersrc.com/) — 5–10 km « easy », puis café et *talks*, dans une soixantaine de villes | Départs par vagues d'allure « du rythme de conversation au chrono », le café d'arrivée, les « conversations debout » de quinze minutes par des fondateurs qui ont couru le matin, **zéro slide** |
| [Entrep'runners](https://www.entreprunners.fr/) (Lyon) — sortie mensuelle de dirigeants, 8–10 km sans chrono, apéro ensuite, « pas de badge, pas de slides, pas de chrono » | Les principes 01–04 (zéro pitch en course, toutes les allures, « l'après compte autant »), et l'argument que l'essentiel du retour se fait après l'effort |
| [GO Entrepreneurs](https://www.go-entrepreneurs.com/fr/paris) (Paris La Défense Arena) — rencontres flash de 6 minutes, networking par secteur | Les rendez-vous proposés avec un objet (recruter, lever, vendre, s'associer), les tables par secteur au déjeuner. **Pas** la durée fixe ni le chrono : un rendez-vous a un lieu et une heure, et n'existe que s'il est accepté des deux côtés |
| [JPMorgan Corporate Challenge](https://www.jpmorganchasecc.com/en/home), [B2RUN](https://sporsora.com/b2run-le-1er-evenement-de-running-des-entreprises/), [L'Afterwork Running](https://afterwork-running.fr/lyon) — courses d'entreprise, équipes de 4, village et soirée après la ligne | Les packs entreprises « à partir de quatre coureurs », la soirée qui prolonge la journée |

Le programme horaire de l'après-midi est **indicatif**, signalé en commentaire HTML : à arbitrer avec la production.

### Les formules : Dossard · Premium · Cercle

Section `06 / TARIFS`, sous les vagues (ancre `#formules`) : une ligne par formule, sans liste d'avantages. Aucune formule n'achète une meilleure course — elle change *quand* le réseau commence et combien de portes s'ouvrent après :

- **Dossard** (tarif de la vague) : la journée entière.
- **Premium** (sur demande) : l'annuaire ouvert dès validation, six demandes de rendez-vous à envoyer avant l'événement, le Salon de l'Arena, le dîner des fondateurs. Demande possible à tout moment depuis l'espace personnel.
- **Cercle** (sur cooptation, quarante places) : Premium, plus la table des investisseurs (avec les fonds présents, sans rendez-vous garanti : ce serait contraire à la règle de l'accord des deux), trois dossards invités, la place reconduite. Sur demande depuis l'espace, ou sur cooptation de deux membres.

**Les seuls prix affichés sur le site sont ceux des vagues** (350 / 400 / 500 €, entreprises sur devis), inchangés. Premium et Cercle n'ont pas de montant : leurs conditions « sont précisées à la validation ». Les dates des vagues vivent à trois endroits — `index.html`, `Referentiel.vagueCourante()` dans le backend et `roiVague()` dans `assets/roi.js` (pour le mode local) — à garder alignées.

> ⚠️ Contenus des formules et jauge du Cercle sont des **propositions** à arbitrer (commentaire HTML dans `index.html`).

## La préinscription et la base de données

**La préinscription est l'action principale du site.** Le formulaire est dans le hero de l'accueil (ancre `#preinscription`), et tout y ramène : le bouton de la nav, les cartes de distance, la vague ouverte, la finale, et sur petit écran un rappel fixé en bas dès que le formulaire sort de la vue. Elle prend une minute : prénom, nom, e-mail, métier, entreprise, profil, ce qu'on vient chercher, distance. Ni mot de passe, ni justificatif, ni paiement.

Ce qu'elle fait :

1. **Elle crée la ligne en base** et attribue la référence (`E01-001001`), qui ne changera plus.
2. **Elle garde la vague du jour** (code, nom, prix). Le dossier créé ensuite hérite de cette vague, même si la suivante a ouvert entre-temps.
3. **Elle rend un jeton d'onboarding** (192 bits, remis une seule fois). Le navigateur le garde (`localStorage`, clé `roi.pre`) : l'accueil affiche alors « ta place est gardée » au lieu du formulaire, et `/inscription/` se pré-remplit.
4. **Elle tend le lien vers l'app** : `{app}/?dossier={reference}&email={email}&jeton={jeton}`. L'app d'aujourd'hui relie déjà le dossard avec les deux premiers paramètres ; le troisième lui ouvre le profil complet (voir « Le pont vers l'app »).

Une même adresse ne se préinscrit qu'une fois : la seconde tentative répond `409` sans rien renvoyer ni modifier.

### La base : PostgreSQL

Le schéma vit dans `backend/src/main/resources/db/migration/` et il est appliqué par **Flyway** au démarrage : `V1__dossiers_et_sessions.sql`, `V2__invitations_et_profil_app.sql`, `V3__signalements.sql`, puis un nouveau fichier pour chaque évolution, jamais de modification d'un fichier déjà joué.

**Une seule table, `dossiers`, porte toute la vie d'une personne** : la préinscription est un dossier à l'état `preinscrit`, sans mot de passe. Créer le compte met à jour la même ligne (`etat` passe à `demande`, puis `justificatif → valide → paye`).

| Colonne | Contenu |
|---|---|
| `id` (UUID), `reference`, `email` | Identité de la ligne. `reference` et `email` sont uniques ; la référence sort de la séquence `dossier_numero` |
| `prenom`, `nom`, `fonction`, `entreprise`, `profil`, `objectif`, `distance` | Saisis à la préinscription, modifiables depuis l'espace |
| `mdp`, `voie`, `siren`, `sas`, `formule` | Arrivent à la création du compte. `mdp` est `NULL` tant que ce n'est qu'une préinscription |
| `vague_code`, `vague_nom`, `vague_prix` | La vague gardée le jour de la préinscription |
| `etat` | `preinscrit → demande → justificatif → valide → paye` (contrainte `CHECK`) |
| `jeton` | Jeton d'onboarding : le lien personnel vers l'app, et la clé de l'app |
| `code_invitation`, `parrain_id` | Le code que ce membre donne pour inviter ; qui l'a invité (migration `V2`) |
| `bio` | Quelques lignes de présentation, écrites dans l'app |
| `source` | `utm_source` du lien d'arrivée, s'il y en avait un |
| `consenti_le`, `preinscrit_le`, `inscrit_le`, `app_le`, `cree`, `maj` | Dates (`TIMESTAMPTZ`). `app_le` : première fois que l'app a signalé la fin de son onboarding |

La table `sessions` garde l'empreinte SHA-256 du cookie, jamais le cookie, et tombe avec le dossier (`ON DELETE CASCADE`).

**L'app partage cette base**, par l'API (voir « Le pont vers l'app ») : c'est une application de navigateur, elle ne se connecte pas à PostgreSQL directement.

**Reprise de l'ancien stockage.** Si des comptes existent encore dans le `comptes.json` de l'ancien serveur Node, poser `ROI_REPRISE_JSON=/chemin/vers/comptes.json` : au démarrage, ils sont insérés avec leur référence, leur vague, leurs dates et leur mot de passe (le hachage scrypt est au même format : chacun se connecte comme avant). Une adresse déjà en base est laissée telle quelle ; les sessions ne sont pas reprises.

### Récupérer les données : l'export d'administration

`GET /api/admin/dossiers`, fermé (404) tant que la variable `ROI_ADMIN_TOKEN` n'est pas posée. Avec le jeton en `Authorization: Bearer …` :

```bash
curl -H "Authorization: Bearer $ROI_ADMIN_TOKEN" "https://www.runoninvestment.com/api/admin/dossiers"                        # JSON, avec le décompte par état
curl -H "Authorization: Bearer $ROI_ADMIN_TOKEN" "https://www.runoninvestment.com/api/admin/dossiers?format=csv" -o roi.csv   # pour un tableur
curl -H "Authorization: Bearer $ROI_ADMIN_TOKEN" "https://www.runoninvestment.com/api/admin/dossiers?etat=preinscrit"        # les préinscriptions seules
```

Chaque ligne porte `lien_app`, le lien d'onboarding personnel : c'est lui qu'on envoie par e-mail pour faire entrer les préinscrits dans l'app (`ROI_APP_URL` change l'adresse de l'app, par défaut `https://roi-mvp.up.railway.app`). Le hachage du mot de passe ne sort jamais.

> ⚠️ **À arbitrer.** Le site promet que la préinscription « bloque le tarif de la vague en cours » : c'est la règle déjà annoncée pour la création du compte, avancée d'une étape. Si ce n'est pas l'engagement voulu, changer la phrase dans `index.html` (hero, tarifs, finale) et `CompteController.inscrit`.

> ⚠️ **Le serveur n'envoie aucun e-mail.** La confirmation n'existe qu'à l'écran et dans le navigateur. Qui change d'appareil retrouve sa préinscription en créant son compte avec la même adresse (même ligne, même référence) ; pour l'app, il faut lui renvoyer son `lien_app` depuis l'export.

## Le backend : Kotlin, Spring Boot, PostgreSQL

`backend/` est un projet Gradle : **Kotlin 2.5, Spring Boot 4.2, Java 21**, PostgreSQL par `JdbcClient` (du SQL écrit à la main, pas d'ORM), schéma par Flyway. Il produit un seul jar, qui contient aussi le site statique.

| Fichier (`backend/src/main/kotlin/fr/runoninvest/site/`) | Rôle |
|---|---|
| `SiteApplication.kt` | Le point d'entrée, les propriétés `roi.*`, la lecture de `DATABASE_URL` |
| `dossier/Dossier.kt` · `DossierRepository.kt` | La ligne de la table et le seul endroit qui parle SQL |
| `dossier/Referentiel.kt` | Les listes fermées (distances, sas, profils, objectifs, formules) et la vague du jour |
| `dossier/RepriseJson.kt` | La reprise de l'ancien `comptes.json` |
| `api/PreinscriptionController.kt` | `POST /api/preinscription`, `GET /api/sante` |
| `api/CompteController.kt` | `POST /api/inscription`, `/api/connexion`, `/api/deconnexion`, `GET`·`PATCH /api/moi` |
| `api/AppController.kt` | L'app sur la même base : `GET`·`POST /api/onboarding`, `GET /api/dossier`, `GET /api/invitation`, `/api/app/connexion`, `/api/app/invitations`, `/api/app/profil`, `/api/app/suppression`, `/api/app/signalement` |
| `api/AdminController.kt` | L'export `GET /api/admin/dossiers`, les signalements `GET /api/admin/signalements` |
| `api/Echanges.kt` · `Erreurs.kt` | Ce qui entre et sort de l'API ; toutes les erreurs en `{ "erreur": "…" }` |
| `securite/` | Mots de passe en scrypt, sessions par cookie, garde-fous par IP |
| `web/SiteConfig.kt` | Le CORS des deux routes de l'app, les redirections de dossier (`/pour-qui` → `/pour-qui/`), le cache |

**Le site statique reste à la racine du dépôt.** Gradle l'embarque dans le jar par liste blanche (`build.gradle.kts`, `val site`) : seuls ces fichiers sont servis. Une nouvelle page ou un nouveau dossier doit y être ajouté. Après une modification du HTML, du CSS ou du JS, relancer `./gradlew bootRun`.

**Sécurité.** Mots de passe en **scrypt** (sel par compte), session en cookie **HttpOnly / SameSite=Lax** (Secure derrière HTTPS), 10 essais de connexion ou de lecture par minute et par IP, 20 préinscriptions ou inscriptions par minute et par IP, corps d'API limité à 64 Ko. Le CORS n'est ouvert que sur les routes que l'app utilise : `/api/onboarding`, `/api/dossier`, `/api/invitation`, `/api/preinscription`, `/api/app/**`, `/api/sante`.

**Tests.** `./gradlew test` démarre le vrai serveur sur un vrai PostgreSQL (base `roi_test`, vidée à chaque lancement) et déroule 35 cas : statique, reprise de l'ancien JSON, préinscription, doublon, onboarding de l'app, CORS, passage de la préinscription au dossier, export, compte, session, invitations, profil écrit depuis l'app, garde-fous.

## Le compte : compléter son dossier, se connecter, le suivre

Après la préinscription, le parcours continue : **`/inscription/`** (pré-remplie depuis la préinscription, par le navigateur ou par `?pre={jeton}` ; mot de passe + ce que portera le dossard, dont **ce que vous venez chercher** + distance et **temps visé** + formule, avec l'aperçu du verso qui se remplit en tapant) → **`/espace/`** (les quatre étapes du dossier, la fiche, le dossard recto/verso, changement de formule, modification du profil) → **`/connexion/`** pour y revenir. Le lien « Connexion » de la nav devient « Mon espace » dès qu'une session est ouverte.

- **L'API** (`backend/`, voir « Le backend ») : `POST /api/preinscription`, `POST /api/inscription`, `POST /api/connexion`, `POST /api/deconnexion`, `GET|PATCH /api/moi`, `GET /api/sante`, `GET /api/admin/dossiers`, plus `GET|POST /api/onboarding` et `GET /api/dossier` — le pont vers l'app (voir plus bas). Créer un compte avec l'adresse d'une préinscription met à jour la même ligne : même référence, même vague.
- **Deux champs liés à l'accueil** : `objectif` (`recruter`, `financer`, `vendre`, `associer`, `pairs` ; imprimé au verso du dossard et quartier de l'Arena) et `sas` (le temps visé, qui fixe le groupe et l'heure de départ). Les sas dépendent de la distance (`5` → C1–C2, `10` → D1–D3, `21` → S1–S3) : un sas qui n'appartient pas à la distance, ou un changement de distance sans sas, retombe sur le premier sas de la distance, le départ le plus tôt. Les listes vivent dans `backend/…/dossier/Referentiel.kt` et `assets/compte.js` (mode local), à garder alignées avec les horaires de `index.html`. Les comptes créés avant l'ajout n'ont ni l'un ni l'autre : l'espace l'affiche sans erreur et les propose à la modification.
- **Données** : PostgreSQL, voir « La base » plus haut.
- **`assets/compte.js`** — le client du compte ; `assets/preinscription.js` est celui du formulaire de l'accueil, avec le même repli. Si le site est servi sans serveur (aperçu statique, GitHub Pages), il bascule en **mode local** : les comptes vivent dans le `localStorage` du navigateur, et un bandeau « aperçu sans serveur » le dit. Ce mode ne sert qu'à l'aperçu.
- **Ce que le serveur ne fait pas** (volontairement, pour l'instant) : la réception du justificatif (un `mailto:dossiers@runoninvestment.com` pré-rempli avec la référence du dossier), la validation (l'état `demande → justificatif → valide → paye` est dans les données mais ne change pas depuis le site), le paiement, la réinitialisation de mot de passe (par mail à contact@). Le SIREN est facultatif et n'est pas vérifié.
- **Tests** : `cd backend && ./gradlew test`, voir « Le backend ».

> ⚠️ **RGPD** : la base stocke nom, e-mail, fonction, entreprise, SIREN facultatif et un hachage de mot de passe, dès la préinscription pour les quatre premiers. La case de consentement de la préinscription dit à quoi servent les données et comment les faire supprimer (contact@), et la date du consentement est gardée (`consenti_le`). Il manque encore une politique de confidentialité à lier depuis les deux formulaires, et la suppression se fait à la main.

R.O.I s'adresse aux **entrepreneurs, intrapreneurs, cadres dirigeants et commerciaux** — plus les investisseurs et conseils. L'accès au dossard est donc **vérifié**, par l'une de trois voies au choix : extrait **Kbis**, **avis de situation SIRENE**, ou **cooptation employeur**. Un seul critère : exercer — ni seuil de chiffre d'affaires, ni taille d'entreprise minimum, ni chrono à tenir.

Ce discours vit à deux endroits : la section `05 / POUR QUI` de la page d'accueil (les quatre publics du cahier des charges et le bloc « Admission sur dossier » qui résume les trois justificatifs), et la page dédiée `/pour-qui` qui déroule les six familles de profils, l'admission (justificatifs, parcours du dossier, données), `04 / VOS RENCONTRES, VOS RÈGLES` (ce que les autres voient ou non, une demande qui expire sans notification, la borne du jour J) et une FAQ de douze questions. Le JSON-LD `FAQPage` a été régénéré à partir des questions affichées : les garder alignés.

> ⚠️ **À arbitrer avant mise en ligne** (signalé en commentaire HTML dans les deux pages) : le délai de réponse annoncé (48 h ouvrées), la validité du Kbis (3 mois), la politique de suppression des justificatifs — à faire relire côté RGPD — et les chiffres Paris La Défense, à confirmer sur la source officielle. L'arrivée en salle dans **Paris La Défense Arena** (devenue Plenitude Arena le 1er juillet 2026) et la jauge de **10 000 participants** viennent du cahier des charges de consultation (v1.0, sept. 2026), où le site indoor est encore « à confirmer ». Le site dit désormais « Run On Investment », comme ce document ; le domaine, les adresses e-mail et le compte Instagram restent sur `runoninvest`.

> **Reste à renseigner** : le lien LinkedIn du footer pointe encore sur `#` (marqué en commentaire dans les deux pages). Instagram est branché sur [@runoninvest](https://www.instagram.com/runoninvest/).

## Ce que le site reprend de la réponse à l'appel d'offres (17/12/2026)

La réponse des agences retenues pour la production (course et Arena) a fourni des éléments publiables, repris sur l'accueil et dans l'app :

- **Le nom de la salle** : Paris La Défense Arena s'appelle **Plenitude Arena** depuis le 1er juillet 2026. Le site la nomme ainsi dans les métadonnées, le haut de page, la frise (`assets/roi.js`) et les tarifs ; « l'Arena » reste la forme courte.
- **Les tracés envisagés** : 5 km autour de l'Arena et du parc André-Malraux, 10 km par les Terrasses de Nanterre jusqu'aux bords de Seine, sans traverser la Seine. Présentés comme envisagés, soumis à Paris La Défense et à la préfecture.
- **Les services** (section 02, bloc `.regles` sous l'accès) : meneurs d'allure, zéro plastique et médaille en bois, accès 100 % en transports, accessibilité PSH, retrait des dossards la veille ou l'avant-veille, photos, statistiques et classements par entreprise dans l'app. Côté entreprises : capitaine d'équipe, facturation centralisée, classement par entreprise.

**Ce qui n'a pas été repris, faute d'arbitrage** : la date (la réponse recommande fin mars ou mi-avril 2028 plutôt que l'automne 2027), le jour (un jeudi), le départ par vagues au lieu du départ commun, une jauge de départ à 5 000 avec paliers à 7 500 et 10 000, des partenaires exposants dans l'Arena (le site dit « aucun stand commercial »), les packs équipes à 5, 10 et 25 dossards. Ni le budget, ni les agences, ni la veille concurrentielle ne sont publiés.

## Le dossier complet, les pièces et la billetterie des dossards (17/12/2026)

**Le dossier.** L'espace ne s'arrête plus au profil : identité (naissance, catégorie de classement, nationalité), coordonnées, activité, contact d'urgence, régime alimentaire, facturation. `GET /api/moi` rend `{ compte, dossier }` : la complétude rubrique par rubrique, les pièces, le billet, le journal du dossier. Après la validation, le prénom, le nom et la date de naissance ne se corrigent plus seuls : le dossard est nominatif.

**Les pièces.** Le justificatif se dépose dans l'espace (`POST /api/moi/pieces`, PDF, JPEG ou PNG reconnus à leurs premiers octets, 5 Mo, six pièces au plus). Elles sont gardées en base, relues par leur titulaire et par l'administration seulement, et **supprimées dès que le billet est émis** : il n'en reste que le nom et l'empreinte.

**L'entreprise : le répertoire public.** Le champ « Entreprise » de la préinscription, de l'inscription et de l'espace cherche dans l'API publique de l'État, [recherche-entreprises.api.gouv.fr](https://recherche-entreprises.api.gouv.fr) (SIRENE et RNE, ouverte, sans clé). Le navigateur n'appelle que `GET /api/entreprises?q=` ; c'est le serveur qui interroge le répertoire (3 s au plus, réponses gardées dix minutes, 40 recherches par minute et par IP) et n'en rend que le SIREN, la dénomination, la commune, le code NAF et l'état. Choisir une entreprise pose son SIREN ; le serveur le relit lui-même au répertoire et garde la date et la fiche publiée (`siren_verifie_le`, `entreprise_officiel`, migration V5), que l'administration lit dans la fiche et dans l'export. **Ce n'est jamais un passage obligé** : répertoire muet, entreprise étrangère ou en cours de création, la saisie reste libre et rien n'est bloqué. `ROI_ENTREPRISES_URL` vide coupe la recherche. Le script : `assets/entreprise.js`.

**Le PPS est obligatoire.** Le Parcours Prévention Santé ([pps.athle.fr](https://pps.athle.fr)) ou, à défaut, la licence FFA : son numéro se renseigne dans l'espace. Il compte dans la complétude, il est rappelé sur le billet, et **le poste de retrait ne remet pas le dossard sans lui** (résultat `incomplet`) : le titulaire le saisit depuis son téléphone, puis le billet se relit. Le serveur ne vérifie pas le numéro auprès de la FFA : le poste peut demander à le voir.

**La billetterie.** Les règles qu'elle tient (`billet/Billetterie.kt`), chacune couverte par `BilletterieTest` :

- un billet n'est émis que pour un dossier validé, contre un règlement enregistré par l'administration ; un même règlement (sa clé d'idempotence) n'émet qu'un billet ;
- un dossier n'a jamais deux billets en cours (index unique), un numéro de dossard n'est jamais réattribué (séquences : 10001… pour le 10 km, 50001… pour le 5 km) ;
- la jauge (`ROI_JAUGE`) n'est jamais dépassée, même quand deux règlements arrivent ensemble ;
- le code du billet (QR) est scellé par HMAC (`ROI_BILLET_SECRET`) ; le titulaire peut le renouveler, l'ancien est alors refusé ;
- un dossard ne se retire qu'une fois, même lu à huit postes au même instant ; chaque lecture est consignée ;
- le dossard ne change de mains que par une cession, vers une personne dont le dossier est validé et qui l'accepte ; un changement de distance passe par l'organisation et donne un nouveau numéro.

**Deux pages de service**, hors référencement : `/admin/` (instruction des dossiers, pièces, décisions, règlements, billets, exports ; jeton `ROI_ADMIN_TOKEN`) et `/controle/` (retrait des dossards au téléphone ou à la douchette ; jeton `ROI_CONTROLE_TOKEN`, qui ne donne accès qu'au contrôle).

**Ce qui reste à arbitrer.** Aucun prestataire de paiement n'est branché : le règlement est enregistré à la main dans `/admin/`. Le serveur n'envoie aucun e-mail (lien de règlement, cession, décision : à adresser à la main). La date qui fonde la majorité (1er septembre 2027, `JOUR_EVENEMENT`) et les plages de numéros sont des hypothèses à confirmer.

## La connexion unique : Keycloak

Le dossier `keycloak/` contient un Keycloak prêt à déployer sur Railway, avec sa propre base : image, royaume `roi`, pages et e-mails à la charte. Le guide complet est dans [`keycloak/README.md`](keycloak/README.md).

Le site et l'application partagent ce système : un seul accès pour les deux. Le backend vérifie les jetons d'accès de l'application selon OAuth 2.1 (signature, émetteur, audience, échéance).

Le site s'y branche par trois variables (`SSO_ISSUER`, `SSO_CLIENT_SECRET`, `ROI_SITE_URL`). Dès qu'elles sont posées, l'accès se crée et s'ouvre chez Keycloak, et le dossier ne peut être constitué que par la personne dont l'adresse e-mail a été vérifiée ; le site ne demande ni ne garde plus de mot de passe. Sans elles, le site fonctionne comme avant, avec ses propres mots de passe.

## Le pont vers l'app

À côté du site vit **l'app R.O.I** — une application React séparée, sur sa propre origine, où le réseau continue toute l'année : l'annuaire de celles et ceux qui courent, les rendez-vous acceptés des deux côtés, la messagerie sans échange de coordonnées, les sorties entre deux éditions. Le site ne la contient pas ; il lui tend un pont dans les deux sens. **L'app lit et écrit la même base, sous le jeton du membre** : la fin de son introduction, son profil, la préinscription d'un invité. Ce qui engage le dossier (formule, distance, justificatif, mot de passe) passe toujours par `/espace/` et la session du site.

**Adresse de l'app** : par défaut `https://roi-mvp.up.railway.app` (l'app déployée sur Railway), partout — `assets/roi.js`, `assets/compte.js`, et en dur dans les `href` de `index.html` pour le cas sans JS. Pour la changer sans toucher au code (domaine définitif, environnement de recette) : poser `data-app="https://…"` sur le `<body>` de la page — le JS le lit et retombe sur la valeur par défaut sinon.

- **Depuis le site vers l'app.** Sur l'accueil, la section `05 / L'APP` et le lien « L'app » du footer (classe `lien-app`, cible réglée par `roi.js`, `target="_blank"`). Depuis l'espace, la section `T+ / L'APP — TOUTE L'ANNÉE` porte le bouton « Ouvrir mon dossard dans l'app » : `compte.js` y pose le **lien profond** `{app}/?dossier={reference}&email={email}` (les deux valeurs encodées) — c'est avec ce couple que l'app retrouve le dossard. Le formulaire d'inscription l'annonce d'une ligne sous le consentement.
- **L'onboarding de l'app : `GET /api/onboarding?jeton=…`** (répond aussi en `HEAD`). C'est la lecture faite pour reprendre la préinscription dans l'app sans rien redemander. Le jeton arrive par le lien profond (`&jeton=…`, depuis la confirmation de préinscription ou depuis le `lien_app` de l'export).
  - `200` → `{ onboarding: { reference, email, prenom, nom, fonction, entreprise, profil, objectif, distance, sas, formule, vague, etat, edition: '01', compte, onboarde } }`. `compte` : un mot de passe existe, l'espace est ouvert. `onboarde` : l'app a déjà signalé la fin de son onboarding.
  - `400` sans jeton, `404` si le jeton est inconnu, `429` au-delà de 10 lectures par minute et par IP.
  - **`POST /api/onboarding` `{ jeton }`** : à appeler quand l'onboarding est terminé dans l'app. Note la date une seule fois (`app_le`), ne change rien d'autre, rend le même objet. C'est ce qui permet de savoir, dans l'export, qui est entré dans l'app.
  - Jamais le SIREN, la voie de justificatif ni le hachage. L'e-mail est rendu, parce que le jeton est personnel : qui le présente est la personne elle-même.
  - Côté app, tout passe par `src/lib/membre.js` (dépôt `roi`) : le jeton lu dans l'adresse, le profil repris, `POST /api/onboarding` à la fin de l'introduction.
- **L'app partage la base du site.** Elle n'a pas la sienne : le jeton du membre signe ce qu'elle lit et écrit ici (120 appels par minute et par IP).
  - **`GET /api/invitation?code=…`** → `{ invitation: { code, parrain: { prenom, nom, fonction, entreprise } } }` : qui invite, avant le formulaire. `404` si le code n'existe pas.
  - **`POST /api/preinscription`** accepte `invitation` (le code d'un membre), depuis le site (`/?invitation=CODE`) comme depuis l'app. Le dossier créé garde son parrain (`parrain_id`), sa voie passe à `cooptation`, sa source à `invitation`. Un code inconnu répond `422` et ne crée rien.
  - **`POST /api/app/connexion`** `{ email, mdp }` → `{ onboarding, jeton }` : entrer dans l'app avec le compte du site. Aucun cookie n'est posé.
  - **`GET /api/app/invitations?jeton=…`** → `{ code, invites: [{ prenom, nom, fonction, entreprise, etat, le }] }` : celles et ceux que le membre a invités. Jamais leur e-mail.
  - **`PATCH /api/app/profil`** `{ jeton, prenom?, nom?, fonction?, entreprise?, profil?, objectif?, bio? }` → `{ onboarding }` : le profil modifié dans l'app s'écrit dans la même ligne. Un champ vidé garde sa valeur, une valeur hors liste est ignorée.
  - **`POST /api/app/suppression`** `{ jeton }` → `{ ok: true }` : le membre supprime son compte depuis l'app (exigé par l'App Store et Google Play). La ligne est effacée tout de suite, ses sessions avec.
  - **`POST /api/app/signalement`** `{ jeton?, name, motif, detail? }` → `{ ok: true }` : un membre ou un contenu signalé depuis l'app. À lire avec `GET /api/admin/signalements` (jeton d'administration), et à traiter sous 24 h.
  - `onboarding` porte en plus `invitation` (le code du membre), `parrain` (qui l'a invité, ou `null`) et `bio`.
  - Le lien d'invitation est `{app}/?invitation=CODE` : l'app affiche qui invite, prend prénom, nom, e-mail, métier, entreprise, objectif et distance, et entre.
- **Depuis l'app vers le site : `GET /api/dossier?reference=E01-000123&email=x@y.z`** (répond aussi en `HEAD`). Les deux paramètres sont **obligatoires** ; la référence est comparée sans tenir compte de la casse ni des espaces, l'e-mail en minuscules.
  - `200` → `{ dossier: { reference, prenom, nom, fonction, entreprise, profil, objectif, distance, sas, formule, vague, etat, edition: '01' } }`.
  - `400` → `{ erreur: 'Référence et e-mail requis.' }` s'il manque l'un des deux.
  - `404` → `{ erreur: 'Aucun dossier avec cette référence et cet e-mail.' }` — **le même message** que la référence ou l'e-mail soit faux, pour ne rien laisser énumérer.
  - `429` → même garde-fou que la connexion, **10 essais par minute et par IP** (compteur partagé avec `POST /api/connexion`).
  - `405` pour toute autre méthode : sur cette route, l'app lit, elle n'écrit pas.
  - Une préinscription se relit aussi par cette route (`etat: 'preinscrit'`, `sas: null`) : le lien profond fonctionne donc dès la préinscription, sans attendre le compte.
  - **Ce que la réponse ne contient jamais** : l'e-mail, l'`id`, le SIREN, la voie de justificatif, le hachage de mot de passe, les dates de création et de mise à jour.
- **CORS.** L'endpoint est fait pour être appelé depuis une autre origine : `Access-Control-Allow-Origin: *` dès que la requête porte un en-tête `Origin` (ce que fait tout navigateur depuis une autre origine), et `Vary: Origin`. Le préflight (`OPTIONS` avec `Origin` et `Access-Control-Request-Method`) répond `200` avec `Access-Control-Allow-Methods` et `Access-Control-Max-Age: 86400` : `GET`, `HEAD` sur `/api/dossier`, plus `POST` et l'en-tête `Content-Type` sur `/api/onboarding`. Une méthode non prévue reçoit `403`. Aucun cookie n'entre en jeu : la session du site reste `SameSite=Lax`, hors de portée de l'app.

## La préinscription en trois questions, puis la caisse

Le formulaire de l'accueil tient en trois écrans courts : **vous** (prénom, nom, e-mail), **votre entreprise** (retrouvée dans l'annuaire, puis la fonction et l'objectif), **votre course** (5 ou 10 km, l'accord). Une seule étape est à l'écran à la fois : la carte s'ajuste à son contenu. Le profil n'est plus demandé ici : il l'est dans le dossier.

Vient ensuite **la caisse** (`assets/caisse.js`), telle qu'elle sera une fois le prestataire de paiement branché : Apple Pay, Google Pay et PayPal en un geste (chacun ouvre sa feuille de confirmation), ou la carte bancaire, avec ses contrôles (numéro et clé de Luhn, marque reconnue, expiration, cryptogramme) et la vérification 3-D Secure de la banque.

> ⚠️ **Le prestataire de paiement est simulé, en mode test.** Rien n'est débité, et la caisse porte la mention « Mode test ». Le numéro complet, l'expiration et le cryptogramme ne quittent jamais le navigateur : seuls la marque et les quatre derniers chiffres sont envoyés et gardés. Un règlement simulé **ne confirme pas le dossard** : il ne change pas l'état du dossier et n'émet aucun billet. Le jour où le compte est ouvert, une implémentation de l'interface `Psp` (backend, `PaiementController.kt`) remplace `PspSimule`, et `ROI_PAIEMENT` passe à `ferme`.

Les cartes d'essai, comme chez les prestataires :

| Carte | Issue |
|---|---|
| `4242 4242 4242 4242` | acceptée |
| `4000 0025 0000 3155` | acceptée après la vérification 3-D Secure |
| `4000 0000 0000 0002` | refusée par la banque |
| `4000 0000 0000 9995` | refusée, fonds insuffisants |
| `…0069` | refusée, carte expirée |

- **Ce que fait le règlement simulé** : `POST /api/paiement { jeton, moyen, carte?: { marque, fin } }` demande l'accord du prestataire simulé, puis enregistre une ligne dans `paiements_simules` (mode `simulation`, prestataire `simule`, reçu `SIM-…`, détail « Visa •••• 4242 » ou « Apple Pay », montant de la vague gardée) et rend le reçu. Un refus répond `402 { erreur, refus }` et n'enregistre rien. La table `paiements`, elle, ne porte que les règlements encaissés de la billetterie. Régler deux fois rend le même reçu. `GET /api/paiement?jeton=` le relit.
- **Ce que voit la personne** : « Votre place est réservée », le reçu (« Visa •••• 4242 · mode test »), et le bouton vers l'application (son lien personnel l'y identifie). Les étapes de l'admission restent celles du dossier : un règlement simulé n'en coche aucune.
- **« Régler plus tard »** garde la préinscription ; le bouton « Régler mon dossard » reste dans la confirmation.
- **L'export d'administration** porte une colonne `paiement` : `simulation` pour ces dossiers, vide sinon ; la colonne `dossard` porte le numéro du billet émis.
- `/api/sante` annonce `paiement: simulation | ferme` ; en `ferme`, le formulaire s'arrête à la préinscription, comme avant.

## L'entreprise : les propositions de l'annuaire public

À la préinscription, le champ « Entreprise » propose les entreprises qui correspondent à ce qui est tapé (un nom, un SIREN ou un SIRET). En choisir une pose le nom exact et garde son **SIREN**, qui pré-remplit ensuite le dossier et accélère son instruction. Rien n'oblige à choisir : le champ se remplit aussi à la main.

- **La source** : l'[API Recherche d'entreprises](https://recherche-entreprises.api.gouv.fr) de l'État. Ouverte, gratuite, sans clé ni compte, limitée à 7 appels par seconde. Elle ne rend que des données publiques (répertoire Sirene) et ne couvre que les entreprises françaises.
- **La route** : `GET /api/entreprises?q=` rend `{ disponible, entreprises: [{ siren, nom, ville, codePostal, cp, activite, naf, active }] }`, six au plus ; une entreprise cessée reste trouvable et le dit. Le site interroge l'annuaire lui-même (`dossier/Entreprises.kt`) : réponses gardées dix minutes, 40 recherches par minute et par adresse. Une seule recherche sert l'accueil, l'inscription, l'espace et l'application.
- **Jamais bloquant** : si l'annuaire ne répond pas, la liste est vide et la préinscription continue comme avant.
- **Où** : le formulaire de l'accueil (`assets/preinscription.js`) et la préinscription sur invitation dans l'app.

## Strava et les montres

Un membre peut relier son compte Strava depuis l'app (Profil → Strava et montre). Ses courses reviennent alors dans son plan d'entraînement : les séances courues se cochent seules. Les montres passent par là : Garmin, Apple Watch, Coros, Polar et Suunto envoient déjà leurs sorties à Strava.

- **Ce qui est demandé à Strava** : la lecture des activités (`activity:read`), rien d'autre. Rien n'est publié.
- **Ce que le backend garde** : les jetons du membre (table `strava`, une ligne par dossier, effacée avec lui). Aucune sortie n'est stockée : elles sont relues chez Strava à la demande, sur dix semaines.
- **Ce que l'app reçoit** : pour chaque course, le jour, la distance, la durée, et à combien elle a été courue. Jamais un jeton Strava.
- **Les routes** : `GET /api/app/strava` (proposé ? relié ?), `POST /api/app/strava/depart` (l'adresse de la page d'accord), `GET /api/strava/retour` (le retour de Strava, qui ramène à l'app avec `?strava=ok|refus|erreur`), `GET /api/app/strava/sorties`, `POST /api/app/strava/deconnexion` (retire l'accord chez Strava et efface les jetons). `/api/sante` annonce `strava: true|false`.

**À faire une fois** : créer l'application sur strava.com/settings/api, y poser comme « domaine du rappel d'autorisation » le domaine du site (celui de `ROI_SITE_URL`), puis renseigner `STRAVA_CLIENT_ID` et `STRAVA_CLIENT_SECRET` sur le service. Sans elles, l'app n'affiche pas le bouton. Une application Strava neuve est limitée à un seul athlète : demander l'élargissement à Strava avant l'ouverture, et respecter sa charte (bouton « Se connecter avec Strava », mention « Fourni par Strava »).

## SEO, partage & confort

- **Image de partage** `og.png` (1200 × 630, générée depuis le design system) branchée en `og:image` / `twitter:image` sur `/` et `/pour-qui`, avec `canonical` et `og:url`.
- **Icônes** : `favicon.svg` (le O en piste du logotype, encre sur terracotta), `favicon-32.png`, `apple-touch-icon.png`, `icon-512.png`, `site.webmanifest`.
- `robots.txt` (exclut `/v2/`) et `sitemap.xml` (`/` et `/pour-qui/`). Les pages de compte sont en `noindex`. Domaine de référence : `https://www.runoninvestment.com/`.
- **JSON-LD** : `url`, `image`, `inLanguage` sur l'événement, `url` sur les offres.
- **Robustesse** : contenu visible sans JavaScript (`.no-js`), `.sr-only` pour le `<h1>` d'accueil, ancres décalées sous le header sticky.

## La course : deux distances, un seul départ (04/12/2026)

Le semi-marathon est retiré et les départs ne sont plus échelonnés. **5 km et 10 km partent ensemble, à 10 h** (horaire indicatif), au pied de la Grande Arche : l'idée est de se rencontrer et de se parler pendant la course. Il n'y a donc plus de sas ni de « temps visé ».

- Le backend n'accepte plus que `5` et `10` (`Referentiel.DISTANCES`) ; une autre valeur garde la distance en place. La colonne `sas` et le champ `sas` des réponses restent (toujours `null`) pour ne pas casser le contrat lu par l'app.
- La frise de l'accueil : village à 8 h, départ commun à 10 h, premières arrivées vers 10 h 25, dernières vers 11 h 30. Le reste de la journée ne change pas.
- **Les vagues tarifaires restent** (350 / 400 / 500 €) : ce sont des périodes de prix, sans lien avec le départ.
- ⚠️ La contrainte SQL accepte encore `'21'` : un dossier ouvert avant ce retrait garde sa distance en base, et l'espace l'invite à choisir 5 ou 10 km. À trancher : prévenir ces inscrits, puis migrer.

Les sections plus bas qui décrivent des sas, un temps visé ou un semi-marathon racontent l'état antérieur.

## Le registre : vouvoiement, soutenu, sans tics

Tout le contenu visible est au **vouvoiement** depuis le 04/12/2026 : accueil, `/pour-qui`, les trois pages de compte et les messages de validation (`assets/*.js` et backend), identiques de part et d'autre. Le registre est soutenu et met en avant les affaires et la rencontre : rendez-vous d'affaires, mise en relation, objet de votre venue. On écrit « l'application » (plus « l'app ») et « le jour de l'événement » (plus « le jour J »). L'app, dans son propre dépôt, et les messages que le backend lui adresse (`AppController`, `AppRelais`) sont restés au tutoiement : à aligner. Les règles :

1. **Une promesse faite en haut de page tient jusqu'en bas.** Ce que comprend le dossard, ce que débloque le Premium, ce qui se passe le soir : dit une fois, de la même façon partout (accueil, `/inscription/`, `/espace/`, `/pour-qui/`, app).
   - Le dossard comprend la course, l'Arena, le déjeuner, les rendez-vous de l'après-midi, le **cocktail du soir** et l'app.
   - Le **Premium** ajoute l'annuaire dès la validation du dossier, la prise de rendez-vous avant le jour J et le **dîner assis du soir**.
   - **Zéro stand commercial** : on parle de bornes et de tables de rendez-vous, jamais de « stand ».
   - Le dossard porte le prénom et le métier en grand ; **le numéro et la puce restent discrets** (on ne dit pas « pas de numéro »).
   - Les trois justificatifs se nomment par le statut : **Dirigeant ou associé · Indépendant · Salarié** (attestation employeur ou parrainage ; « cooptation » ne désigne plus que l'entrée au Cercle).
2. **Une antithèse par page, pas dix.** Les formules « Pas de X : Y » et « Trois X, un Y » sont à éviter en série : une phrase qui dit ce qui se passe les remplace.
3. **Du français qui se dit.** Un rendez-vous se *confirme* (il ne « s'ouvre » pas), un tarif se *garantit* et un dossard se *réserve*, on *franchit la ligne* (les arrivées ne « tombent » pas).
4. **Pas de vocabulaire de formulaire.** « Le paiement est demandé une fois ton dossier validé », pas « n'intervient qu'après » ; « la personne qui te remplace », pas « son nouveau titulaire » ; « objectif : 10 000 participants », pas « jauge visée ».
5. **Pas de superlatif invérifiable, pas de chiffre inventé.** Pour une première édition, on décrit ce qui est prévu.
6. **Pas de points médians**, pas d'anglais dans le texte courant. « We run. We talk. We invest. » ne reste qu'en signature de pied de page.
7. **Rien de technique dans le HTML servi.** Les notes « aperçu hors ligne » et « sur invitation » sont créées par le JavaScript quand elles ont quelque chose à dire ; elles ne sont plus dans la page.

Le lieu d'arrivée s'écrit **« l'Arena »** (ou « l'Arena de La Défense »), sans nom de marque, tant que le nom officiel n'est pas confirmé. La troisième vague s'appelle **« Dernière vague »**.

Reste volontairement en place : le texte des deux affiches de campagne (« Au 3e km, plus personne ne joue un rôle », avec sa ligne « L'effort crée le lien »), qui est dans l'image.

## Accessibilité : taille du texte et formulaires

- **Toutes les tailles de texte sont en `rem`** (feuille de style, styles en ligne, et les 358 tailles de l'app) : le texte suit la taille de police choisie dans le navigateur. Les pages déclarent aussi `<meta name="text-scale" content="scale">`, pour suivre le réglage de taille de texte d'iOS et d'Android. Vérifié à 200 % sur 390 px de large : rien ne déborde. **Ne jamais remettre une taille de texte en `px`.**
- **Les seuils des media queries sont en `em`** : la mise en page bascule aussi quand c'est le texte qui grandit.
- **Dans l'app, le zoom n'est plus bloqué** (`maximum-scale` et `user-scalable=no` retirés) ; les champs font au moins 16 px pour qu'iOS ne zoome pas sur eux au focus.
- **Formulaire de préinscription** : champs obligatoires marqués `required`, chaque champ relié à son message d'erreur (`aria-describedby`), une seule zone d'annonce pour le formulaire, et le focus va au premier champ en erreur.
- **Fonte** : `font-size-adjust: 0.526` (la hauteur d'x d'Archivo) donne à la fonte de repli la même taille apparente, pour limiter le saut au chargement.
- **Navigation** : les pages internes sont préchargées au survol d'un lien (`speculationrules`, Chrome et Edge ; sans effet ailleurs). L'API, l'espace et la déconnexion en sont exclus.

## Accessibilité : contrastes mesurés

Contrastes de la palette V3, seuil AA à 4,5:1 pour le texte courant :

| Usage | Ratio | AA 4,5:1 |
|---|---|---|
| Encre sur craie (texte) | 16,14 | ✓ |
| Terracotta `#B5412B` sur craie, et craie sur terracotta (liens, mentions, boutons, hero) | 4,78 | ✓ |
| Terracotta clair `#D9573C` sur encre (mentions des sections sombres) | 4,84 | ✓ |
| Gris `#8C877E` sur encre (pied de page, légendes des sections sombres) | 5,29 | ✓ |
| Gris `#8C877E` sur craie (quelques légendes de 12 px dans le téléphone de démonstration) | 3,05 | ✗ |

Seul point ouvert : le gris sur fond clair. Il ne sert qu'à des légendes secondaires, mais il est sous le seuil ; à assombrir si l'on veut tout tenir en AA.

L'anneau de focus clavier est terracotta sur les fonds clairs et craie sur les fonds sombres. Les cartes à cocher (distance, formule) et les étapes du dossier doublent la couleur par un état lisible (`:checked`, `aria-current`, libellé « En cours »).

## La page d'accueil

Allégée le 02/12/2026 : 92 Ko → 53 Ko de HTML, environ 40 % de hauteur en moins. La règle : **dire ce qui est arrêté, signaler ce qui est indicatif, retirer le détail inventé.**

Le hero (aplat terracotta) porte le titre, une phrase, quatre repères et **le formulaire de préinscription**. Puis : `01` Le principe (affiche « Au 3e km » et trois phrases) · `02` La journée (la frise heure par heure, les trois distances, comment venir) · `03` L'après-midi (le dossard, les quatre règles) · `04` L'app (un téléphone manipulable) · `05` Pour qui (quatre publics, les trois justificatifs) · `06` Tarifs (les vagues, puis les formules en trois lignes). Puis la finale.

Ce qui a été retiré, et pourquoi :

| Retiré | Raison |
|---|---|
| Le titre « 10 000 professionnels » | Une jauge visée présentée comme un fait, pour une première édition. Elle reste dans les repères, sous son nom : « jauge visée » |
| Le plan des départs animé (huit sas à la minute près, jauges, cinq règles, meneurs d'allure) | Marqué « indicatif » dans ce README, affiché comme arrêté. Les horaires par sas restent là où ils servent : dans le choix du temps visé de `/inscription/` |
| Le plan de l'Arena (cinq quartiers, bornes numérotées, stands d'hôtes) et les deux « issues » d'une demande | Même cas : un aménagement non validé avec le lieu. La règle qui compte, l'accord des deux, tient en quatre lignes |
| Le programme de l'après-midi | Doublon de la frise |
| Les chiffres du quartier (180 000 salariés, 500 entreprises…) et « premier quartier d'affaires européen » | « À confirmer sur la source officielle » depuis leur ajout |
| Les trois cartes de formules et leurs listes d'avantages | Des propositions non arbitrées. Reste une ligne par formule, sans avantage chiffré |
| « We run / We talk / We invest » détaillé, la seconde affiche, les paragraphes sur les clubs de fondateurs | Redites du principe |

Corrigé au passage : les trois cartes de distance pointaient vers `Inscription.dc.html` (un reste de l'export du projet de design, donc une 404) ; le pied de page liait `#programme`, `#lieu` et un LinkedIn en `#`.

### L'animation et la démonstration de l'app

Pilotées par `assets/roi.js`. L'animation ne tourne que lorsqu'elle est à l'écran, a un bouton Pause, et repart du début la première fois qu'on la voit. Avec `prefers-reduced-motion`, rien ne bouge seul. Sans JavaScript, elle affiche son état final et le contenu reste lisible.

| Où | Ce qu'elle explique |
|---|---|
| `#anim-journee` (section `02`) | La journée de 7 h à 20 h en 24 s (village à 8 h, départ commun à 10 h) : l'heure, le lieu, une phrase par moment. Cliquer un segment ou une puce y amène. |
| Le téléphone (section `04`) | Trois onglets et quelques gestes : proposer un rendez-vous, s'inscrire à une sortie, accepter ou décliner, laisser expirer une demande. Les noms sont fictifs, et la page le dit. |

**Les horaires vivent à deux endroits** : les libellés et les positions des barres dans `index.html`, et le tableau `SEGS` de `roi.js` (en minutes depuis minuit, 600 = 10 h). À garder alignés, ainsi qu'avec les listes de sas de `Referentiel.kt`, `assets/compte.js` et `inscription/index.html`. **Les dates des vagues vivent à trois endroits** : `index.html`, `Referentiel.vagueCourante()` dans le backend et `roiVague()` dans `roi.js` (pour l'aperçu sans serveur).

> ⚠️ **Plan indicatif** : horaires et programme restent à valider avec l'organisateur et le lieu.

> ⚠️ **Reste à trancher** : le jour exact de la course (le site et l'app disent « septembre 2027 », l'app compte jusqu'au 1er septembre) et le nom officiel du lieu (le site et l'app disent « l'Arena », sans nom de marque).

## Structure

| Chemin | Contenu |
|---|---|
| `index.html` | **Site officiel**, charte V3, servi à la racine `/` |
| `inscription/` · `connexion/` · `espace/` | **Le compte** — créer son dossier, y revenir, le suivre. Pages `noindex`, même design system, `assets/compte.js` en plus |
| `backend/` | **Le backend** Kotlin + Spring Boot : l'API, le schéma PostgreSQL (Flyway), les tests. Voir « Le backend » |
| `Dockerfile` · `.dockerignore` | L'image de production : Gradle construit le jar (site embarqué), un JRE 21 le lance |
| `compose.yaml` | PostgreSQL pour le développement (`docker compose up -d`) |
| `railway.json` | Le déploiement dans le code : construction par le `Dockerfile`, contrôle de santé sur `/api/sante`, redémarrage en cas d'échec |
| `.github/workflows/backend.yml` | À chaque push : les tests du backend contre PostgreSQL, et la construction de l'image Docker |
| `pour-qui/` | **Page « Pour qui, et comment »** — le réseau derrière la course, les six familles de profils, les trois justificatifs d'accès, le parcours du dossier et la FAQ d'éligibilité. Accessible sur `/pour-qui` |
| `assets/roi.css` | **Feuille de style partagée** par les cinq pages : primitives et états (les URL de fontes y sont relatives au fichier CSS, donc en `../fonts/`) |
| `assets/roi.js` | Comportements partagés : nav mobile, bascule « Connexion » → « Mon espace », filet de progression et section courante, adresse de l'app sur les liens `.lien-app` (`data-app`), la vague du jour (`roiVague`), et sur l'accueil la frise de la journée et le téléphone de démonstration. Chaque bloc ne s'active que si son élément est présent |
| `assets/preinscription.js` | Le formulaire de préinscription de l'accueil : envoi, erreurs par champ, état « déjà préinscrit » gardé dans le navigateur, lien profond vers l'app, rappel fixe sur petit écran, repli en mode local sans serveur |
| `assets/logo.svg` · `assets/logo-s.svg` | Le logotype ROI, grand et petit dessin. Posés en masque par `.logo` (`roi.css`) |
| `assets/compte.js` | Le client du compte (inscription, connexion, espace) avec repli en mode local sans serveur. Pré-remplit `/inscription/` depuis la préinscription. Pose le lien profond vers l'app depuis l'espace. |
| `assets/img/` | Les deux affiches de campagne (« Personne ne vend en montée », « Au 3e km, plus personne ne joue un rôle »), en 1200 px et 640 px. Le texte est dans l'image : elles se posent entières, jamais recadrées. |
| `v2/index.html` | Ancienne piste « Roadbook » — accessible sur `/v2` |
| `fonts/` | Fontes auto-hébergées. Les cinq pages n'utilisent qu'Archivo variable ; les fichiers JetBrains Mono ne servent plus à ces pages |
| `og.png`, `favicon*.{svg,png}`, `apple-touch-icon.png`, `icon-512.png` | Image de partage (1200 × 630) et icônes, aux couleurs de la charte V3. L'icône est le O en piste du logotype |
| `site.webmanifest`, `robots.txt`, `sitemap.xml`, `serve.json` | Manifest, indexation (`robots.txt` exclut `/v2/`, `sitemap.xml` couvre `/` et `/pour-qui/`), cache du serveur statique |

## Déploiement sur Railway

1. Dans le projet Railway, **ajouter une base PostgreSQL** (New → Database → PostgreSQL).
2. Créer le service du site : **Deploy from GitHub repo** → ce dépôt. Railway trouve le `Dockerfile` à la racine et construit l'image (Gradle compile le backend et embarque le site).
3. Dans les variables du service, poser **`DATABASE_URL=${{Postgres.DATABASE_URL}}`** (une référence vers la base de l'étape 1). Le backend la lit telle quelle ; à défaut, il prend `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD`.
4. Poser `ROI_ADMIN_TOKEN` (une longue chaîne aléatoire) pour ouvrir l'export des préinscriptions. Sans elle, l'export répond 404.
5. Générer un domaine dans **Settings → Networking → Generate Domain**. Le serveur écoute sur `$PORT`.

Au premier démarrage, Flyway crée les tables. Plus besoin de volume : les données sont dans PostgreSQL. Penser à activer les sauvegardes de la base côté Railway. Si l'ancien service Node tourne encore avec des comptes, récupérer son `comptes.json` avant de le remplacer et le reprendre avec `ROI_REPRISE_JSON` (voir « La base »).

| Variable | Rôle | Défaut |
|---|---|---|
| `DATABASE_URL` | `postgresql://utilisateur:motdepasse@hote:port/base` | les variables `PG*` |
| `PGHOST` · `PGPORT` · `PGDATABASE` · `PGUSER` · `PGPASSWORD` | La base, variable par variable | `localhost` · `5432` · `roi` · `roi` · `roi` |
| `PORT` | Le port d'écoute | `3000` |
| `ROI_ADMIN_TOKEN` | Ouvre l'export d'administration | vide : fermé |
| `ROI_CONTROLE_TOKEN` | Ouvre le retrait des dossards (`/controle/`), et rien d'autre | vide : seul le jeton d'administration contrôle |
| `ROI_BILLET_SECRET` | Scelle les codes des billets | vide : tiré une fois et gardé en base |
| `ROI_JAUGE` | Le nombre de dossards de l'édition | `10000` (0 : sans limite) |
| `ROI_ENTREPRISES_URL` | Le répertoire public des entreprises | `https://recherche-entreprises.api.gouv.fr` (vide : saisie libre) |
| `ROI_APP_URL` | L'adresse publique de l'app, pour les `lien_app` de l'export | `https://roi-mvp.up.railway.app` |
| `ROI_APP_ORIGINE` | Le service qui sert l'app web (dépôt `roi`) : le site le relaie sous `/app`. Sur Railway : son adresse privée, ex. `http://roi.railway.internal:8080`, ou son adresse publique `https://….up.railway.app`. Vide : `/app` répond 503 | vide |
| `ROI_REPRISE_JSON` | Chemin d'un ancien `comptes.json` à reprendre | vide |
| `SSO_ISSUER` | L'émetteur Keycloak, ex. `https://auth.…/realms/roi`. Vide : pas de connexion unique, le site garde ses mots de passe | vide |
| `SSO_CLIENT_SECRET` | Le secret du client `roi-site` (le `ROI_SITE_CLIENT_SECRET` de Keycloak) | vide |
| `ROI_SITE_URL` | L'adresse publique du site, pour les retours de la connexion unique | celle de la requête |
| `ROI_PAIEMENT` | `simulation` : le règlement est simulé, rien n'est débité, un reçu `SIM-` est remis (le dossard reste à confirmer par la billetterie). `ferme` : pas de règlement en ligne | `simulation` |
| `STRAVA_CLIENT_ID` · `STRAVA_CLIENT_SECRET` | L'application Strava du projet (strava.com/settings/api). Vides : l'app ne propose pas Strava | vides |

> ⚠️ L'image Docker n'a pas pu être construite dans la session qui a écrit ce backend (pas de démon Docker) : le jar, lui, a été construit, lancé et testé. Vérifier le premier déploiement.

## Développement local

Il faut un JDK 21 et un PostgreSQL avec un rôle `roi` (mot de passe `roi`) et deux bases, `roi` et `roi_test`. `docker compose up -d` les crée.

```bash
docker compose up -d          # PostgreSQL : bases roi et roi_test
cd backend
./gradlew bootRun             # → http://localhost:3000 (site + API)
./gradlew test                # 43 cas contre le vrai serveur et la base roi_test
./gradlew bootJar             # → build/libs/roi-site.jar
```
