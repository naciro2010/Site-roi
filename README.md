# R.O.I. · Run On Invest

Site officiel de **R.O.I — Run On Investment** : un événement de networking pour entrepreneurs, dirigeants, commerciaux et investisseurs. Le matin, une course de 5, 10 ou 21,1 km entre les tours de Paris La Défense. L'après-midi, des rencontres d'affaires dans Paris La Défense Arena, avec celles et ceux qui viennent de courir. Un seul dossard pour les deux. Première édition en septembre 2027.

> **R.O.I — Une course le matin. Des affaires l'après-midi.**

Le site n'est plus 100 % statique : un petit serveur Node sans dépendance (`server.js`) le sert **et** porte l'inscription, la connexion et l'espace personnel. Voir « Le compte » plus bas.

## Identité visuelle : charte V3 (19/11/2026)

Le site applique la charte graphique V3, portée depuis le projet de design (écrans Accueil, Pour qui, Inscription, Connexion, Espace).

- **Palette** : craie `#EFEDE8`, encre `#111111`, terracotta `#B5412B` (accent sur fond clair et aplats), terracotta clair `#D9573C` (le même accent sur l'encre), gris `#8C877E`. Les cinq couleurs sont des variables CSS en tête de `assets/roi.css`.
- **Typographie** : une seule famille, Archivo variable, auto-hébergée (`fonts/`). 900 étendu en capitales pour les titres, 600 en capitales espacées pour les mentions, 400 pour le texte. JetBrains Mono n'est plus utilisée par ces pages.
- **Logotype** : `R.O.I.` avec le O en pastille, dans la nav, le pied de page et sur le dossard.
- **Le dossard** : un prénom, un métier, une distance. Il se remplit pendant la saisie à l'inscription et se retrouve dans l'espace.
- **Nom** : le site dit « Run On Invest » et signe « We run. We talk. We invest. ».

**Où vit le style.** `assets/roi.css` porte les primitives (titres `t-*`, mentions `cap-*`, boutons `btn-*`, champs, nav) et tous les états (survol, focus, sélection, erreur). Le placement propre à chaque bloc (marges, grilles, tailles ponctuelles) est en ligne dans le HTML, tel qu'il sort du projet de design. Une propriété qui change au survol ou selon l'état ne doit jamais rester en ligne : elle passe dans une classe.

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

Section `07.1 / LES FORMULES` (ancre `#formules`). Aucune formule n'achète une meilleure course — elle change *quand* le réseau commence et combien de portes s'ouvrent après :

- **Dossard** (tarif de la vague) : la journée entière.
- **Premium** (sur demande) : l'annuaire ouvert dès validation, six demandes de rendez-vous à envoyer avant l'événement, le Salon de l'Arena, le dîner des fondateurs. Demande possible à tout moment depuis l'espace personnel.
- **Cercle** (sur cooptation, quarante places) : Premium, plus la table des investisseurs (avec les fonds présents, sans rendez-vous garanti : ce serait contraire à la règle de l'accord des deux), trois dossards invités, la place reconduite. Sur demande depuis l'espace, ou sur cooptation de deux membres.

**Les seuls prix affichés sur le site sont ceux des vagues** (350 / 400 / 500 €, entreprises sur devis), inchangés. Premium et Cercle n'ont pas de montant : leurs conditions « sont précisées à la validation ». Les dates des vagues vivent à deux endroits — `index.html` et `vagueCourante()` dans `server.js` (doublée dans `assets/compte.js` pour le mode local) — à garder alignées.

> ⚠️ Contenus des formules et jauge du Cercle sont des **propositions** à arbitrer (commentaire HTML dans `index.html`).

## Le compte : s'inscrire avant, se connecter, suivre son dossier

Le parcours est de bout en bout : **`/inscription/`** (compte + ce que portera le dossard, dont **ce que vous venez chercher** + distance et **temps visé** + formule, avec l'aperçu du verso qui se remplit en tapant) → **`/espace/`** (les quatre étapes du dossier, la fiche, le dossard recto/verso, changement de formule, modification du profil) → **`/connexion/`** pour y revenir. Le lien « Connexion » de la nav devient « Mon espace » dès qu'une session est ouverte.

- **`server.js`** — Node ≥ 18, zéro dépendance. Sert le statique (redirection `/pour-qui` → `/pour-qui/`, types MIME, cache) et l'API : `POST /api/inscription`, `POST /api/connexion`, `POST /api/deconnexion`, `GET|PATCH /api/moi`, `GET /api/sante`, plus `GET /api/dossier` — le pont vers l'app (voir plus bas). Mots de passe en **scrypt** (sel par compte), session en cookie **HttpOnly / SameSite=Lax** (Secure derrière HTTPS), 10 essais de connexion par minute et par IP, corps limité à 64 Ko. Les fichiers `server.js`, `package.json`, `data/` et les dotfiles ne sont jamais servis.
- **Deux champs liés à l'accueil** : `objectif` (`recruter`, `financer`, `vendre`, `associer`, `pairs` ; imprimé au verso du dossard et quartier de l'Arena) et `sas` (le temps visé, qui fixe le groupe et l'heure de départ). Les sas dépendent de la distance (`5` → C1–C2, `10` → D1–D3, `21` → S1–S3) : un sas qui n'appartient pas à la distance, ou un changement de distance sans sas, retombe sur le premier sas de la distance, le départ le plus tôt. Les listes vivent dans `server.js` et `assets/compte.js` (mode local), à garder alignées avec les horaires de `index.html`. Les comptes créés avant l'ajout n'ont ni l'un ni l'autre : l'espace l'affiche sans erreur et les propose à la modification.
- **Données** : `data/comptes.json` (gitignoré), écriture atomique. `ROI_DATA_DIR` déplace le dossier — **sur Railway, monter un volume dessus**, sinon les comptes disparaissent au redéploiement.
- **`assets/compte.js`** — le client. Si le site est servi sans serveur (aperçu statique, GitHub Pages), il bascule en **mode local** : les comptes vivent dans le `localStorage` du navigateur, et un bandeau « aperçu sans serveur » le dit. Ce mode ne sert qu'à l'aperçu.
- **Ce que le serveur ne fait pas** (volontairement, pour l'instant) : la réception du justificatif (un `mailto:dossiers@runoninvest.fr` pré-rempli avec la référence du dossier), la validation (l'état `demande → justificatif → valide → paye` est dans les données mais ne change pas depuis le site), le paiement, la réinitialisation de mot de passe (par mail à contact@). Le SIREN est facultatif et n'est pas vérifié.
- **Tests** : `npm test` déroule le parcours complet contre le serveur (statique, inscription, doublon, le pont vers l'app, session, modification, déconnexion, reconnexion, hachage sur disque, garde-fou 429).

> ⚠️ **RGPD** : le compte stocke nom, e-mail, fonction, entreprise, SIREN facultatif et un hachage de mot de passe. Il manque encore une politique de confidentialité liée depuis le formulaire, et la case de consentement renvoie pour l'instant à `/pour-qui/#acces`.

R.O.I s'adresse aux **entrepreneurs, intrapreneurs, cadres dirigeants et commerciaux** — plus les investisseurs et conseils. L'accès au dossard est donc **vérifié**, par l'une de trois voies au choix : extrait **Kbis**, **avis de situation SIRENE**, ou **cooptation employeur**. Un seul critère : exercer — ni seuil de chiffre d'affaires, ni taille d'entreprise minimum, ni chrono à tenir.

Ce discours vit à deux endroits : la section `06 / POUR QUI` de la page d'accueil (le laïus, les quatre publics du cahier des charges, et le bloc `06.1 / L'ACCÈS` qui résume les trois justificatifs), et la page dédiée `/pour-qui` qui déroule les six familles de profils, l'admission (justificatifs, parcours du dossier, données), `04 / VOS RENCONTRES, VOS RÈGLES` (ce que les autres voient ou non, une demande qui expire sans notification, la borne du jour J) et une FAQ de douze questions. Le JSON-LD `FAQPage` a été régénéré à partir des questions affichées : les garder alignés.

> ⚠️ **À arbitrer avant mise en ligne** (signalé en commentaire HTML dans les deux pages) : le délai de réponse annoncé (48 h ouvrées), la validité du Kbis (3 mois), la politique de suppression des justificatifs — à faire relire côté RGPD — et les chiffres Paris La Défense, à confirmer sur la source officielle. L'arrivée en salle dans **Paris La Défense Arena** et la jauge de **10 000 participants** viennent du cahier des charges de consultation (v1.0, sept. 2026), où le site indoor est encore « à confirmer ». Le site dit désormais « Run On Investment », comme ce document ; le domaine, les adresses e-mail et le compte Instagram restent sur `runoninvest`.

> **Reste à renseigner** : le lien LinkedIn du footer pointe encore sur `#` (marqué en commentaire dans les deux pages). Instagram est branché sur [@runoninvest](https://www.instagram.com/runoninvest/).

## Le pont vers l'app

À côté du site vit **l'app R.O.I** — une application React séparée, sur sa propre origine, où le réseau continue toute l'année : l'annuaire de celles et ceux qui courent, les rendez-vous acceptés des deux côtés, la messagerie sans échange de coordonnées, les sorties entre deux éditions. Le site ne la contient pas ; il lui tend un pont dans les deux sens. **L'app lit le dossier, elle ne l'écrit jamais** : tout ce qui change un dossier (formule, profil, mot de passe) passe par `/espace/` et la session du site.

**Adresse de l'app** : par défaut `https://roi-mvp.up.railway.app` (l'app déployée sur Railway), partout — `assets/roi.js`, `assets/compte.js`, et en dur dans les `href` de `index.html` pour le cas sans JS. Pour la changer sans toucher au code (domaine définitif, environnement de recette) : poser `data-app="https://…"` sur le `<body>` de la page — le JS le lit et retombe sur la valeur par défaut sinon.

- **Depuis le site vers l'app.** Sur l'accueil, la section `05 / L'APP` et le lien « L'app » du footer (classe `lien-app`, cible réglée par `roi.js`, `target="_blank"`). Depuis l'espace, la section `T+ / L'APP — TOUTE L'ANNÉE` porte le bouton « Ouvrir mon dossard dans l'app » : `compte.js` y pose le **lien profond** `{app}/?dossier={reference}&email={email}` (les deux valeurs encodées) — c'est avec ce couple que l'app retrouve le dossard. Le formulaire d'inscription l'annonce d'une ligne sous le consentement.
- **Depuis l'app vers le site : `GET /api/dossier?reference=E01-000123&email=x@y.z`** (répond aussi en `HEAD`). Les deux paramètres sont **obligatoires** ; la référence est comparée sans tenir compte de la casse ni des espaces, l'e-mail en minuscules.
  - `200` → `{ dossier: { reference, prenom, nom, fonction, entreprise, profil, objectif, distance, sas, formule, vague, etat, edition: '01' } }`.
  - `400` → `{ erreur: 'Référence et e-mail requis.' }` s'il manque l'un des deux.
  - `404` → `{ erreur: 'Aucun dossier avec cette référence et cet e-mail.' }` — **le même message** que la référence ou l'e-mail soit faux, pour ne rien laisser énumérer.
  - `429` → même garde-fou que la connexion, **10 essais par minute et par IP** (compteur partagé avec `POST /api/connexion`).
  - `405` pour toute autre méthode : l'app lit, elle n'écrit pas.
  - **Ce que la réponse ne contient jamais** : l'e-mail, l'`id`, le SIREN, la voie de justificatif, le hachage de mot de passe, les dates de création et de mise à jour.
- **CORS.** L'endpoint est fait pour être appelé depuis une autre origine : `Access-Control-Allow-Origin: *` et `Vary: Origin` sur toutes ses réponses, et `OPTIONS /api/dossier` répond `204` avec `Access-Control-Allow-Methods: GET, HEAD, OPTIONS` et `Access-Control-Max-Age: 86400`. Aucun cookie n'entre en jeu : la session du site reste `SameSite=Lax`, hors de portée de l'app.

## SEO, partage & confort

- **Image de partage** `og.png` (1200 × 630, générée depuis le design system) branchée en `og:image` / `twitter:image` sur `/` et `/pour-qui`, avec `canonical` et `og:url`.
- **Icônes** : `favicon.svg` (motif « la ligne » : point d'impact, trait, damier), `favicon-32.png`, `apple-touch-icon.png`, `icon-512.png`, `site.webmanifest`.
- `robots.txt` (exclut `/v2/`) et `sitemap.xml` (`/` et `/pour-qui/`). Les pages de compte sont en `noindex`. Domaine de référence : `https://runoninvest.fr/`.
- **JSON-LD** : `url`, `image`, `inLanguage` sur l'événement, `url` sur les offres.
- **Robustesse** : contenu visible sans JavaScript (`.no-js`), `.sr-only` pour le `<h1>` d'accueil, ancres décalées sous le header sticky.

## Le registre : tutoiement, phrases factuelles

Depuis la charte V3, tout le contenu visible est au **tutoiement** : accueil, `/pour-qui`, les trois pages de compte, et les messages de validation de `assets/compte.js` et `server.js`, qui sont identiques de part et d'autre.

Trois règles tenues sur l'ensemble des pages :

1. **Pas de superlatif invérifiable.** Pour une première édition, « le plus grand événement de networking de France » n'est pas démontrable : le site décrit ce qui se passe (une course, puis une après-midi de rencontres) et annonce la jauge attendue (10 000 décideurs).
2. **Pas de formule d'accroche à la place d'une information.** Les antithèses (« tu ne changes pas de badge, tu changes de conversation »), les phrases nominales de relance (« Sans slide. », « Personne ne déjeune seul. ») et les tirets cadratins en incise ont été remplacés par des phrases qui disent ce qui est prévu.
3. **Pas de points médians.** `salarié·e`, `fondateur·rice` : formulations neutres ou masculin générique à la place. La graphie était appliquée de façon inégale, et les lecteurs d'écran épellent le point. À rétablir si c'est un choix de marque.

Reste volontairement en place : la signature « L'impact après la ligne d'arrivée » et le texte des deux affiches de campagne (« Au 3e km, plus personne ne joue un rôle », « Personne ne vend en montée · Zéro pitch »), qui sont dans l'image.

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

Le hero (aplat terracotta), puis : `01` Le principe (affiche « Au 3e km » et trois phrases) · `02` La journée (cinq étapes du dossier à l'app, la frise heure par heure, `02.1` la course et le plan des départs, `02.2` le lieu) · `03` L'Arena (le dossard, `03.1` le plan des quartiers et des bornes, le programme, `03.3` les règles) · `04` L'app (un téléphone manipulable : courses, rendez-vous, rencontres) · `05` Pour qui (`05.1` l'accès sur justificatif) · `06` Les dossards (`06.1` les formules, `06.2` les vagues). Puis la finale.

Le projet de design propose une seconde variante de hero, « Craie et couloirs ». Elle n'est pas dans le site : seule la variante « Aplat terracotta » est en place.

### Les deux animations et la démonstration de l'app

Tout est piloté par `assets/roi.js`. Les animations ne tournent que lorsqu'elles sont à l'écran, ont un bouton Pause, et repartent du début la première fois qu'on les voit. Avec `prefers-reduced-motion`, rien ne bouge seul. Sans JavaScript, elles affichent leur état final et le contenu reste lisible.

| Où | Ce qu'elle explique |
|---|---|
| `#anim-journee` (section `02`) | La journée de 7 h à 20 h en 24 s : l'heure, le lieu, une phrase par moment. Cliquer un segment ou une puce y amène. |
| `#anim-departs` (section `02.1`) | Les huit sas, du semi au 5 km : les distances longues et les allures lentes partent en premier, pour que toutes les arrivées tombent entre 11 h et 11 h 30. Un curseur permet de régler l'heure à la main. |
| Le téléphone (section `04`) | Trois onglets et quelques gestes : proposer un rendez-vous, s'inscrire à une sortie, accepter ou décliner, laisser expirer une demande. Les noms sont fictifs. |

**Les horaires vivent à deux endroits** : les libellés et les positions des barres dans `index.html`, et les tableaux `SEGS`, `SAS` et `LEGENDES` de `roi.js` (en minutes depuis minuit, 525 = 8 h 45). À garder alignés, ainsi qu'avec les listes de sas de `server.js` et `assets/compte.js`.

> ⚠️ **Plan indicatif** : jauges des sas, horaires, quartiers, bornes et programme de l'après-midi restent à valider avec l'organisateur et le lieu.

## Structure

| Chemin | Contenu |
|---|---|
| `index.html` | **Site officiel**, charte V3, servi à la racine `/` |
| `inscription/` · `connexion/` · `espace/` | **Le compte** — créer son dossier, y revenir, le suivre. Pages `noindex`, même design system, `assets/compte.js` en plus |
| `server.js` | **Serveur** statique + API de compte, zéro dépendance (`npm start`), plus `GET /api/dossier`, le pont en lecture seule vers l'app · `test/serveur.test.js` (`npm test`) |
| `pour-qui/` | **Page « Pour qui, et comment »** — le réseau derrière la course, les six familles de profils, les trois justificatifs d'accès, le parcours du dossier et la FAQ d'éligibilité. Accessible sur `/pour-qui` |
| `assets/roi.css` | **Feuille de style partagée** par les cinq pages : primitives et états (les URL de fontes y sont relatives au fichier CSS, donc en `../fonts/`) |
| `assets/roi.js` | Comportements partagés : nav mobile, bascule « Connexion » → « Mon espace », filet de progression et section courante, adresse de l'app sur les liens `.lien-app` (`data-app`), et sur l'accueil les deux animations et le téléphone de démonstration. Chaque bloc ne s'active que si son élément est présent |
| `assets/compte.js` | Le client du compte (inscription, connexion, espace) avec repli en mode local sans serveur. Pose le lien profond vers l'app depuis l'espace. |
| `assets/img/` | Les deux affiches de campagne (« Personne ne vend en montée », « Au 3e km, plus personne ne joue un rôle »), en 1200 px et 640 px. Le texte est dans l'image : elles se posent entières, jamais recadrées. |
| `cv/` | **Site indépendant** de Mohamed Ennaciri (Architecte Backend · Tech Lead · Engineering Partner) — hébergé ici temporairement sur `/cv`, destiné à être extrait dans son propre repo. Design system propre (« Le Dossier » : papier ivoire, encre vert nuit, accent émeraude, Fraunces/Instrument Sans/Plex Mono, schéma d'architecture animé en SVG). Positionnement cabinet d'ingénierie : expertise, engagements (renfort / forfait / squad), méthode en 5 temps, études de cas détaillées. Fontes auto-hébergées dans `cv/fonts/` — le dossier est 100 % autonome. |
| `v2/index.html` | Ancienne piste « Roadbook » — accessible sur `/v2` |
| `fonts/` | Fontes auto-hébergées. Les cinq pages n'utilisent qu'Archivo variable ; les fichiers JetBrains Mono ne servent plus à ces pages |
| `og.png`, `favicon*.{svg,png}`, `apple-touch-icon.png`, `icon-512.png` | Image de partage (1200 × 630) et icônes, aux couleurs de la charte V3. L'icône est le O en pastille du logotype |
| `site.webmanifest`, `robots.txt`, `sitemap.xml`, `serve.json` | Manifest, indexation (`robots.txt` exclut `/v2/`, `sitemap.xml` couvre `/` et `/pour-qui/`), cache du serveur statique |

## Déploiement sur Railway

1. Créer un nouveau projet Railway → **Deploy from GitHub repo** → sélectionner ce repo.
2. Railway détecte le `package.json` et lance `npm start` automatiquement (`node server.js`, qui écoute sur `$PORT`). Aucun `npm install` nécessaire.
3. **Ajouter un volume** (Settings → Volumes) monté sur `/data`, et poser la variable `ROI_DATA_DIR=/data` : c'est là que vivent les comptes.
4. Générer un domaine dans **Settings → Networking → Generate Domain**.

## Développement local

```bash
npm start          # → http://localhost:3000 — les comptes vont dans ./data/comptes.json
npm test           # parcours complet contre le serveur, sur un dossier jetable
```
