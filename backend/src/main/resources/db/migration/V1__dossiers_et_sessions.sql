-- R.O.I — le schéma.
-- Une seule table porte toute la vie d'une personne sur le site :
--   préinscription (etat = 'preinscrit', pas de mot de passe)
--     → dossier (etat = 'demande' → 'justificatif' → 'valide' → 'paye')
-- La référence (E01-001001) est attribuée à la préinscription et ne change
-- plus : c'est elle, avec l'e-mail, que l'app relit.

CREATE SEQUENCE dossier_numero START WITH 1001;

CREATE TABLE dossiers (
    id            UUID        PRIMARY KEY,
    reference     TEXT        NOT NULL UNIQUE,
    email         TEXT        NOT NULL UNIQUE,
    mdp           TEXT,                                   -- NULL tant que ce n'est qu'une préinscription
    prenom        TEXT        NOT NULL DEFAULT '',
    nom           TEXT        NOT NULL DEFAULT '',
    fonction      TEXT        NOT NULL DEFAULT '',
    entreprise    TEXT        NOT NULL DEFAULT '',
    profil        TEXT        NOT NULL DEFAULT 'autre',
    voie          TEXT,                                   -- justificatif choisi, à la création du compte
    siren         TEXT        NOT NULL DEFAULT '',
    objectif      TEXT        NOT NULL DEFAULT 'pairs',
    distance      TEXT        NOT NULL DEFAULT '10'       CHECK (distance IN ('5', '10', '21')),
    sas           TEXT,                                   -- fixé par le temps visé, à la création du compte
    formule       TEXT        NOT NULL DEFAULT 'dossard'  CHECK (formule IN ('dossard', 'premium', 'cercle')),
    vague_code    TEXT        NOT NULL,
    vague_nom     TEXT        NOT NULL,
    vague_prix    INTEGER     NOT NULL,
    etat          TEXT        NOT NULL DEFAULT 'preinscrit'
                              CHECK (etat IN ('preinscrit', 'demande', 'justificatif', 'valide', 'paye')),
    jeton         TEXT        NOT NULL UNIQUE,            -- jeton d'onboarding : le lien personnel vers l'app
    source        TEXT        NOT NULL DEFAULT '',        -- d'où vient la préinscription (utm_source)
    consenti_le   TIMESTAMPTZ NOT NULL,
    preinscrit_le TIMESTAMPTZ,
    inscrit_le    TIMESTAMPTZ,                            -- création du compte (mot de passe)
    app_le        TIMESTAMPTZ,                            -- premier onboarding terminé dans l'app
    cree          TIMESTAMPTZ NOT NULL,
    maj           TIMESTAMPTZ NOT NULL
);
CREATE INDEX dossiers_etat ON dossiers (etat);

CREATE TABLE sessions (
    jeton      TEXT        PRIMARY KEY,                   -- SHA-256 du cookie, jamais le cookie lui-même
    dossier_id UUID        NOT NULL REFERENCES dossiers (id) ON DELETE CASCADE,
    expire_le  TIMESTAMPTZ NOT NULL
);
CREATE INDEX sessions_expire_le ON sessions (expire_le);
