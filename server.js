/* ==========================================================================
   R.O.I — RUN ON INVESTMENT · serveur
   Sert le site statique et expose une petite API : la préinscription, puis
   le compte (inscription, connexion, espace personnel). Zéro dépendance :
   Node ≥ 22.13 suffit (SQLite intégré, voir db.js).

   Données : une base SQLite (data/roi.db par défaut, ROI_DATA_DIR pour la
   déplacer — sur Railway, monter un volume dessus). Les mots de passe sont
   hachés en scrypt, la session vit dans un cookie HttpOnly.

   Ce n'est pas la billetterie : le paiement arrive après la validation du
   dossier, hors de ce serveur. Ici on préinscrit, on crée le compte, on
   garde la vague, on suit le dossier. Et on tend un pont vers l'app R.O.I :
   GET /api/onboarding (le profil à reprendre) et GET /api/dossier (l'état
   du dossard). L'app lit ; elle n'écrit qu'une chose, « onboarding terminé ».
   ========================================================================== */
'use strict';

const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const RACINE = __dirname;
const PORT = Number(process.env.PORT) || 3000;
const DATA_DIR = process.env.ROI_DATA_DIR || path.join(RACINE, 'data');
const ADMIN = process.env.ROI_ADMIN_TOKEN || '';
// L'app R.O.I : sert à écrire les liens d'onboarding dans l'export d'administration.
const APP_URL = (process.env.ROI_APP_URL || 'https://roi-mvp.up.railway.app').replace(/\/+$/, '');
const base = require('./db.js').ouvre(DATA_DIR);
const COOKIE = 'roi_session';
const DUREE_SESSION = 30 * 24 * 3600 * 1000; // 30 jours

const DISTANCES = ['5', '10', '21'];
const FORMULES = ['dossard', 'premium', 'cercle'];
const PROFILS = ['entrepreneur', 'intrapreneur', 'dirigeant', 'commercial', 'investisseur', 'autre'];
const VOIES = ['kbis', 'sirene', 'cooptation'];
// Ce que le participant vient chercher : imprimé au verso du dossard, et
// quartier de l'Arena où ses rendez-vous auront lieu.
const OBJECTIFS = ['recruter', 'financer', 'vendre', 'associer', 'pairs'];
// Les sas de départ, par distance, du plus lent au plus rapide. Le temps
// visé choisit le sas ; le sas fixe l'heure de départ (voir inscription/index.html).
const SAS = { '5': ['C1', 'C2'], '10': ['D1', 'D2', 'D3'], '21': ['S1', 'S2', 'S3'] };
/* Un sas qui n'appartient pas à la distance retombe sur le premier sas de
   celle-ci (le plus lent, donc le départ le plus tôt) : on n'arrive jamais
   après la fenêtre à cause d'une incohérence de formulaire. */
function sasPour(distance, sas) { return dansListe(sas, SAS[distance], SAS[distance][0]); }

/* ---- Mots de passe ---- */
function hache(mdp) {
  const sel = crypto.randomBytes(16);
  const cle = crypto.scryptSync(mdp, sel, 64);
  return sel.toString('hex') + ':' + cle.toString('hex');
}
function verifie(mdp, stocke) {
  const [selHex, cleHex] = String(stocke || '').split(':');
  if (!selHex || !cleHex) { return false; }
  const attendu = Buffer.from(cleHex, 'hex');
  const cle = crypto.scryptSync(mdp, Buffer.from(selHex, 'hex'), attendu.length);
  return attendu.length === cle.length && crypto.timingSafeEqual(attendu, cle);
}

/* ---- Sessions ---- */
function litCookies(req) {
  const out = {};
  (req.headers.cookie || '').split(';').forEach(function (p) {
    const i = p.indexOf('=');
    if (i > 0) { out[p.slice(0, i).trim()] = decodeURIComponent(p.slice(i + 1).trim()); }
  });
  return out;
}
function estHttps(req) {
  return (req.headers['x-forwarded-proto'] || '').split(',')[0].trim() === 'https';
}
function poseSession(req, res, id) {
  const jeton = crypto.randomBytes(32).toString('hex');
  base.poseSession(jeton, id, Date.now() + DUREE_SESSION);
  res.setHeader('Set-Cookie', COOKIE + '=' + jeton + '; Path=/; HttpOnly; SameSite=Lax; Max-Age=' + (DUREE_SESSION / 1000) + (estHttps(req) ? '; Secure' : ''));
}
function videSession(req, res) {
  const jeton = litCookies(req)[COOKIE];
  if (jeton) { base.oteSession(jeton); }
  res.setHeader('Set-Cookie', COOKIE + '=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0');
}
function compteCourant(req) {
  const jeton = litCookies(req)[COOKIE];
  return jeton ? base.session(jeton) : null;
}

/* ---- Garde-fous, par minute et par IP ----
   « lecture » : la connexion et les lectures de l'app (10 essais), un seul
   compteur pour les deux. « ecriture » : les préinscriptions (20 envois). */
const essais = new Map();
function tropDEssais(req, seau, max) {
  const ip = (req.headers['x-forwarded-for'] || req.socket.remoteAddress || '').split(',')[0].trim();
  const cle = (seau || 'lecture') + ' ' + ip;
  const now = Date.now();
  const l = (essais.get(cle) || []).filter(function (t) { return now - t < 60000; });
  l.push(now);
  essais.set(cle, l);
  return l.length > (max || 10);
}
// Les compteurs des IP qui ne reviennent pas ne restent pas en mémoire.
setInterval(function () {
  const now = Date.now();
  essais.forEach(function (l, cle) { if (!l.length || now - l[l.length - 1] > 60000) { essais.delete(cle); } });
}, 600000).unref();

/* ---- Utilitaires HTTP ---- */
function json(res, code, corps, req) {
  const s = JSON.stringify(corps);
  res.writeHead(code, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
    'Content-Length': Buffer.byteLength(s)
  });
  res.end(req && req.method === 'HEAD' ? undefined : s);
}
function litCorps(req) {
  return new Promise(function (resolve, reject) {
    let taille = 0; const morceaux = [];
    req.on('data', function (c) {
      taille += c.length;
      if (taille > 64 * 1024) { reject(new Error('trop gros')); req.destroy(); return; }
      morceaux.push(c);
    });
    req.on('end', function () {
      if (!morceaux.length) { return resolve({}); }
      try { resolve(JSON.parse(Buffer.concat(morceaux).toString('utf8'))); }
      catch (e) { reject(new Error('json')); }
    });
    req.on('error', reject);
  });
}
function texte(v, max) { return String(v == null ? '' : v).trim().slice(0, max || 120); }
function emailValide(e) { return /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(e) && e.length <= 160; }
function dansListe(v, liste, defaut) { return liste.indexOf(v) >= 0 ? v : defaut; }

function vagueCourante() {
  // Les dates des vagues vivent aussi dans index.html — garder les deux alignées.
  const t = Date.now();
  if (t <= Date.parse('2026-11-30T23:59:59+01:00')) { return { code: 'early', nom: 'Early Bird', prix: 350 }; }
  if (t <= Date.parse('2027-01-31T23:59:59+01:00')) { return { code: 'regulier', nom: 'Régulier', prix: 400 }; }
  return { code: 'last', nom: 'Last Call', prix: 500 };
}

/* Ce que le navigateur a le droit de voir d'un compte : jamais le hachage,
   ni le jeton d'onboarding. */
function publie(c) {
  return {
    id: c.id, reference: c.reference, prenom: c.prenom, nom: c.nom, email: c.email,
    fonction: c.fonction, entreprise: c.entreprise, profil: c.profil, voie: c.voie, siren: c.siren,
    objectif: c.objectif, distance: c.distance, sas: c.sas, formule: c.formule, vague: c.vague, etat: c.etat,
    cree: c.cree, maj: c.maj
  };
}

/* Ce que l'app a le droit de voir d'un dossier : ni e-mail, ni id, ni SIREN,
   ni hachage, ni dates. De quoi reconnaître un dossard, rien de plus. */
function publieDossier(c) {
  return {
    reference: c.reference, prenom: c.prenom, nom: c.nom,
    fonction: c.fonction, entreprise: c.entreprise, profil: c.profil, objectif: c.objectif,
    distance: c.distance, sas: c.sas, formule: c.formule, vague: c.vague, etat: c.etat,
    edition: '01'
  };
}

/* Ce que rend le jeton d'onboarding : le profil à reprendre, e-mail compris.
   Le jeton est personnel (192 bits, remis une seule fois, à la préinscription) :
   qui le présente est la personne elle-même. Jamais le SIREN, la voie de
   justificatif ni le hachage. */
function publieOnboarding(c) {
  return Object.assign(publieDossier(c), {
    email: c.email,
    compte: !!c.mdp,            // true : un mot de passe existe, l'espace est ouvert
    onboarde: !!c.app_le        // true : l'onboarding de l'app a déjà été terminé
  });
}

/* Les champs communs à la préinscription et à l'inscription. */
function champsProfil(d) {
  return {
    email: texte(d.email, 160).toLowerCase(),
    prenom: texte(d.prenom, 60), nom: texte(d.nom, 60),
    fonction: texte(d.fonction, 80), entreprise: texte(d.entreprise, 80)
  };
}
function erreursProfil(p, d) {
  const erreurs = {};
  if (!p.prenom) { erreurs.prenom = 'Ton prénom.'; }
  if (!p.nom) { erreurs.nom = 'Ton nom.'; }
  if (!emailValide(p.email)) { erreurs.email = 'Une adresse e-mail valide.'; }
  if (!p.fonction) { erreurs.fonction = 'Ton métier, tel qu\'il figurera sur le dossard.'; }
  if (!p.entreprise) { erreurs.entreprise = 'Ton entreprise, ou ton nom si tu exerces en propre.'; }
  if (!d.consent) { erreurs.consent = 'Il faut accepter pour continuer.'; }
  return erreurs;
}

function adminAutorise(req) {
  if (!ADMIN) { return false; }
  const recu = Buffer.from(String(req.headers.authorization || '').replace(/^Bearer\s+/i, ''));
  const attendu = Buffer.from(ADMIN);
  return recu.length === attendu.length && crypto.timingSafeEqual(recu, attendu);
}
function lienApp(c) {
  return APP_URL + '/?dossier=' + encodeURIComponent(c.reference) + '&email=' + encodeURIComponent(c.email) + '&jeton=' + encodeURIComponent(c.jeton);
}
const COLONNES_EXPORT = ['reference', 'etat', 'prenom', 'nom', 'email', 'fonction', 'entreprise', 'profil', 'objectif',
  'distance', 'sas', 'formule', 'vague', 'prix', 'voie', 'siren', 'source', 'preinscrit_le', 'inscrit_le', 'app_le', 'lien_app'];
function ligneExport(c) {
  return {
    reference: c.reference, etat: c.etat, prenom: c.prenom, nom: c.nom, email: c.email, fonction: c.fonction,
    entreprise: c.entreprise, profil: c.profil, objectif: c.objectif, distance: c.distance, sas: c.sas || '',
    formule: c.formule, vague: c.vague.nom, prix: c.vague.prix, voie: c.voie || '', siren: c.siren || '',
    source: c.source || '', preinscrit_le: c.preinscrit_le || '', inscrit_le: c.inscrit_le || '', app_le: c.app_le || '',
    lien_app: lienApp(c)
  };
}
function celluleCsv(v) {
  let s = String(v == null ? '' : v);
  // Un tableur exécute une cellule qui commence par = + - @ : on la désamorce.
  if (/^[=+\-@\t\r]/.test(s)) { s = '\'' + s; }
  return '"' + s.replace(/"/g, '""') + '"';
}

/* ---- Routes API ---- */
async function api(req, res, url) {
  const route = req.method + ' ' + url.pathname;

  if (route === 'GET /api/sante' || route === 'HEAD /api/sante') {
    return json(res, 200, { ok: true, vague: vagueCourante() }, req);
  }

  /* ---- La préinscription ----
     Une minute, sans mot de passe ni paiement. Elle crée la ligne en base,
     attribue la référence et garde la vague du jour. La réponse porte le
     jeton d'onboarding : c'est le seul moment où il est remis. */
  if (route === 'POST /api/preinscription') {
    if (tropDEssais(req, 'ecriture', 20)) { return json(res, 429, { erreur: 'Trop d\'envois. Réessaie dans une minute.' }); }
    let d; try { d = await litCorps(req); } catch (e) { return json(res, 400, { erreur: 'Requête illisible.' }); }
    const p = champsProfil(d);
    const erreurs = erreursProfil(p, d);
    if (Object.keys(erreurs).length) { return json(res, 422, { erreur: 'Quelques champs à revoir.', champs: erreurs }); }
    const deja = base.parEmail(p.email);
    if (deja) {
      // Rien n'est modifié ni renvoyé : seule la personne qui a le jeton relit sa préinscription.
      return json(res, 409, deja.mdp
        ? { erreur: 'Un dossier existe déjà avec cette adresse.', champs: { email: 'Adresse déjà inscrite. Connecte-toi.' }, compte: true }
        : { erreur: 'Cette adresse est déjà préinscrite.', champs: { email: 'Adresse déjà préinscrite : ta place est gardée.' }, compte: false });
    }
    const now = new Date().toISOString();
    const c = base.cree(Object.assign(p, {
      profil: dansListe(d.profil, PROFILS, 'autre'),
      objectif: dansListe(d.objectif, OBJECTIFS, 'pairs'),
      distance: dansListe(String(d.distance), DISTANCES, '10'),
      vague: vagueCourante(),
      etat: 'preinscrit',
      source: texte(d.source, 80),
      preinscrit_le: now
    }));
    return json(res, 201, { preinscription: publieOnboarding(c), jeton: c.jeton });
  }

  if (route === 'POST /api/inscription') {
    if (tropDEssais(req, 'ecriture', 20)) { return json(res, 429, { erreur: 'Trop d\'envois. Réessaie dans une minute.' }); }
    let d; try { d = await litCorps(req); } catch (e) { return json(res, 400, { erreur: 'Requête illisible.' }); }
    const p = champsProfil(d);
    const mdp = String(d.mdp || '');
    const erreurs = erreursProfil(p, d);
    if (mdp.length < 8) { erreurs.mdp = 'Huit caractères au minimum.'; }
    if (erreurs.consent) { erreurs.consent = 'Il faut accepter les conditions de participation.'; }
    if (Object.keys(erreurs).length) { return json(res, 422, { erreur: 'Quelques champs à revoir.', champs: erreurs }); }

    const deja = base.parEmail(p.email);
    if (deja && deja.mdp) {
      return json(res, 409, { erreur: 'Un compte existe déjà avec cette adresse.', champs: { email: 'Adresse déjà utilisée. Connecte-toi.' } });
    }
    const distance = dansListe(String(d.distance), DISTANCES, '10');
    const now = new Date().toISOString();
    const dossier = {
      mdp: hache(mdp), prenom: p.prenom, nom: p.nom, fonction: p.fonction, entreprise: p.entreprise,
      profil: dansListe(d.profil, PROFILS, 'autre'),
      voie: dansListe(d.voie, VOIES, 'kbis'),
      siren: texte(d.siren, 20).replace(/\s+/g, ''),
      objectif: dansListe(d.objectif, OBJECTIFS, 'pairs'),
      distance: distance,
      sas: sasPour(distance, d.sas),
      formule: dansListe(d.formule, FORMULES, 'dossard'),
      etat: 'demande',           // preinscrit → demande → justificatif → valide → paye
      inscrit_le: now, maj: now
    };
    // Une préinscription devient un dossier : même ligne, même référence, et
    // la vague gardée le jour de la préinscription.
    const c = deja
      ? base.maj(deja.id, dossier)
      : base.cree(Object.assign(dossier, { email: p.email, vague: vagueCourante(), source: texte(d.source, 80) }));
    poseSession(req, res, c.id);
    return json(res, 201, { compte: publie(c) });
  }

  if (route === 'POST /api/connexion') {
    if (tropDEssais(req)) { return json(res, 429, { erreur: 'Trop d\'essais. Réessaie dans une minute.' }); }
    let d; try { d = await litCorps(req); } catch (e) { return json(res, 400, { erreur: 'Requête illisible.' }); }
    const c = base.parEmail(texte(d.email, 160).toLowerCase());
    // Une préinscription n'a pas de mot de passe : elle ne se connecte pas.
    if (!c || !c.mdp || !verifie(String(d.mdp || ''), c.mdp)) {
      return json(res, 401, { erreur: 'Adresse ou mot de passe inconnu.' });
    }
    poseSession(req, res, c.id);
    return json(res, 200, { compte: publie(c) });
  }

  if (route === 'POST /api/deconnexion') {
    videSession(req, res);
    return json(res, 200, { ok: true });
  }

  if (route === 'GET /api/moi') {
    const c = compteCourant(req);
    if (!c) { return json(res, 401, { erreur: 'Pas de session.' }); }
    return json(res, 200, { compte: publie(c) });
  }

  if (route === 'PATCH /api/moi') {
    const c = compteCourant(req);
    if (!c) { return json(res, 401, { erreur: 'Pas de session.' }); }
    let d; try { d = await litCorps(req); } catch (e) { return json(res, 400, { erreur: 'Requête illisible.' }); }
    const m = {};
    if (d.prenom != null) { m.prenom = texte(d.prenom, 60) || c.prenom; }
    if (d.nom != null) { m.nom = texte(d.nom, 60) || c.nom; }
    if (d.fonction != null) { m.fonction = texte(d.fonction, 80) || c.fonction; }
    if (d.entreprise != null) { m.entreprise = texte(d.entreprise, 80) || c.entreprise; }
    if (d.profil != null) { m.profil = dansListe(d.profil, PROFILS, c.profil); }
    if (d.voie != null) { m.voie = dansListe(d.voie, VOIES, c.voie); }
    if (d.siren != null) { m.siren = texte(d.siren, 20).replace(/\s+/g, ''); }
    if (d.objectif != null) { m.objectif = dansListe(d.objectif, OBJECTIFS, c.objectif || 'pairs'); }
    if (d.distance != null) { m.distance = dansListe(String(d.distance), DISTANCES, c.distance); }
    // Changer de distance sans préciser le sas ramène au premier sas de la nouvelle distance.
    if (d.sas != null || d.distance != null) { m.sas = sasPour(m.distance || c.distance, d.sas != null ? d.sas : c.sas); }
    if (d.formule != null) { m.formule = dansListe(d.formule, FORMULES, c.formule); }
    if (d.mdp) {
      if (String(d.mdp).length < 8) { return json(res, 422, { erreur: 'Huit caractères au minimum.', champs: { mdp: 'Huit caractères au minimum.' } }); }
      m.mdp = hache(String(d.mdp));
    }
    m.maj = new Date().toISOString();
    return json(res, 200, { compte: publie(base.maj(c.id, m)) });
  }

  /* ---- Le pont vers l'app ----
     L'app R.O.I (annuaire, rencontres, sorties — toute l'année) vit sur une
     autre origine. Deux lectures publiques, CORS ouvert, sans cookie :

     GET /api/onboarding?jeton=…            le profil à reprendre à l'onboarding
     GET /api/dossier?reference=…&email=…   l'état du dossard, sans coordonnées

     et une seule écriture : POST /api/onboarding { jeton } note que
     l'onboarding est terminé dans l'app. Rien d'autre ne change depuis l'app. */
  if (url.pathname === '/api/onboarding' || url.pathname === '/api/dossier') {
    const onboarding = url.pathname === '/api/onboarding';
    const methodes = onboarding ? 'GET, HEAD, POST, OPTIONS' : 'GET, HEAD, OPTIONS';
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Vary', 'Origin');
    if (req.method === 'OPTIONS') {
      res.writeHead(204, {
        'Access-Control-Allow-Methods': methodes,
        'Access-Control-Allow-Headers': 'Content-Type',
        'Access-Control-Max-Age': '86400'
      });
      return res.end();
    }
    if (methodes.indexOf(req.method) < 0) {
      res.setHeader('Allow', methodes);
      return json(res, 405, { erreur: 'Méthode non autorisée.' }, req);
    }
    if (tropDEssais(req)) { return json(res, 429, { erreur: 'Trop d\'essais. Réessaie dans une minute.' }, req); }

    if (onboarding) {
      let jeton = url.searchParams.get('jeton');
      if (req.method === 'POST') {
        let d; try { d = await litCorps(req); } catch (e) { return json(res, 400, { erreur: 'Requête illisible.' }); }
        jeton = d.jeton;
      }
      jeton = texte(jeton, 80);
      if (!jeton) { return json(res, 400, { erreur: 'Jeton requis.' }, req); }
      let c = base.parJeton(jeton);
      if (!c) { return json(res, 404, { erreur: 'Aucune préinscription avec ce jeton.' }, req); }
      // Seule la première fois compte : la date ne bouge plus ensuite.
      if (req.method === 'POST' && !c.app_le) { c = base.maj(c.id, { app_le: new Date().toISOString() }); }
      return json(res, 200, { onboarding: publieOnboarding(c) }, req);
    }

    const reference = texte(url.searchParams.get('reference'), 20).toUpperCase();
    const email = texte(url.searchParams.get('email'), 160).toLowerCase();
    if (!reference || !email) { return json(res, 400, { erreur: 'Référence et e-mail requis.' }, req); }
    const c = base.parReference(reference, email);
    // Même message que la référence ou l'e-mail soit faux : on n'énumère pas.
    if (!c) { return json(res, 404, { erreur: 'Aucun dossier avec cette référence et cet e-mail.' }, req); }
    return json(res, 200, { dossier: publieDossier(c) }, req);
  }

  /* ---- L'export d'administration ----
     Fermé tant que ROI_ADMIN_TOKEN n'est pas posé. Avec le jeton en
     Authorization: Bearer, rend les préinscriptions et les dossiers, en JSON
     ou en CSV (?format=csv), filtrables par état (?etat=preinscrit). */
  if (url.pathname === '/api/admin/dossiers') {
    if (!adminAutorise(req) || tropDEssais(req, 'admin', 30)) { return json(res, 404, { erreur: 'Route inconnue.' }); }
    if (req.method !== 'GET') { res.setHeader('Allow', 'GET'); return json(res, 405, { erreur: 'Méthode non autorisée.' }); }
    const lignes = base.liste(texte(url.searchParams.get('etat'), 20) || null).map(ligneExport);
    if (url.searchParams.get('format') === 'csv') {
      const csv = '﻿' + [COLONNES_EXPORT.join(';')].concat(lignes.map(function (l) {
        return COLONNES_EXPORT.map(function (k) { return celluleCsv(l[k]); }).join(';');
      })).join('\r\n') + '\r\n';
      res.writeHead(200, {
        'Content-Type': 'text/csv; charset=utf-8', 'Cache-Control': 'no-store',
        'Content-Disposition': 'attachment; filename="roi-dossiers-' + new Date().toISOString().slice(0, 10) + '.csv"'
      });
      return res.end(csv);
    }
    return json(res, 200, { total: lignes.length, parEtat: base.comptes(), dossiers: lignes });
  }

  return json(res, 404, { erreur: 'Route inconnue.' });
}

/* ---- Statique ---- */
const TYPES = {
  '.html': 'text/html; charset=utf-8', '.css': 'text/css; charset=utf-8', '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8', '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg', '.webp': 'image/webp', '.ico': 'image/x-icon', '.woff2': 'font/woff2', '.woff': 'font/woff',
  '.txt': 'text/plain; charset=utf-8', '.xml': 'application/xml; charset=utf-8', '.webmanifest': 'application/manifest+json', '.pdf': 'application/pdf'
};
const INTERDIT = ['data', 'node_modules', 'test', 'server.js', 'db.js', 'package.json', 'package-lock.json', 'README.md'];

function statique(req, res, url) {
  if (req.method !== 'GET' && req.method !== 'HEAD') {
    res.writeHead(405, { Allow: 'GET, HEAD' }); return res.end();
  }
  let chemin;
  try { chemin = decodeURIComponent(url.pathname); } catch (e) { res.writeHead(400); return res.end(); }
  const segments = chemin.split('/').filter(Boolean);
  if (segments.some(function (s) { return s === '..' || s.startsWith('.'); }) || INTERDIT.indexOf(segments[0]) >= 0) {
    res.writeHead(404); return res.end();
  }
  let fichier = path.join(RACINE, ...segments);
  let st = null;
  try { st = fs.statSync(fichier); } catch (e) { /* absent */ }
  if (st && st.isDirectory()) {
    // /pour-qui → /pour-qui/ : les liens relatifs des pages en dépendent.
    if (!chemin.endsWith('/')) {
      res.writeHead(301, { Location: chemin + '/' + url.search }); return res.end();
    }
    fichier = path.join(fichier, 'index.html');
    try { st = fs.statSync(fichier); } catch (e) { st = null; }
  }
  if (!st || !st.isFile()) {
    res.writeHead(404, { 'Content-Type': 'text/html; charset=utf-8' });
    return res.end('<!doctype html><html lang="fr"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>404 · R.O.I.</title><body style="margin:0;font-family:system-ui,sans-serif;background:#EFEDE8;color:#111111;padding:10vh 8vw"><p style="font:600 12px/1 system-ui,sans-serif;letter-spacing:.18em;color:#B5412B">404</p><h1 style="font-weight:900;text-transform:uppercase;letter-spacing:-.03em">Hors parcours.</h1><p><a href="/" style="color:#B5412B">← Retour au départ</a></p>');
  }
  const ext = path.extname(fichier).toLowerCase();
  const entetes = {
    'Content-Type': TYPES[ext] || 'application/octet-stream',
    'Content-Length': st.size,
    'Cache-Control': ext === '.html' ? 'no-cache' : (ext === '.woff2' || ext === '.jpg' ? 'public, max-age=31536000, immutable' : 'public, max-age=3600'),
    'X-Content-Type-Options': 'nosniff'
  };
  res.writeHead(200, entetes);
  if (req.method === 'HEAD') { return res.end(); }
  fs.createReadStream(fichier).pipe(res);
}

/* ---- Serveur ---- */
const serveur = http.createServer(function (req, res) {
  const url = new URL(req.url, 'http://' + (req.headers.host || 'localhost'));
  if (url.pathname.startsWith('/api/')) {
    api(req, res, url).catch(function (e) {
      console.error(e);
      json(res, 500, { erreur: 'Erreur côté serveur.' });
    });
  } else {
    statique(req, res, url);
  }
});

if (require.main === module) {
  serveur.listen(PORT, '0.0.0.0', function () {
    console.log('R.O.I. · Run On Invest · http://localhost:' + PORT + ' · base : ' + base.fichier);
  });
}

module.exports = serveur;
module.exports.base = base;
