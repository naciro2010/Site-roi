/* Parcours complet contre le serveur, sur une base jetable : statique,
   préinscription, onboarding de l'app, compte, session, export, reprise de
   l'ancien fichier JSON. Lancer : npm test */
'use strict';
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');

process.env.ROI_DATA_DIR = fs.mkdtempSync(path.join(os.tmpdir(), 'roi-test-'));
process.env.PORT = '0';
process.env.ROI_ADMIN_TOKEN = 'jeton-admin-de-test';

/* Un compte de l'ancien stockage (data/comptes.json), posé avant le démarrage :
   la base doit le reprendre tel quel, mot de passe et référence compris. */
const crypto = require('crypto');
const selAncien = crypto.randomBytes(16);
const ANCIEN = {
  id: crypto.randomUUID(), reference: 'E01-001007', email: 'ancien@runoninvest.fr',
  mdp: selAncien.toString('hex') + ':' + crypto.scryptSync('ancienmotdepasse', selAncien, 64).toString('hex'),
  prenom: 'Hugo', nom: 'Petit', fonction: 'DG', entreprise: 'Atelier Sud', profil: 'dirigeant', voie: 'kbis', siren: '',
  distance: '21', formule: 'dossard', vague: { code: 'early', nom: 'Early Bird', prix: 350 }, etat: 'valide',
  cree: '2026-10-02T08:00:00.000Z', maj: '2026-10-02T08:00:00.000Z'
};
fs.writeFileSync(path.join(process.env.ROI_DATA_DIR, 'comptes.json'), JSON.stringify({ suite: 1008, comptes: [ANCIEN], sessions: {} }));

const serveur = require('../server.js');

/* `ip` simule une autre adresse (X-Forwarded-For) : les garde-fous comptent par IP. */
function appel(base, methode, chemin, corps, cookie, ip, entetes) {
  return fetch(base + chemin, {
    method: methode,
    headers: Object.assign({}, corps ? { 'Content-Type': 'application/json' } : {}, cookie ? { Cookie: cookie } : {},
      ip ? { 'X-Forwarded-For': ip } : {}, entetes || {}),
    body: corps ? JSON.stringify(corps) : undefined,
    redirect: 'manual'
  });
}

(async function () {
  await new Promise(function (r) { serveur.listen(0, '127.0.0.1', r); });
  const base = 'http://127.0.0.1:' + serveur.address().port;
  let echecs = 0;
  async function t(nom, fn) {
    try { await fn(); console.log('  ✓ ' + nom); } catch (e) { echecs++; console.log('  ✗ ' + nom + '\n    ' + (e && e.message)); }
  }

  console.log('statique');
  await t('/ sert l\'accueil', async function () {
    const r = await appel(base, 'GET', '/');
    assert.equal(r.status, 200);
    assert.match(r.headers.get('content-type'), /text\/html/);
    assert.match(await r.text(), /Run On Invest/);
  });
  await t('/pour-qui redirige vers /pour-qui/', async function () {
    const r = await appel(base, 'GET', '/pour-qui');
    assert.equal(r.status, 301);
    assert.equal(r.headers.get('location'), '/pour-qui/');
  });
  await t('/inscription/, /connexion/, /espace/ répondent', async function () {
    for (const p of ['/inscription/', '/connexion/', '/espace/']) {
      assert.equal((await appel(base, 'GET', p)).status, 200, p);
    }
  });
  await t('les fichiers sensibles sont cachés', async function () {
    for (const p of ['/server.js', '/db.js', '/package.json', '/data/roi.db', '/data/comptes.json', '/test/serveur.test.js', '/.gitignore', '/../etc/passwd']) {
      const r = await appel(base, 'GET', p);
      assert.ok(r.status === 404 || r.status === 400, p + ' → ' + r.status);
    }
  });
  await t('woff2 servi avec le bon type', async function () {
    const r = await appel(base, 'GET', '/fonts/archivo-latin-wdth-normal.woff2');
    assert.equal(r.status, 200);
    assert.equal(r.headers.get('content-type'), 'font/woff2');
  });

  await t('le logo et le script de préinscription sont servis', async function () {
    for (const p of ['/assets/logo.svg', '/assets/logo-s.svg', '/assets/preinscription.js']) {
      assert.equal((await appel(base, 'GET', p)).status, 200, p);
    }
  });

  console.log('reprise de l\'ancien fichier JSON');
  await t('le compte de comptes.json est en base, le fichier est renommé', async function () {
    const c = serveur.base.parEmail(ANCIEN.email);
    assert.equal(c.reference, 'E01-001007');
    assert.equal(c.etat, 'valide');
    assert.deepEqual(c.vague, { code: 'early', nom: 'Early Bird', prix: 350 });
    assert.ok(!fs.existsSync(path.join(process.env.ROI_DATA_DIR, 'comptes.json')));
    assert.ok(fs.existsSync(path.join(process.env.ROI_DATA_DIR, 'comptes.json.repris')));
  });
  await t('il se connecte avec son ancien mot de passe', async function () {
    const r = await appel(base, 'POST', '/api/connexion', { email: ANCIEN.email, mdp: 'ancienmotdepasse' }, null, '10.0.0.9');
    assert.equal(r.status, 200);
    assert.equal((await r.json()).compte.prenom, 'Hugo');
  });

  console.log('préinscription');
  const emailPre = 'pre+' + Date.now() + '@runoninvest.fr';
  let pre = null, jeton = null;
  await t('préinscription incomplète → 422 avec les champs, sans mot de passe demandé', async function () {
    const r = await appel(base, 'POST', '/api/preinscription', { email: 'pas-un-mail' });
    assert.equal(r.status, 422);
    const j = await r.json();
    assert.ok(j.champs.email && j.champs.prenom && j.champs.nom && j.champs.fonction && j.champs.entreprise && j.champs.consent);
    assert.equal(j.champs.mdp, undefined);
  });
  await t('préinscription → 201, la référence suit l\'ancienne numérotation, la vague est gardée', async function () {
    const r = await appel(base, 'POST', '/api/preinscription', {
      prenom: ' Nora ', nom: 'Haddad', email: emailPre.toUpperCase(), fonction: 'Directrice commerciale', entreprise: 'Fret & Co',
      profil: 'commercial', objectif: 'vendre', distance: '5', source: 'linkedin', consent: true
    });
    assert.equal(r.status, 201);
    assert.equal(r.headers.get('set-cookie'), null, 'pas de session : une préinscription ne se connecte pas');
    const j = await r.json();
    pre = j.preinscription; jeton = j.jeton;
    assert.equal(pre.reference, 'E01-001008');
    assert.equal(pre.prenom, 'Nora');
    assert.equal(pre.email, emailPre);
    assert.equal(pre.etat, 'preinscrit');
    assert.equal(pre.distance, '5');
    assert.equal(pre.objectif, 'vendre');
    assert.equal(pre.compte, false);
    assert.ok(pre.vague && pre.vague.prix > 0);
    assert.match(jeton, /^[A-Za-z0-9_-]{32}$/);
    ['mdp', 'id', 'siren', 'voie', 'jeton'].forEach(function (k) { assert.equal(pre[k], undefined, k + ' ne sort jamais'); });
  });
  await t('même e-mail → 409, rien n\'est renvoyé ni modifié', async function () {
    const r = await appel(base, 'POST', '/api/preinscription', {
      prenom: 'Autre', nom: 'Personne', email: emailPre, fonction: 'x', entreprise: 'y', consent: true
    });
    assert.equal(r.status, 409);
    const j = await r.json();
    assert.equal(j.jeton, undefined);
    assert.equal(j.preinscription, undefined);
    assert.equal(serveur.base.parEmail(emailPre).prenom, 'Nora');
  });
  await t('une préinscription ne se connecte pas', async function () {
    const r = await appel(base, 'POST', '/api/connexion', { email: emailPre, mdp: '' }, null, '10.0.0.9');
    assert.equal(r.status, 401);
  });

  console.log('onboarding de l\'app');
  await t('GET /api/onboarding?jeton → le profil à reprendre, CORS ouvert', async function () {
    const r = await appel(base, 'GET', '/api/onboarding?jeton=' + jeton, null, null, '10.0.0.2');
    assert.equal(r.status, 200);
    assert.equal(r.headers.get('access-control-allow-origin'), '*');
    const o = (await r.json()).onboarding;
    assert.equal(o.reference, 'E01-001008');
    assert.equal(o.email, emailPre);
    assert.equal(o.fonction, 'Directrice commerciale');
    assert.equal(o.entreprise, 'Fret & Co');
    assert.equal(o.profil, 'commercial');
    assert.equal(o.etat, 'preinscrit');
    assert.equal(o.onboarde, false);
  });
  await t('jeton absent → 400, jeton inconnu → 404', async function () {
    assert.equal((await appel(base, 'GET', '/api/onboarding', null, null, '10.0.0.2')).status, 400);
    assert.equal((await appel(base, 'GET', '/api/onboarding?jeton=' + 'x'.repeat(32), null, null, '10.0.0.2')).status, 404);
  });
  await t('OPTIONS /api/onboarding → 204, POST autorisé', async function () {
    const r = await appel(base, 'OPTIONS', '/api/onboarding');
    assert.equal(r.status, 204);
    assert.equal(r.headers.get('access-control-allow-methods'), 'GET, HEAD, POST, OPTIONS');
    assert.equal(r.headers.get('access-control-allow-headers'), 'Content-Type');
  });
  await t('POST /api/onboarding note la fin de l\'onboarding, une seule fois', async function () {
    let r = await appel(base, 'POST', '/api/onboarding', { jeton: jeton }, null, '10.0.0.2');
    assert.equal(r.status, 200);
    assert.equal((await r.json()).onboarding.onboarde, true);
    const date = serveur.base.parEmail(emailPre).app_le;
    assert.ok(date);
    r = await appel(base, 'POST', '/api/onboarding', { jeton: jeton }, null, '10.0.0.2');
    assert.equal(serveur.base.parEmail(emailPre).app_le, date, 'la date ne bouge plus');
  });
  await t('GET /api/dossier relit aussi une préinscription (référence + e-mail), sans e-mail en réponse', async function () {
    const r = await appel(base, 'GET', '/api/dossier?reference=E01-001008&email=' + encodeURIComponent(emailPre), null, null, '10.0.0.2');
    assert.equal(r.status, 200);
    const d = (await r.json()).dossier;
    assert.equal(d.etat, 'preinscrit');
    assert.equal(d.email, undefined);
  });

  console.log('de la préinscription au dossier');
  await t('créer le compte avec le même e-mail garde la ligne, la référence et la vague', async function () {
    const avant = serveur.base.parEmail(emailPre);
    const r = await appel(base, 'POST', '/api/inscription', {
      prenom: 'Nora', nom: 'Haddad', email: emailPre, mdp: 'motdepasse2', fonction: 'Directrice commerciale', entreprise: 'Fret & Co',
      profil: 'commercial', voie: 'cooptation', objectif: 'vendre', distance: '5', sas: 'C2', consent: true
    });
    assert.equal(r.status, 201);
    const c = (await r.json()).compte;
    assert.equal(c.reference, 'E01-001008');
    assert.equal(c.etat, 'demande');
    assert.equal(c.sas, 'C2');
    assert.deepEqual(c.vague, avant.vague);
    const apres = serveur.base.parEmail(emailPre);
    assert.equal(apres.id, avant.id);
    assert.equal(apres.preinscrit_le, avant.preinscrit_le);
    assert.ok(apres.inscrit_le);
    assert.equal(serveur.base.liste().length, 2, 'toujours deux lignes : l\'ancien compte et Nora');
  });
  await t('le compte existe : une nouvelle préinscription renvoie vers la connexion', async function () {
    const r = await appel(base, 'POST', '/api/preinscription', {
      prenom: 'Nora', nom: 'Haddad', email: emailPre, fonction: 'x', entreprise: 'y', consent: true
    });
    assert.equal(r.status, 409);
    assert.equal((await r.json()).compte, true);
  });

  console.log('export d\'administration');
  await t('sans jeton ou avec un mauvais jeton → 404', async function () {
    assert.equal((await appel(base, 'GET', '/api/admin/dossiers')).status, 404);
    assert.equal((await appel(base, 'GET', '/api/admin/dossiers', null, null, null, { Authorization: 'Bearer faux' })).status, 404);
  });
  await t('avec le jeton → JSON, sans hachage, avec le lien d\'onboarding', async function () {
    const r = await appel(base, 'GET', '/api/admin/dossiers', null, null, null, { Authorization: 'Bearer jeton-admin-de-test' });
    assert.equal(r.status, 200);
    const j = await r.json();
    assert.equal(j.total, 2);
    assert.deepEqual(j.parEtat, { valide: 1, demande: 1 });
    const l = j.dossiers.find(function (x) { return x.email === emailPre; });
    assert.equal(l.source, 'linkedin');
    assert.equal(l.mdp, undefined);
    assert.ok(l.lien_app.indexOf('?dossier=E01-001008&email=') > 0 && l.lien_app.indexOf('&jeton=' + jeton) > 0);
  });
  await t('?format=csv → un fichier lisible par un tableur, filtrable par état', async function () {
    const r = await appel(base, 'GET', '/api/admin/dossiers?format=csv&etat=valide', null, null, null, { Authorization: 'Bearer jeton-admin-de-test' });
    assert.equal(r.status, 200);
    assert.match(r.headers.get('content-type'), /text\/csv/);
    const lignes = (await r.text()).trim().split('\r\n');
    assert.equal(lignes.length, 2);
    assert.match(lignes[0], /reference;etat;prenom/);
    assert.match(lignes[1], /"E01-001007";"valide";"Hugo"/);
  });

  console.log('compte');
  let cookie = null;
  let reference = null;
  const email = 'test+' + Date.now() + '@runoninvest.fr';
  await t('inscription incomplète → 422 avec les champs', async function () {
    const r = await appel(base, 'POST', '/api/inscription', { email: 'pas-un-mail', mdp: 'court' });
    assert.equal(r.status, 422);
    const j = await r.json();
    assert.ok(j.champs.email && j.champs.mdp && j.champs.prenom && j.champs.consent);
  });
  await t('inscription complète → 201 + cookie de session', async function () {
    const r = await appel(base, 'POST', '/api/inscription', {
      prenom: 'Léa', nom: 'Martin', email: email, mdp: 'motdepasse1', fonction: 'Fondatrice', entreprise: 'Nordwind',
      profil: 'entrepreneur', voie: 'kbis', objectif: 'financer', distance: '10', sas: 'D2', formule: 'premium', consent: true
    });
    assert.equal(r.status, 201);
    const j = await r.json();
    assert.equal(j.compte.email, email);
    assert.equal(j.compte.objectif, 'financer');
    assert.equal(j.compte.sas, 'D2');
    assert.equal(j.compte.formule, 'premium');
    assert.equal(j.compte.reference, 'E01-001009');
    assert.equal(j.compte.etat, 'demande');
    assert.equal(j.compte.mdp, undefined, 'le hachage ne sort jamais');
    reference = j.compte.reference;
    cookie = (r.headers.get('set-cookie') || '').split(';')[0];
    assert.match(cookie, /^roi_session=[0-9a-f]{64}$/);
  });
  await t('même e-mail → 409', async function () {
    const r = await appel(base, 'POST', '/api/inscription', {
      prenom: 'A', nom: 'B', email: email.toUpperCase(), mdp: 'motdepasse1', fonction: 'x', entreprise: 'y', consent: true
    });
    assert.equal(r.status, 409);
  });

  console.log('le pont vers l\'app');
  await t('GET /api/dossier → 200, le dossard sans rien de privé, CORS ouvert', async function () {
    // Référence en minuscules et e-mail en majuscules avec des espaces : le serveur normalise.
    const r = await appel(base, 'GET', '/api/dossier?reference=' + encodeURIComponent(' ' + reference.toLowerCase()) + '&email=' + encodeURIComponent(email.toUpperCase() + ' '));
    assert.equal(r.status, 200);
    assert.equal(r.headers.get('access-control-allow-origin'), '*');
    assert.match(r.headers.get('vary') || '', /Origin/);
    const j = await r.json();
    assert.equal(j.dossier.reference, reference);
    assert.equal(j.dossier.prenom, 'Léa');
    assert.equal(j.dossier.nom, 'Martin');
    assert.equal(j.dossier.fonction, 'Fondatrice');
    assert.equal(j.dossier.entreprise, 'Nordwind');
    assert.equal(j.dossier.profil, 'entrepreneur');
    assert.equal(j.dossier.distance, '10');
    assert.equal(j.dossier.objectif, 'financer');
    assert.equal(j.dossier.sas, 'D2');
    assert.equal(j.dossier.formule, 'premium');
    assert.equal(j.dossier.etat, 'demande');
    assert.equal(j.dossier.edition, '01');
    assert.ok(j.dossier.vague && j.dossier.vague.code, 'la vague est là');
    ['email', 'mdp', 'id', 'siren', 'voie', 'cree', 'maj'].forEach(function (k) {
      assert.equal(j.dossier[k], undefined, k + ' ne sort jamais');
    });
  });
  await t('HEAD /api/dossier → 200 sans corps', async function () {
    const r = await appel(base, 'HEAD', '/api/dossier?reference=' + reference + '&email=' + encodeURIComponent(email));
    assert.equal(r.status, 200);
    assert.equal(await r.text(), '');
  });
  await t('GET /api/dossier mauvais e-mail → 404, même message', async function () {
    const r = await appel(base, 'GET', '/api/dossier?reference=' + reference + '&email=autre%40runoninvest.fr');
    assert.equal(r.status, 404);
    assert.equal((await r.json()).erreur, 'Aucun dossier avec cette référence et cet e-mail.');
    const r2 = await appel(base, 'GET', '/api/dossier?reference=E01-999999&email=' + encodeURIComponent(email));
    assert.equal(r2.status, 404);
    assert.equal((await r2.json()).erreur, 'Aucun dossier avec cette référence et cet e-mail.');
  });
  await t('GET /api/dossier sans référence ou sans e-mail → 400', async function () {
    for (const q of ['', '?reference=' + reference, '?email=' + encodeURIComponent(email)]) {
      const r = await appel(base, 'GET', '/api/dossier' + q);
      assert.equal(r.status, 400, q || '(vide)');
      assert.equal((await r.json()).erreur, 'Référence et e-mail requis.');
    }
  });
  await t('OPTIONS /api/dossier → 204 + en-têtes CORS', async function () {
    const r = await appel(base, 'OPTIONS', '/api/dossier');
    assert.equal(r.status, 204);
    assert.equal(r.headers.get('access-control-allow-origin'), '*');
    assert.equal(r.headers.get('access-control-allow-methods'), 'GET, HEAD, OPTIONS');
    assert.equal(r.headers.get('access-control-max-age'), '86400');
  });
  await t('POST /api/dossier → 405 : l\'app lit, elle n\'écrit jamais', async function () {
    const r = await appel(base, 'POST', '/api/dossier', { reference: reference });
    assert.equal(r.status, 405);
  });

  console.log('session');
  await t('GET /api/moi avec le cookie', async function () {
    const r = await appel(base, 'GET', '/api/moi', null, cookie);
    assert.equal(r.status, 200);
    assert.equal((await r.json()).compte.prenom, 'Léa');
  });
  await t('GET /api/moi sans cookie → 401', async function () {
    assert.equal((await appel(base, 'GET', '/api/moi')).status, 401);
  });
  await t('PATCH /api/moi change formule et distance, ignore les valeurs hors liste', async function () {
    const r = await appel(base, 'PATCH', '/api/moi', { formule: 'cercle', distance: '42', fonction: 'CEO' }, cookie);
    assert.equal(r.status, 200);
    const c = (await r.json()).compte;
    assert.equal(c.formule, 'cercle');
    assert.equal(c.distance, '10');
    assert.equal(c.fonction, 'CEO');
    assert.equal(c.sas, 'D2', 'une distance refusée ne touche pas au sas');
  });
  await t('PATCH /api/moi : le sas suit la distance, un objectif hors liste est ignoré', async function () {
    let r = await appel(base, 'PATCH', '/api/moi', { distance: '21', objectif: 'spéculer' }, cookie);
    let c = (await r.json()).compte;
    assert.equal(c.distance, '21');
    assert.equal(c.sas, 'S1', 'nouvelle distance sans sas → premier sas, le départ le plus tôt');
    assert.equal(c.objectif, 'financer');
    r = await appel(base, 'PATCH', '/api/moi', { sas: 'C2' }, cookie);
    assert.equal((await r.json()).compte.sas, 'S1', 'un sas d\'une autre distance est refusé');
    r = await appel(base, 'PATCH', '/api/moi', { distance: '10', sas: 'D3', objectif: 'recruter' }, cookie);
    c = (await r.json()).compte;
    assert.equal(c.sas, 'D3');
    assert.equal(c.objectif, 'recruter');
  });
  await t('déconnexion puis /api/moi → 401', async function () {
    const r = await appel(base, 'POST', '/api/deconnexion', null, cookie);
    assert.equal(r.status, 200);
    assert.equal((await appel(base, 'GET', '/api/moi', null, cookie)).status, 401);
  });
  await t('connexion mauvais mot de passe → 401', async function () {
    const r = await appel(base, 'POST', '/api/connexion', { email: email, mdp: 'faux' });
    assert.equal(r.status, 401);
  });
  await t('connexion → 200 + nouvelle session', async function () {
    const r = await appel(base, 'POST', '/api/connexion', { email: email, mdp: 'motdepasse1' });
    assert.equal(r.status, 200);
    cookie = (r.headers.get('set-cookie') || '').split(';')[0];
    const r2 = await appel(base, 'GET', '/api/moi', null, cookie);
    assert.equal((await r2.json()).compte.formule, 'cercle');
  });
  await t('les données sont sur disque, mot de passe haché', async function () {
    assert.ok(fs.statSync(path.join(process.env.ROI_DATA_DIR, 'roi.db')).size > 0);
    const c = serveur.base.parEmail(email);
    assert.match(c.mdp, /^[0-9a-f]{32}:[0-9a-f]{128}$/);
    const brut = fs.readFileSync(path.join(process.env.ROI_DATA_DIR, 'roi.db'));
    assert.ok(brut.indexOf(cookie.split('=')[1]) < 0, 'le cookie de session n\'est pas en clair dans la base');
  });
  await t('au-delà de dix lectures par minute → 429', async function () {
    let dernier = 0;
    for (let i = 0; i < 12 && dernier !== 429; i++) {
      dernier = (await appel(base, 'GET', '/api/dossier?reference=' + reference + '&email=' + encodeURIComponent(email))).status;
    }
    assert.equal(dernier, 429);
  });
  await t('route inconnue → 404 JSON', async function () {
    const r = await appel(base, 'GET', '/api/rien');
    assert.equal(r.status, 404);
    assert.match(r.headers.get('content-type'), /json/);
  });

  serveur.close();
  serveur.base.ferme();
  fs.rmSync(process.env.ROI_DATA_DIR, { recursive: true, force: true });
  console.log(echecs ? '\n' + echecs + ' échec(s)' : '\nTout passe.');
  process.exit(echecs ? 1 : 0);
})();
