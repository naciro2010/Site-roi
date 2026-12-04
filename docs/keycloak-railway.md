# Keycloak sur Railway — déploiement, SMTP, et branchement du site et de l'app

Ce document est un mode opératoire : on le suit de haut en bas, une fois.
À la fin, Keycloak tient les identités (inscription, connexion, mot de passe
oublié, vérification d'adresse), il envoie ses e-mails par un relais SMTP, et
le site comme l'app s'y connectent en OpenID Connect.

État de départ (ce qui existe aujourd'hui) :

- le **site** (ce dépôt) : Spring Boot, sert les pages statiques et l'API, avec
  son propre compte maison — mot de passe scrypt dans `dossiers.mdp`, session
  cookie `roi_session` (`securite/MotsDePasse.kt`, `securite/Sessions.kt`) ;
- l'**app** : service séparé (dépôt `roi`), publiée sur
  `https://roi-mvp.up.railway.app`, qui s'identifie avec le `jeton` du dossier
  (`api/AppController.kt`) ;
- **aucun envoi d'e-mail** nulle part : les liens d'onboarding (`lien_app` de
  l'export) sont envoyés à la main.

Cible :

```
                    ┌──────────────────────────┐
                    │  Keycloak (service)      │  id.runoninvestment.com
                    │  realm « roi »           │──── SMTP ──▶ relais (Brevo…)
                    └───────────┬──────────────┘
                                │ Postgres privé (keycloak-db)
        OIDC ┌──────────────────┴───────────────────┐ OIDC
             │                                      │
   ┌─────────▼──────────┐                 ┌─────────▼─────────┐
   │ site (ce dépôt)    │                 │ app (dépôt roi)   │
   │ client roi-site    │                 │ client roi-app    │
   │ confidentiel (BFF) │                 │ public + PKCE     │
   └─────────┬──────────┘                 └───────────────────┘
             │ Postgres privé (Postgres) — dossiers, sessions
```

Trois services Railway et deux bases : **on ne met pas Keycloak dans la base du
site**. Keycloak gère son schéma lui-même, Flyway gère celui du site ; les deux
dans la même base finiraient par se gêner, et une restauration de l'une
emporterait l'autre.

---

## 1. La base de Keycloak

Dans le projet Railway :

1. **New → Database → PostgreSQL**.
2. Le renommer **`keycloak-db`** (Settings → Service Name). Le nom compte : il
   sert à écrire les références de variables à l'étape suivante.
3. Settings → **activer les sauvegardes**. Cette base contient les comptes :
   la perdre, c'est perdre les identités.

---

## 2. Le service Keycloak

**New → Empty Service**, puis Settings → Source → **Docker Image** :

```
quay.io/keycloak/keycloak:26.8
```

Deux règles sur le tag :

- **jamais `latest`** : Keycloak n'a pas de branche LTS, seule la dernière
  version mineure reçoit les correctifs de sécurité, et une montée de version
  migre le schéma de la base ;
- **vérifier le tag courant** avant de déployer, sur
  <https://quay.io/repository/keycloak/keycloak?tab=tags> ou
  <https://github.com/keycloak/keycloak/releases>. Au moment où ces lignes
  sont écrites les guides communautaires citent des versions entre 26.7.x et
  26.8.2 — prendre la dernière stable, et noter laquelle ici une fois choisie.

### Commande de démarrage

Settings → Deploy → **Custom Start Command** :

```
start
```

Pas `start-dev` : c'est le mode développement, il désactive HTTPS et le cache,
et la doc Keycloak dit explicitement de ne pas l'utiliser en production.
Pas `start --optimized` non plus : `--optimized` suppose une image déjà
construite avec les bonnes options de build (`kc.sh build`), ce qu'on n'a pas
ici. Avec `start`, Keycloak reconstruit sa configuration au démarrage s'il le
faut — le premier boot prend plus longtemps, c'est tout.

### Variables

Variables du service Keycloak. Les `${{keycloak-db.*}}` sont des **références
Railway** vers le service de l'étape 1 : les écrire telles quelles, Railway les
résout sur le réseau privé.

| Variable | Valeur | Pourquoi |
|---|---|---|
| `KC_DB` | `postgres` | le dialecte |
| `KC_DB_URL` | `jdbc:postgresql://${{keycloak-db.PGHOST}}:${{keycloak-db.PGPORT}}/${{keycloak-db.PGDATABASE}}` | `PGHOST` est l'adresse **privée** (`*.railway.internal`) : le trafic ne sort pas du projet |
| `KC_DB_USERNAME` | `${{keycloak-db.PGUSER}}` | |
| `KC_DB_PASSWORD` | `${{keycloak-db.PGPASSWORD}}` | |
| `KC_HOSTNAME` | `https://id.runoninvestment.com` | l'URL **publique**, avec le schéma. Keycloak s'en sert pour écrire l'`issuer`, les liens du mail et ceux de la console. Tant qu'il n'y a pas de domaine propre : l'adresse `https://….up.railway.app` du service |
| `KC_HTTP_ENABLED` | `true` | Railway termine le TLS à son bord et parle en HTTP au conteneur. Sans ça, Keycloak refuse de démarrer en mode production |
| `KC_PROXY_HEADERS` | `xforwarded` | fait confiance à `X-Forwarded-For` / `-Proto` / `-Host`. Sans ça, Keycloak croit tout le monde en HTTP et casse les redirections. (Remplace l'ancien `KC_PROXY=edge`, supprimé) |
| `KC_PROXY_TRUSTED_ADDRESSES` | `100.64.0.0/10,fd00::/8` | ne fait confiance à ces en-têtes que s'ils viennent du réseau Railway. Facultatif mais recommandé : sinon n'importe quel client peut mentir sur son IP |
| `KC_HTTP_PORT` | `8080` | le port d'écoute, à faire correspondre au port cible du domaine (étape 2.3) |
| `KC_BOOTSTRAP_ADMIN_USERNAME` | `bootstrap` | **temporaire**, voir étape 3 |
| `KC_BOOTSTRAP_ADMIN_PASSWORD` | une longue chaîne aléatoire | **temporaire**, voir étape 3 |
| `KC_LOG_LEVEL` | `info` | `debug` le temps d'un diagnostic, jamais en continu : les logs contiennent des adresses |

Depuis Keycloak 26, les variables d'admin s'appellent
`KC_BOOTSTRAP_ADMIN_USERNAME` / `KC_BOOTSTRAP_ADMIN_PASSWORD` ; les anciennes
`KEYCLOAK_ADMIN` / `KEYCLOAK_ADMIN_PASSWORD` ont été retirées.

### Domaine et healthcheck

1. Settings → Networking → **Generate Domain**, **port cible `8080`**.
2. Plus tard, pour un domaine propre : **Custom Domain** →
   `id.runoninvestment.com`, poser le CNAME que Railway donne, **puis changer
   `KC_HOSTNAME`** et redéployer. L'ordre compte : tant que `KC_HOSTNAME` ne
   correspond pas au domaine par lequel on arrive, la console renvoie des
   liens cassés.
3. Settings → Deploy → **Healthcheck Path** :

   ```
   /realms/master/.well-known/openid-configuration
   ```

   **Pas `/health/ready`.** Depuis Keycloak 25, les sondes vivent sur le port
   de management (9000 par défaut, `KC_HTTP_MANAGEMENT_PORT`), que Railway
   n'atteint pas par le domaine public ; et `KC_HEALTH_ENABLED` est une option
   de *build*. L'URL ci-dessus est publique, sur le port principal, et renvoie
   200 dès que le realm est chargé — c'est exactement ce qu'on veut vérifier.
4. Healthcheck Timeout : **300**. Le premier démarrage crée tout le schéma,
   comptez une à deux minutes.

---

## 3. Premier démarrage et compte d'administration

1. Déployer, suivre les logs jusqu'à `Keycloak … started`.
2. Ouvrir `https://id.runoninvestment.com/admin`, se connecter avec les
   identifiants `KC_BOOTSTRAP_ADMIN_*`.
3. Dans le realm **master** : créer un administrateur nominatif (avec une
   **adresse e-mail** — elle sert au bouton « Test connection » du SMTP),
   rôle `admin`, puis **se reconnecter avec lui**.
4. Supprimer l'utilisateur `bootstrap`, puis **supprimer les deux variables
   `KC_BOOTSTRAP_ADMIN_*`** du service et redéployer. Elles n'agissent qu'à
   l'initialisation d'une base vide ; les laisser, c'est laisser un mot de
   passe d'admin en clair dans la configuration du service.
5. Sur ce compte : Credentials → exiger l'OTP (Authentication → Required
   actions → `Configure OTP`), ou au minimum un mot de passe long et unique.

---

## 4. Le realm `roi` et les deux clients

On peut tout faire à la souris dans la console, mais `kcadm.sh` est
reproductible et se relit. Il est dans l'image ; on l'exécute depuis un poste
avec Docker, contre l'URL publique :

```bash
docker run --rm -it --entrypoint /bin/bash quay.io/keycloak/keycloak:26.8
```

Puis, dans le conteneur :

```bash
cd /opt/keycloak/bin
./kcadm.sh config credentials \
  --server https://id.runoninvestment.com \
  --realm master --user <votre-admin>
```

### Le realm

```bash
./kcadm.sh create realms \
  -s realm=roi \
  -s enabled=true \
  -s displayName="R.O.I — RUN ON INVESTMENT" \
  -s registrationAllowed=true \
  -s registrationEmailAsUsername=true \
  -s loginWithEmailAllowed=true \
  -s duplicateEmailsAllowed=false \
  -s resetPasswordAllowed=true \
  -s verifyEmail=true \
  -s rememberMe=true \
  -s internationalizationEnabled=true \
  -s 'supportedLocales=["fr"]' \
  -s defaultLocale=fr \
  -s sslRequired=all \
  -s ssoSessionIdleTimeout=2592000 \
  -s ssoSessionMaxLifespan=2592000
```

Les durées (30 jours) reprennent celles du cookie actuel
(`Sessions.DUREE = Duration.ofDays(30)`), pour que le changement ne se voie pas
côté membre. `registrationEmailAsUsername=true` : l'adresse est l'identifiant,
comme aujourd'hui dans `dossiers.email`.

### Client `roi-site` — le site, client confidentiel

Le backend Spring fait lui-même l'échange de code contre jeton (motif BFF) :
le navigateur ne voit jamais de jeton, et le cookie `roi_session` existant
continue de porter la session.

```bash
./kcadm.sh create clients -r roi \
  -s clientId=roi-site \
  -s enabled=true \
  -s publicClient=false \
  -s standardFlowEnabled=true \
  -s directAccessGrantsEnabled=false \
  -s 'redirectUris=["https://www.runoninvestment.com/login/oauth2/code/keycloak","http://localhost:3000/login/oauth2/code/keycloak"]' \
  -s 'postLogoutRedirectUris=["https://www.runoninvestment.com/","http://localhost:3000/"]' \
  -s 'webOrigins=["https://www.runoninvestment.com"]'
```

Récupérer le secret (à poser dans les variables du site, étape 6) :

```bash
ID=$(./kcadm.sh get clients -r roi -q clientId=roi-site --fields id --format csv --noquotes)
./kcadm.sh get clients/$ID/client-secret -r roi
```

`directAccessGrantsEnabled=false` : on coupe le *password grant*. Il permettrait
d'échanger un mot de passe contre un jeton sans passer par l'écran de Keycloak,
donc sans MFA, sans « mot de passe oublié », sans limitation d'essais.

### Client `roi-app` — l'app, client public + PKCE

Une app web (ou mobile) ne peut pas garder un secret : client public, et PKCE
obligatoire pour qu'un code intercepté ne serve à rien.

```bash
./kcadm.sh create clients -r roi \
  -s clientId=roi-app \
  -s enabled=true \
  -s publicClient=true \
  -s standardFlowEnabled=true \
  -s directAccessGrantsEnabled=false \
  -s 'attributes={"pkce.code.challenge.method":"S256","post.logout.redirect.uris":"https://roi-mvp.up.railway.app/*"}' \
  -s 'redirectUris=["https://roi-mvp.up.railway.app/*","http://localhost:5173/*"]' \
  -s 'webOrigins=["https://roi-mvp.up.railway.app","http://localhost:5173"]'
```

`webOrigins` est le CORS de Keycloak : sans l'origine exacte de l'app, le
navigateur refusera les appels au point de terminaison des jetons.

> Si l'app est aussi servie sous `/app` par le relais du site
> (`ROI_APP_ORIGINE`, `web/AppRelais.kt`), ajouter
> `https://www.runoninvestment.com/app/*` aux `redirectUris` et
> `https://www.runoninvestment.com` aux `webOrigins`. Attention : le relais est
> en lecture seule et ne transmet pas les cookies — un parcours OIDC complet
> sous `/app` demande de vérifier ce point.

### Rôles

```bash
./kcadm.sh create roles -r roi -s name=membre -s 'description=Membre inscrit'
./kcadm.sh create roles -r roi -s name=admin  -s 'description=Administration R.O.I'
./kcadm.sh update realms/roi -s 'defaultRole.name=membre' 2>/dev/null || true
```

Puis, dans la console : Realm settings → User registration → Default roles →
ajouter `membre`, pour que toute nouvelle inscription l'ait.

---

## 5. SMTP : l'envoi d'e-mails

C'est la pièce qui rend Keycloak utilisable : sans SMTP, pas de vérification
d'adresse, pas de « mot de passe oublié », et pas de reprise des comptes
existants (étape 8).

### 5.1 Choisir un relais

Keycloak ne parle que **SMTP** (pas d'API HTTP). Il faut donc un relais qui
expose SMTP sur **587 (STARTTLS)** ou **465 (SSL)** : Railway, comme la plupart
des hébergeurs, bloque le port **25** en sortie.

| Relais | Hôte SMTP | Port | Identifiant | Mot de passe |
|---|---|---|---|---|
| **Brevo** (ex-Sendinblue, FR, offre gratuite) | `smtp-relay.brevo.com` | 587 (ou 2525) | le « SMTP login » du tableau de bord | une clé SMTP |
| **Mailjet** (FR) | `in-v3.mailjet.com` | 587 | la clé d'API | la clé secrète |
| **Resend** | `smtp.resend.com` | 587 ou 465 | `resend` | la clé d'API |
| **Amazon SES** | `email-smtp.<région>.amazonaws.com` | 587 | identifiants **SMTP** SES (≠ clés IAM) | idem |
| **Scaleway TEM** (FR) | `smtp.tem.scw.cloud` | 587 | selon le tableau de bord | idem |

Vérifier l'hôte exact dans le tableau de bord du fournisseur choisi : ces
valeurs changent d'une offre à l'autre.

**Ne pas utiliser Gmail / un compte de messagerie personnel** : quotas bas,
coupures sans préavis, et aucune visibilité sur les rejets.

### 5.2 Les DNS, avant tout le reste

Sans ces trois enregistrements sur `runoninvestment.com`, les messages partent
en indésirables — et un lien de création de mot de passe qui finit en spam, ce
sont des membres perdus.

| Type | Nom | Valeur |
|---|---|---|
| TXT | `@` | `v=spf1 include:<celui du fournisseur> ~all` |
| TXT ou CNAME | ce que donne le fournisseur | la clé **DKIM** |
| TXT | `_dmarc` | `v=DMARC1; p=none; rua=mailto:dmarc@runoninvestment.com` |

Commencer en `p=none` (on observe les rapports), passer à `p=quarantine` puis
`p=reject` quand SPF et DKIM sont verts depuis quelques semaines.
Vérifier ensuite l'adresse d'expédition comme « sender » chez le fournisseur —
la plupart refusent d'envoyer pour une adresse non validée.

### 5.3 Poser la configuration dans le realm

En SMTP, Keycloak se configure **par realm** (pas par variable d'environnement
du serveur). Console : realm `roi` → **Realm settings → Email**.

| Champ | Valeur |
|---|---|
| From | `ne-pas-repondre@runoninvestment.com` |
| From display name | `R.O.I — RUN ON INVESTMENT` |
| Reply to | `contact@runoninvestment.com` |
| Reply to display name | `L'équipe R.O.I` |
| Envelope from | `ne-pas-repondre@runoninvestment.com` |
| Host | `smtp-relay.brevo.com` |
| Port | `587` |
| Encryption | **Enable StartTLS** |
| Authentication | activé, + identifiant et mot de passe |

En `kcadm` :

```bash
./kcadm.sh update realms/roi \
  -s 'smtpServer.host=smtp-relay.brevo.com' \
  -s 'smtpServer.port=587' \
  -s 'smtpServer.starttls=true' \
  -s 'smtpServer.ssl=false' \
  -s 'smtpServer.auth=true' \
  -s 'smtpServer.user=<identifiant SMTP>' \
  -s 'smtpServer.password=<clé SMTP>' \
  -s 'smtpServer.from=ne-pas-repondre@runoninvestment.com' \
  -s 'smtpServer.fromDisplayName=R.O.I — RUN ON INVESTMENT' \
  -s 'smtpServer.replyTo=contact@runoninvestment.com' \
  -s 'smtpServer.envelopeFrom=ne-pas-repondre@runoninvestment.com'
```

**Le piège le plus fréquent** : croiser le port et le chiffrement.
587 → `starttls=true`, `ssl=false`. 465 → `ssl=true`, `starttls=false`.
Un `530 5.7.0 Must issue a STARTTLS command first` dans les logs, c'est
exactement ça.

> La substitution de variables d'environnement dans un import de realm JSON
> (`${env.VAR}`) n'est **pas fiable** selon la version — des utilisateurs la
> voient stockée littéralement. Donc : SMTP par la console ou par `kcadm`,
> jamais un secret écrit en clair dans un `realm.json` versionné.

### 5.4 Tester

1. Email → **Test connection**. L'admin connecté doit avoir une adresse, sinon
   le bouton refuse.
2. Realm settings → **Login** : vérifier que **Forgot password** et **Verify
   email** sont activés (sinon les e-mails correspondants ne partent jamais).
3. Créer un utilisateur de test, lui envoyer un `Update Password` (onglet
   Credentials → Credential Reset), et lire le message reçu.
4. Localisation : Realm settings → Localization → `fr` par défaut. Les
   gabarits d'e-mail se personnalisent ensuite par un thème
   (`login`/`email`) — à faire dans un second temps, le français de base est
   correct.

---

## 6. Brancher le backend du site

Le choix de conception : **ne pas réécrire le front**. Le backend reste le seul
à parler à Keycloak, et il continue de poser le cookie `roi_session`. Tout ce
qui existe — `/api/moi`, `/api/moi` en PATCH, `espace/`, `assets/compte.js` —
continue de fonctionner sans y toucher.

### 6.1 Dépendances (`backend/build.gradle.kts`)

```kotlin
implementation("org.springframework.boot:spring-boot-starter-oauth2-client")
implementation("org.springframework.boot:spring-boot-starter-security")
// pour l'app, qui présentera un jeton Bearer (étape 7)
implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
```

### 6.2 Configuration (`backend/src/main/resources/application.yml`)

```yaml
spring:
  security:
    oauth2:
      client:
        provider:
          keycloak:
            issuer-uri: ${KEYCLOAK_ISSUER:}
        registration:
          keycloak:
            client-id: ${KEYCLOAK_CLIENT_ID:roi-site}
            client-secret: ${KEYCLOAK_CLIENT_SECRET:}
            authorization-grant-type: authorization_code
            scope: openid,profile,email
      resourceserver:
        jwt:
          issuer-uri: ${KEYCLOAK_ISSUER:}
```

`KEYCLOAK_ISSUER` vaut `https://id.runoninvestment.com/realms/roi`.

**L'`issuer` est l'URL publique, jamais l'adresse privée Railway.** C'est elle
qui est écrite dans les jetons et comparée à la validation ; une adresse
`*.railway.internal` ici et plus rien ne valide.

Garder les deux variables **vides par défaut** : tant qu'elles le sont, rien ne
s'active et le site se déploie comme avant. C'est l'interrupteur de la
bascule.

### 6.3 Ce qu'il reste à écrire (code à produire)

1. **Migration `V4__keycloak.sql`** :

   ```sql
   ALTER TABLE dossiers ADD COLUMN keycloak_sub TEXT UNIQUE;
   ```

   Le `sub` du jeton est la clé stable côté Keycloak — pas l'adresse e-mail,
   qu'un membre peut changer.

2. **Une `SecurityFilterChain`** qui laisse tout passer (le site est public) et
   n'ajoute que le point d'entrée OIDC. Sans ça, Spring Security ferme tout.

3. **Un `AuthenticationSuccessHandler`** : à la sortie du parcours Keycloak,
   retrouver le dossier par `keycloak_sub`, sinon par `email` (et poser le
   `sub`), sinon créer la ligne depuis les claims ; puis appeler
   `sessions.ouvre(requete, reponse, d.id)`. À partir de là, tout le code
   existant reprend la main.

4. **La déconnexion** : `/api/deconnexion` ferme la session locale puis renvoie
   vers l'`end_session_endpoint` de Keycloak avec
   `post_logout_redirect_uri` — sinon le membre reste connecté chez Keycloak
   et « se reconnecter » ne lui redemande rien.

5. **La transition** : garder `/api/connexion` (scrypt) le temps de la reprise
   des comptes, derrière un drapeau `ROI_CONNEXION_LOCALE` (`true` par défaut,
   `false` quand tout le monde est passé). Puis supprimer
   `MotsDePasse.kt`, la colonne `mdp`, et les routes concernées.

Je peux écrire ces cinq points — dis-le et je les implémente avec les tests
qui vont avec (`ParcoursTest.kt` couvre déjà le parcours complet).

### 6.4 Variables du service **site**

| Variable | Valeur |
|---|---|
| `KEYCLOAK_ISSUER` | `https://id.runoninvestment.com/realms/roi` |
| `KEYCLOAK_CLIENT_ID` | `roi-site` |
| `KEYCLOAK_CLIENT_SECRET` | le secret de l'étape 4 |
| `ROI_CONNEXION_LOCALE` | `true` pendant la transition, puis `false` |

---

## 7. Brancher l'app

L'app vit dans le dépôt `roi` — rien à changer ici, mais voici ce qu'il lui
faut.

1. Parcours **Authorization Code + PKCE (S256)** vers
   `https://id.runoninvestment.com/realms/roi`, client `roi-app`. Avec
   `keycloak-js`, ou n'importe quelle bibliothèque OIDC certifiée. Pas
   d'implicit flow, pas de password grant.
2. Variables du service app :

   | Variable | Valeur |
   |---|---|
   | `VITE_KEYCLOAK_URL` | `https://id.runoninvestment.com` |
   | `VITE_KEYCLOAK_REALM` | `roi` |
   | `VITE_KEYCLOAK_CLIENT_ID` | `roi-app` |
   | `VITE_API_URL` | `https://www.runoninvestment.com` |

   (préfixe `VITE_` si c'est du Vite ; adapter sinon)
3. Elle appelle l'API du site avec `Authorization: Bearer <access_token>` au
   lieu du `?jeton=…` actuel.
4. Côté site, les routes `/api/app/*` passent de « clé `jeton` » à « JWT
   validé » : le `sub` du jeton remplace `dossiers.jeton` pour retrouver le
   membre. Le CORS de ces routes est déjà centralisé dans
   `web/SiteConfig.kt` — il faudra y ajouter l'en-tête `Authorization`.
5. Garder `/api/app/connexion` et le `jeton` le temps que les deux versions de
   l'app cohabitent, puis les retirer.

---

## 8. Reprendre les comptes existants

**Les mots de passe actuels ne sont pas importables.** Ils sont en scrypt
(N=16384, r=8, p=1, 64 octets — `securite/MotsDePasse.kt`), hérité du serveur
Node ; Keycloak sait faire du pbkdf2 et de l'argon2, pas ce format-là. Écrire
un *hash provider* SPI pour le supporter serait possible, mais disproportionné
pour la volumétrie d'aujourd'hui.

Donc : on crée les comptes **sans mot de passe**, avec l'adresse déjà
vérifiée, et Keycloak envoie à chacun un lien pour en choisir un. C'est le
moment où le SMTP de l'étape 5 devient indispensable.

1. Exporter les dossiers avec un compte (`etat` ≠ `preinscrit`) via l'export
   d'administration :

   ```bash
   curl -H "X-Admin-Token: $ROI_ADMIN_TOKEN" \
     'https://www.runoninvestment.com/api/admin/dossiers?format=csv' > dossiers.csv
   ```

2. Pour chacun, créer l'utilisateur dans le realm :

   ```bash
   ./kcadm.sh create users -r roi \
     -s username=lea.martin@example.com \
     -s email=lea.martin@example.com \
     -s emailVerified=true \
     -s firstName=Léa -s lastName=Martin \
     -s enabled=true
   ```

3. Puis lui demander de poser son mot de passe (c'est l'e-mail que reçoit le
   membre) :

   ```bash
   UID=$(./kcadm.sh get users -r roi -q email=lea.martin@example.com \
          --fields id --format csv --noquotes)
   ./kcadm.sh update users/$UID/execute-actions-email -r roi \
     -s '["UPDATE_PASSWORD"]' \
     -q lifespan=604800 \
     -q client_id=roi-site \
     -q redirect_uri=https://www.runoninvestment.com/espace/
   ```

   `lifespan=604800` : le lien vaut 7 jours, de quoi absorber les vacances.

4. Reporter le `sub` dans `dossiers.keycloak_sub` (ou laisser le rattachement
   se faire par e-mail au premier passage, cf. 6.3 point 3).

5. **Prévenir avant d'envoyer.** Un message « choisissez un nouveau mot de
   passe » qui arrive sans contexte ressemble à du hameçonnage. Un e-mail
   d'annonce la veille, puis la vague de liens.

Faire la bascule sur **un compte de test d'abord**, puis par lots de quelques
dizaines : le relais SMTP a des quotas, et une vague entière refusée d'un coup
grille la réputation du domaine.

---

## 9. Récapitulatif des variables

### Service `keycloak`

```
KC_DB=postgres
KC_DB_URL=jdbc:postgresql://${{keycloak-db.PGHOST}}:${{keycloak-db.PGPORT}}/${{keycloak-db.PGDATABASE}}
KC_DB_USERNAME=${{keycloak-db.PGUSER}}
KC_DB_PASSWORD=${{keycloak-db.PGPASSWORD}}
KC_HOSTNAME=https://id.runoninvestment.com
KC_HTTP_ENABLED=true
KC_HTTP_PORT=8080
KC_PROXY_HEADERS=xforwarded
KC_PROXY_TRUSTED_ADDRESSES=100.64.0.0/10,fd00::/8
KC_LOG_LEVEL=info
# seulement au premier démarrage, puis supprimées :
# KC_BOOTSTRAP_ADMIN_USERNAME / KC_BOOTSTRAP_ADMIN_PASSWORD
```

### Service `site` (en plus de celles du README)

```
KEYCLOAK_ISSUER=https://id.runoninvestment.com/realms/roi
KEYCLOAK_CLIENT_ID=roi-site
KEYCLOAK_CLIENT_SECRET=<le secret du client>
ROI_CONNEXION_LOCALE=true
```

### Service `app` (dépôt `roi`)

```
VITE_KEYCLOAK_URL=https://id.runoninvestment.com
VITE_KEYCLOAK_REALM=roi
VITE_KEYCLOAK_CLIENT_ID=roi-app
VITE_API_URL=https://www.runoninvestment.com
```

Le SMTP n'est **pas** dans cette liste : il vit dans le realm, en base.
Le noter dans le gestionnaire de secrets de l'équipe, pas ici.

---

## 10. Vérifications

```bash
# 1. Le realm répond et l'issuer est la bonne URL publique
curl -s https://id.runoninvestment.com/realms/roi/.well-known/openid-configuration | jq .issuer
# → "https://id.runoninvestment.com/realms/roi"

# 2. Les clés de signature sont publiées
curl -s https://id.runoninvestment.com/realms/roi/protocol/openid-connect/certs | jq '.keys | length'

# 3. L'écran de connexion s'affiche en français, sans erreur de redirection
open 'https://id.runoninvestment.com/realms/roi/protocol/openid-connect/auth?client_id=roi-app&response_type=code&scope=openid&redirect_uri=https://roi-mvp.up.railway.app/'
```

## 11. Dépannage

| Symptôme | Cause | Correctif |
|---|---|---|
| `Hostname option must be set` au démarrage | `KC_HOSTNAME` absente en mode production | la poser, avec le schéma `https://` |
| Démarrage refusé : HTTPS requis | `KC_HTTP_ENABLED` absente | `KC_HTTP_ENABLED=true` (Railway termine le TLS) |
| Redirections vers `http://`, boucles de connexion | en-têtes du proxy ignorés | `KC_PROXY_HEADERS=xforwarded` |
| Liens de la console ou des e-mails sur le mauvais domaine | `KC_HOSTNAME` pas à jour après l'ajout du domaine propre | la corriger et redéployer |
| Healthcheck Railway en échec alors que le service tourne | sonde sur `/health/*`, qui est sur le port 9000 | utiliser `/realms/master/.well-known/openid-configuration` |
| `530 5.7.0 Must issue a STARTTLS command first` | port 587 sans StartTLS | `starttls=true`, `ssl=false` |
| « Test connection » grisé ou en erreur | l'admin connecté n'a pas d'adresse e-mail | lui en poser une |
| E-mails en indésirables | SPF/DKIM absents, expéditeur non validé | étape 5.2, et valider l'adresse chez le relais |
| `invalid_redirect_uri` | URI absente des `redirectUris` du client | l'ajouter, au caractère près |
| CORS bloqué sur `/token` depuis l'app | origine absente de `webOrigins` | l'ajouter |
| Keycloak ne joint pas sa base | réseau privé Railway en IPv6 seul | essayer `JAVA_OPTS_APPEND=-Djava.net.preferIPv6Addresses=true` |
| Montée de version qui échoue | saut de plusieurs versions mineures | sauvegarder `keycloak-db`, monter une mineure à la fois |

---

## Sources

- [Keycloak — Tracking instance status with health checks](https://www.keycloak.org/observability/health)
- [Keycloak — Server configuration guide (management interface)](https://docs.redhat.com/en/documentation/red_hat_build_of_keycloak/26.4/html/server_configuration_guide/management-interface-)
- [Keycloak — Configuring Keycloak (Red Hat build 26.0)](https://docs.redhat.com/en/documentation/red_hat_build_of_keycloak/26.0/html/server_configuration_guide/configuration-)
- [Keycloak environment variables (KC_*)](https://www.golinuxcloud.com/keycloak-environment-variables/)
- [How to run Keycloak behind a reverse proxy](https://skycloak.io/blog/how-to-run-keycloak-behind-a-reverse-proxy/)
- [Keycloak not sending emails? How to fix it](https://skycloak.io/blog/keycloak-email-not-sending-troubleshooting/)
- [Keycloak realm export and import: migration strategy](https://skycloak.io/blog/keycloak-realm-export-import-strategy/)
- [keycloak/keycloak #20199 — environment variables in realm configuration files](https://github.com/keycloak/keycloak/issues/20199)
- [keycloak-config-cli — variable substitution](https://adorsys.github.io/keycloak-config-cli/variable-substitution/environment-variables/)
- [Keycloak with Docker and Docker Compose (2025)](https://www.mastertheboss.com/keycloak/keycloak-with-docker/)
