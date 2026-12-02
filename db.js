/* ==========================================================================
   R.O.I — RUN ON INVESTMENT · la base de données
   SQLite, par le module intégré de Node (node:sqlite, Node ≥ 22.13) : zéro
   dépendance, un seul fichier (data/roi.db par défaut, ROI_DATA_DIR pour le
   déplacer — sur Railway, monter un volume dessus).

   Une seule table porte toute la vie d'une personne sur le site :

     préinscription (etat = 'preinscrit', pas de mot de passe)
       → dossier (etat = 'demande' → 'justificatif' → 'valide' → 'paye')

   La référence (E01-001001) est attribuée à la préinscription et ne change
   plus : c'est elle, avec l'e-mail, que l'app relit pour son onboarding.
   ========================================================================== */
'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { DatabaseSync } = require('node:sqlite');

const SCHEMA = `
CREATE TABLE IF NOT EXISTS meta (cle TEXT PRIMARY KEY, valeur TEXT NOT NULL);

CREATE TABLE IF NOT EXISTS dossiers (
  id            TEXT PRIMARY KEY,
  reference     TEXT NOT NULL UNIQUE,
  email         TEXT NOT NULL UNIQUE,
  mdp           TEXT,                              -- NULL tant que ce n'est qu'une préinscription
  prenom        TEXT NOT NULL DEFAULT '',
  nom           TEXT NOT NULL DEFAULT '',
  fonction      TEXT NOT NULL DEFAULT '',
  entreprise    TEXT NOT NULL DEFAULT '',
  profil        TEXT NOT NULL DEFAULT 'autre',
  voie          TEXT,                              -- justificatif choisi, à la création du compte
  siren         TEXT NOT NULL DEFAULT '',
  objectif      TEXT NOT NULL DEFAULT 'pairs',
  distance      TEXT NOT NULL DEFAULT '10',
  sas           TEXT,                              -- fixé par le temps visé, à la création du compte
  formule       TEXT NOT NULL DEFAULT 'dossard',
  vague_code    TEXT NOT NULL,
  vague_nom     TEXT NOT NULL,
  vague_prix    INTEGER NOT NULL,
  etat          TEXT NOT NULL DEFAULT 'preinscrit', -- preinscrit → demande → justificatif → valide → paye
  jeton         TEXT NOT NULL UNIQUE,              -- jeton d'onboarding : lien personnel vers l'app
  source        TEXT NOT NULL DEFAULT '',          -- d'où vient la préinscription (utm_source)
  consenti_le   TEXT NOT NULL,
  preinscrit_le TEXT,
  inscrit_le    TEXT,                              -- création du compte (mot de passe)
  app_le        TEXT,                              -- premier onboarding terminé dans l'app
  cree          TEXT NOT NULL,
  maj           TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS dossiers_etat ON dossiers (etat);

CREATE TABLE IF NOT EXISTS sessions (
  jeton      TEXT PRIMARY KEY,                     -- SHA-256 du cookie, jamais le cookie lui-même
  dossier_id TEXT NOT NULL REFERENCES dossiers (id) ON DELETE CASCADE,
  exp        INTEGER NOT NULL
);
`;

/* Les colonnes qu'on a le droit d'écrire depuis le serveur. */
const COLONNES = ['mdp', 'prenom', 'nom', 'fonction', 'entreprise', 'profil', 'voie', 'siren', 'objectif',
  'distance', 'sas', 'formule', 'etat', 'inscrit_le', 'app_le', 'maj'];

function empreinte(jeton) { return crypto.createHash('sha256').update(String(jeton)).digest('hex'); }

/* Une ligne de la table → l'objet que manipule le serveur. */
function versDossier(l) {
  if (!l) { return null; }
  const d = Object.assign({}, l);
  d.vague = { code: l.vague_code, nom: l.vague_nom, prix: l.vague_prix };
  delete d.vague_code; delete d.vague_nom; delete d.vague_prix;
  return d;
}

function ouvre(dossier) {
  fs.mkdirSync(dossier, { recursive: true });
  const fichier = path.join(dossier, 'roi.db');
  const db = new DatabaseSync(fichier);
  db.exec('PRAGMA journal_mode = WAL; PRAGMA synchronous = NORMAL; PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;');
  db.exec(SCHEMA);

  const q = {
    meta: db.prepare('SELECT valeur FROM meta WHERE cle = ?'),
    poseMeta: db.prepare('INSERT INTO meta (cle, valeur) VALUES (?, ?) ON CONFLICT (cle) DO UPDATE SET valeur = excluded.valeur'),
    parId: db.prepare('SELECT * FROM dossiers WHERE id = ?'),
    parEmail: db.prepare('SELECT * FROM dossiers WHERE email = ?'),
    parJeton: db.prepare('SELECT * FROM dossiers WHERE jeton = ?'),
    parReference: db.prepare('SELECT * FROM dossiers WHERE reference = ? AND email = ?'),
    insere: db.prepare(`INSERT INTO dossiers (id, reference, email, mdp, prenom, nom, fonction, entreprise, profil, voie, siren,
      objectif, distance, sas, formule, vague_code, vague_nom, vague_prix, etat, jeton, source, consenti_le, preinscrit_le,
      inscrit_le, app_le, cree, maj) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`),
    liste: db.prepare('SELECT * FROM dossiers ORDER BY cree'),
    listeEtat: db.prepare('SELECT * FROM dossiers WHERE etat = ? ORDER BY cree'),
    comptes: db.prepare('SELECT etat, COUNT(*) AS n FROM dossiers GROUP BY etat'),
    session: db.prepare('SELECT dossier_id, exp FROM sessions WHERE jeton = ?'),
    poseSession: db.prepare('INSERT INTO sessions (jeton, dossier_id, exp) VALUES (?, ?, ?)'),
    oteSession: db.prepare('DELETE FROM sessions WHERE jeton = ?'),
    purge: db.prepare('DELETE FROM sessions WHERE exp < ?')
  };

  function transaction(fn) {
    db.exec('BEGIN IMMEDIATE');
    try { const r = fn(); db.exec('COMMIT'); return r; }
    catch (e) { db.exec('ROLLBACK'); throw e; }
  }

  function suivante() {
    const l = q.meta.get('suite');
    const n = l ? Number(l.valeur) : 1001;
    q.poseMeta.run('suite', String(n + 1));
    return n;
  }

  function insere(d) {
    const v = d.vague || { code: 'regulier', nom: 'Régulier', prix: 400 };
    q.insere.run(d.id, d.reference, d.email, d.mdp || null, d.prenom, d.nom, d.fonction, d.entreprise, d.profil,
      d.voie || null, d.siren || '', d.objectif, d.distance, d.sas || null, d.formule, v.code, v.nom,
      v.prix, d.etat, d.jeton, d.source || '', d.consenti_le, d.preinscrit_le || null, d.inscrit_le || null,
      d.app_le || null, d.cree, d.maj);
  }

  const api = {
    fichier: fichier,

    parId: function (id) { return versDossier(q.parId.get(id)); },
    parEmail: function (email) { return versDossier(q.parEmail.get(email)); },
    parJeton: function (jeton) { return versDossier(q.parJeton.get(jeton)); },
    parReference: function (reference, email) { return versDossier(q.parReference.get(reference, email)); },

    /* Crée une ligne : attribue l'id, la référence et le jeton d'onboarding. */
    cree: function (champs) {
      return transaction(function () {
        const now = new Date().toISOString();
        const d = Object.assign({ etat: 'preinscrit', formule: 'dossard', cree: now, maj: now, consenti_le: now }, champs);
        d.id = crypto.randomUUID();
        d.reference = 'E01-' + String(suivante()).padStart(6, '0');
        d.jeton = crypto.randomBytes(24).toString('base64url');
        insere(d);
        return api.parId(d.id);
      });
    },

    /* Met à jour les colonnes autorisées, et rien d'autre. */
    maj: function (id, champs) {
      const cles = Object.keys(champs).filter(function (k) { return COLONNES.indexOf(k) >= 0; });
      if (!cles.length) { return api.parId(id); }
      const valeurs = cles.map(function (k) { return champs[k] == null ? null : champs[k]; });
      db.prepare('UPDATE dossiers SET ' + cles.map(function (k) { return k + ' = ?'; }).join(', ') + ' WHERE id = ?')
        .run(...valeurs, id);
      return api.parId(id);
    },

    liste: function (etat) { return (etat ? q.listeEtat.all(etat) : q.liste.all()).map(versDossier); },
    comptes: function () {
      const o = {};
      q.comptes.all().forEach(function (l) { o[l.etat] = l.n; });
      return o;
    },

    /* Sessions : la base ne garde que l'empreinte du cookie. */
    poseSession: function (jeton, id, exp) {
      q.purge.run(Date.now());
      q.poseSession.run(empreinte(jeton), id, exp);
    },
    session: function (jeton) {
      const s = q.session.get(empreinte(jeton));
      return s && s.exp >= Date.now() ? api.parId(s.dossier_id) : null;
    },
    oteSession: function (jeton) { q.oteSession.run(empreinte(jeton)); },

    ferme: function () { db.close(); }
  };

  /* Reprise de l'ancien stockage (data/comptes.json) : importé une seule fois,
     puis renommé pour ne plus être relu. Les comptes gardent leur référence,
     leur mot de passe et leurs sessions. */
  const ancien = path.join(dossier, 'comptes.json');
  if (fs.existsSync(ancien) && !q.meta.get('reprise')) {
    let base = null;
    try { base = JSON.parse(fs.readFileSync(ancien, 'utf8')); } catch (e) { /* fichier illisible : on n'importe rien */ }
    if (base) {
      transaction(function () {
        (base.comptes || []).forEach(function (c) {
          if (!c || !c.email || q.parEmail.get(c.email)) { return; }
          const now = new Date().toISOString();
          insere(Object.assign({
            prenom: '', nom: '', fonction: '', entreprise: '', profil: 'autre', objectif: 'pairs', distance: '10',
            formule: 'dossard', etat: 'demande', vague: { code: 'regulier', nom: 'Régulier', prix: 400 }
          }, c, {
            jeton: crypto.randomBytes(24).toString('base64url'),
            consenti_le: c.cree || now, inscrit_le: c.cree || now, cree: c.cree || now, maj: c.maj || now
          }));
        });
        Object.keys(base.sessions || {}).forEach(function (jeton) {
          const s = base.sessions[jeton];
          if (s && s.exp > Date.now() && q.parId.get(s.id)) { q.poseSession.run(empreinte(jeton), s.id, s.exp); }
        });
        const l = q.meta.get('suite');
        q.poseMeta.run('suite', String(Math.max(Number(base.suite) || 1001, l ? Number(l.valeur) : 1001)));
        q.poseMeta.run('reprise', new Date().toISOString());
      });
      try { fs.renameSync(ancien, ancien + '.repris'); } catch (e) { /* lecture seule : la marque « reprise » suffit */ }
    }
  }

  return api;
}

module.exports = { ouvre: ouvre };
