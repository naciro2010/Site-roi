# Keycloak · la connexion unique de R.O.I.

Keycloak tient les identités (adresse e-mail, mot de passe, vérification de l'adresse, mot de passe oublié). Le site garde les dossiers. Le lien entre les deux est l'adresse e-mail, vérifiée par Keycloak.

Tout est standard : l'image officielle, un royaume décrit dans un fichier, un thème qui hérite du thème de Keycloak, OpenID Connect (code d'autorisation + PKCE).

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
| Client `roi-site` | confidentiel, pour le site : retour sur `ROI_SITE_URL/api/sso/retour` |
| Client `roi-app` | public (PKCE, sans secret), pour l'application : retours sur `ROI_APP_URL/*` |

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

Tant que `SSO_ISSUER` est vide, rien ne change : le site garde ses mots de passe. Le retirer suffit à revenir en arrière.

**Sans SMTP, la vérification de l'adresse et le mot de passe oublié ne peuvent pas fonctionner** : personne ne reçoit le lien. À régler avant d'ouvrir au public.

Une fois le premier démarrage passé : se connecter à `/admin`, créer un compte d'administration nominatif, puis supprimer le compte de démarrage.

## Le parcours, côté visiteur

1. Préinscription sur l'accueil (inchangée, sans mot de passe).
2. « Constituer mon dossier » → « Créer mon accès » : la page de Keycloak, à la charte, avec l'adresse déjà renseignée. Un e-mail confirme l'adresse.
3. Retour sur le site, connecté : le dossier se complète, l'adresse est celle que Keycloak a vérifiée.
4. Ensuite, « Connexion » mène à la page de Keycloak, puis à l'espace. La déconnexion ferme les deux sessions.

Un accès créé sans préinscription à la même adresse est ramené à la préinscription. Les comptes ouverts avant Keycloak retrouvent leur dossier en créant leur accès avec la même adresse.

Côté serveur : `backend/…/securite/Sso.kt` (le protocole) et `backend/…/api/SsoController.kt` (`/api/sso/connexion`, `/api/sso/retour`, `/api/sso/deconnexion`).

## L'application

Le client `roi-app` est prêt pour l'application (dépôt à part) : client public, code d'autorisation + PKCE, émetteur `https://<domaine Keycloak>/realms/roi`. Une personne connectée sur le site l'est alors aussi dans l'application, sans ressaisie. L'intégration reste à faire dans le dépôt de l'application.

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
