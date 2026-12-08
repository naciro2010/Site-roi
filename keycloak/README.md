# Keycloak · la connexion unique de R.O.I.

Keycloak tient les identités (adresse e-mail, mot de passe, vérification de l'adresse, mot de passe oublié). Le site garde les dossiers. Le lien entre les deux est l'adresse e-mail, vérifiée par Keycloak.

Le site et l'application utilisent ce même système : un seul accès, une seule page de connexion, une seule session.

Tout est standard : l'image officielle, un royaume décrit dans un fichier, un thème qui hérite du thème de Keycloak, OAuth 2.1 et OpenID Connect (code d'autorisation + PKCE).

```
keycloak/
├── Dockerfile              l'image pour Railway (Keycloak 26.8, PostgreSQL)
├── railway.json            construction et sonde de santé
├── .env.example            la liste des variables, sans valeur
├── realm/roi-realm.json    le royaume « roi » : réglages, clients roi-site et roi-app
└── themes/roi/
    ├── login/              les pages : connexion, création d'accès, mot de passe oublié…
    └── email/              les e-mails : vérification de l'adresse, nouveau mot de passe
```

## Ce que contient le royaume

| Réglage | Valeur |
|---|---|
| Identifiant | l'adresse e-mail (pas de nom d'utilisateur distinct) |
| Création d'accès | ouverte, avec vérification de l'adresse par e-mail |
| Mot de passe | 10 caractères au minimum, différent de l'adresse ; oubli géré par e-mail |
| Protection | blocage temporaire après 8 échecs (1 min, jusqu'à 15 min) |
| Session | 30 min d'inactivité, 10 h au plus ; 30 jours avec « Rester connecté » |
| Langues | français par défaut, anglais |
| Jetons | accès : 5 min. Rafraîchissement : à usage unique, un jeton rejoué révoque la session |
| Client `roi-site` | confidentiel, pour le site : retour sur `ROI_SITE_URL/api/sso/retour` |
| Client `roi-app` | public (PKCE, sans secret), pour l'application : retours sur `ROI_APP_URL/` (web) et `roi://entrer` (application installée) |

Le fichier ne contient aucun secret : les adresses, le secret du client et le SMTP sont lus dans les variables d'environnement au moment de l'import.

**L'import n'a lieu qu'une fois**, au premier démarrage sur une base vide. Ensuite, le royaume vit dans la base : un royaume existant n'est jamais écrasé. Les réglages se modifient alors dans la console d'administration (`/admin`) ; penser à reporter dans `roi-realm.json` ce qui doit survivre à une réinstallation.

## Déployer sur Railway

1. **La base** : dans le projet Railway, New → Database → PostgreSQL. Une base réservée à Keycloak, distincte de celle du site.
2. **Le service** : New → GitHub Repo → ce dépôt, puis dans Settings → Source, **Root Directory : `keycloak`**. Railway y trouve le `Dockerfile` et le `railway.json`.
3. **Le domaine** : Settings → Networking → Generate Domain (port `8080`), ou un domaine à vous, par exemple `auth.runoninvestment.com`.
4. **Les variables** (onglet Variables), d'après `.env.example` :

| Variable | Valeur |
|---|---|
| `KC_DB_URL` | `jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}` |
| `KC_DB_USERNAME` | `${{Postgres.PGUSER}}` |
| `KC_DB_PASSWORD` | `${{Postgres.PGPASSWORD}}` |
| `KC_HOSTNAME` | l'adresse publique complète, ex. `https://auth.runoninvestment.com` |
| `KC_BOOTSTRAP_ADMIN_USERNAME` / `KC_BOOTSTRAP_ADMIN_PASSWORD` | le compte d'administration, créé au premier démarrage |
| `ROI_SITE_URL` | l'adresse publique du site, sans barre finale, ex. `https://www.runoninvestment.com` |
| `ROI_APP_URL` | l'adresse publique de l'application, sans barre finale |
| `ROI_SITE_CLIENT_SECRET` | un secret long et aléatoire (`openssl rand -base64 48`) |
| `ROI_VERIFY_EMAIL` | `true` (par défaut). `false` seulement pour un essai sans SMTP |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASSWORD`, `SMTP_FROM` | le service d'envoi d'e-mails |

`${{Postgres.…}}` est la syntaxe de Railway pour lire les variables du service PostgreSQL ; remplacer `Postgres` par le nom donné à la base de Keycloak. `KC_HTTP_ENABLED`, `KC_PROXY_HEADERS` et `KC_HTTP_PORT` sont déjà posés par l'image (TLS terminé par Railway).

5. **Brancher le site** : sur le service du site, poser les variables ci-dessous, puis redéployer.

| Variable (service du site) | Valeur |
|---|---|
| `SSO_ISSUER` | `https://<domaine Keycloak>/realms/roi` |
| `SSO_CLIENT_SECRET` | la même valeur que `ROI_SITE_CLIENT_SECRET` |
| `ROI_SITE_URL` | l'adresse publique du site, la même que côté Keycloak |
| `SSO_CLIENT_ID` | `roi-site` (par défaut) |
| `SSO_EMAIL_VERIFIE` | `true` (par défaut) : seule une adresse vérifiée ouvre un dossier |
| `SSO_APP_CLIENT_ID`, `SSO_AUDIENCE` | `roi-app` et `roi-api` (par défaut) : le client et l'audience attendus dans les jetons de l'application |

Tant que `SSO_ISSUER` est vide, rien ne change : le site garde ses mots de passe. Le retirer suffit à revenir en arrière.

**Sans SMTP, la vérification de l'adresse et le mot de passe oublié ne peuvent pas fonctionner** : personne ne reçoit le lien. À régler avant d'ouvrir au public.

Une fois le premier démarrage passé : se connecter à `/admin`, créer un compte d'administration nominatif, puis supprimer le compte de démarrage.

## La sécurité : OAuth 2.1

| Règle d'OAuth 2.1 | Ici |
|---|---|
| Code d'autorisation + PKCE pour tous les clients | exigé (S256) pour `roi-site` et `roi-app` ; une demande sans PKCE est refusée |
| Plus de flux implicite, plus de mot de passe transmis à l'application | les deux sont désactivés dans le royaume ; `/api/connexion` et `/api/app/connexion` répondent 410 |
| Adresses de retour comparées à l'identique | aucune adresse à joker : chaque retour est enregistré tel quel |
| Jetons de rafraîchissement à usage unique pour les clients publics | rotation activée, réutilisation refusée |
| Jamais de jeton dans une adresse | le jeton d'accès voyage dans l'en-tête `Authorization: Bearer` |

**Le site** ouvre une session par cookie (`HttpOnly`, `SameSite=Lax`) : aucun jeton n'arrive dans le navigateur. L'état, le vérificateur PKCE et l'émetteur de la réponse (RFC 9207) sont contrôlés au retour.

**L'application** est un client public : le jeton d'accès (5 min) ne vit qu'en mémoire, et elle le présente au backend à chaque appel.

**Le backend** est le serveur de ressources. Pour chaque appel de l'application il vérifie : la signature (clés publiques de Keycloak, algorithmes asymétriques seulement), l'émetteur, l'audience `roi-api`, le client `roi-app`, le type et l'échéance du jeton, puis l'adresse e-mail vérifiée, qui désigne le dossier. Un jeton absent ou invalide reçoit 401 et l'en-tête `WWW-Authenticate: Bearer`. L'ancien jeton d'onboarding ne permet plus que de relire sa propre préinscription.

**La suppression de compte** (exigée par les stores) supprime le dossier et l'accès Keycloak. Le site appelle pour cela l'API d'administration sous son compte de service, limité au seul rôle `manage-users`.

Ces contrôles sont couverts par `backend/src/test/…/ConnexionUniqueTest.kt` (jeton périmé, autre émetteur, autre audience, autre client, signature altérée, `alg: none`, confusion RSA/HMAC…).

## Le parcours, côté visiteur

1. Préinscription sur l'accueil (inchangée, sans mot de passe).
2. « Constituer mon dossier » → « Créer mon accès » : la page de Keycloak, à la charte, avec l'adresse déjà renseignée. Un e-mail confirme l'adresse.
3. Retour sur le site, connecté : le dossier se complète, l'adresse est celle que Keycloak a vérifiée.
4. Ensuite, « Connexion » mène à la page de Keycloak, puis à l'espace. La déconnexion ferme les deux sessions.

Un accès créé sans préinscription à la même adresse est ramené à la préinscription. Les comptes ouverts avant Keycloak retrouvent leur dossier en créant leur accès avec la même adresse.

Côté serveur : `backend/…/securite/Sso.kt` (le protocole) et `backend/…/api/SsoController.kt` (`/api/sso/connexion`, `/api/sso/retour`, `/api/sso/deconnexion`).

## L'application

L'application (dépôt `roi`) utilise le client `roi-app`. Elle n'a rien à régler : le site lui indique l'émetteur et le client (`GET /api/sante` → `oidc`). Dès que `SSO_ISSUER` est posé sur le site, elle passe d'elle-même à la connexion unique.

- `ROI_APP_URL` doit être l'adresse exacte où l'application est servie, sans barre finale : `https://www.runoninvestment.com/app` si elle est sous le site, ou son propre domaine. Le retour enregistré est cette adresse suivie de `/`.
- L'application installée (iOS, Android) revient par `roi://entrer`, déjà déclaré dans les projets natifs.
- Le lien de préinscription et l'invitation d'un membre mènent à la page de connexion, l'adresse déjà renseignée.

## Le thème

`themes/roi/login` hérite de `keycloak.v2`, le thème standard : aucun gabarit n'est réécrit. Trois choses changent : la feuille `resources/css/roi.css` (craie, encre, terracotta, Archivo), le logotype, et les textes au vouvoiement (`messages/messages_fr.properties`). Les montées de version de Keycloak passent donc sans retouche des pages.

## Essayer en local

```bash
docker build -t roi-keycloak keycloak
docker run --rm -p 8180:8080 \
  -e KC_BOOTSTRAP_ADMIN_USERNAME=admin -e KC_BOOTSTRAP_ADMIN_PASSWORD=admin \
  -e ROI_SITE_URL=http://localhost:3000 -e ROI_APP_URL=http://localhost:5173 \
  -e ROI_SITE_CLIENT_SECRET=secret-local -e ROI_VERIFY_EMAIL=false \
  roi-keycloak start-dev --import-realm        # base embarquée, sans PostgreSQL

cd backend
SSO_ISSUER=http://localhost:8180/realms/roi SSO_CLIENT_SECRET=secret-local \
SSO_EMAIL_VERIFIE=false ROI_SITE_URL=http://localhost:3000 ./gradlew bootRun
```
