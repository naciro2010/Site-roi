-- Le dossier complet et la billetterie des dossards.
--
--   1. Le dossier porte ce qu'une course et une facture demandent : coordonnées,
--      date de naissance, contact d'urgence, justificatif médical, facturation.
--   2. Les pièces justificatives sont déposées ici (plus par e-mail), instruites
--      une par une, puis supprimées quand le dossard est émis.
--   3. Chaque dossier a son journal : qui a fait quoi, et quand.
--   4. La billetterie : un règlement encaissé émet un billet, qui porte le numéro
--      de dossard. Un numéro n'est jamais réattribué ; un dossier n'a jamais deux
--      billets en cours ; un billet ne se retire qu'une fois.

-- ------------------------------------------------------------ 0. Les règlements simulés

-- La table `paiements` de V5 ne portait que des règlements simulés (aucun
-- encaissement). Elle prend son vrai nom et laisse `paiements` aux règlements
-- encaissés de la billetterie, créée plus bas.
ALTER TABLE paiements RENAME TO paiements_simules;
ALTER INDEX paiements_pkey RENAME TO paiements_simules_pkey;
ALTER INDEX paiements_dossier_id_key RENAME TO paiements_simules_dossier_id_key;
ALTER INDEX paiements_reference_key RENAME TO paiements_simules_reference_key;
ALTER TABLE paiements_simules RENAME CONSTRAINT paiements_dossier_id_fkey TO paiements_simules_dossier_id_fkey;
ALTER SEQUENCE paiements_id_seq RENAME TO paiements_simules_id_seq;

-- Un règlement simulé marquait le dossier « paye ». Désormais « paye » veut dire
-- qu'un billet a été émis : ces dossiers reprennent l'état qu'ils avaient avant.
UPDATE dossiers d SET etat = p.etat_avant
  FROM paiements_simules p
 WHERE p.dossier_id = d.id AND d.etat = 'paye';

-- ------------------------------------------------------------ 1. Le dossier

ALTER TABLE dossiers
    ADD COLUMN telephone     TEXT NOT NULL DEFAULT '',
    ADD COLUMN naissance     DATE,
    ADD COLUMN genre         TEXT NOT NULL DEFAULT '' CHECK (genre IN ('', 'f', 'h', 'x')),  -- catégorie de classement
    ADD COLUMN nationalite   TEXT NOT NULL DEFAULT '',
    ADD COLUMN adresse       TEXT NOT NULL DEFAULT '',
    ADD COLUMN code_postal   TEXT NOT NULL DEFAULT '',
    ADD COLUMN ville         TEXT NOT NULL DEFAULT '',
    ADD COLUMN pays          TEXT NOT NULL DEFAULT '',
    ADD COLUMN secteur       TEXT NOT NULL DEFAULT '',
    ADD COLUMN linkedin      TEXT NOT NULL DEFAULT '',
    ADD COLUMN regime        TEXT NOT NULL DEFAULT '',                                       -- pour le déjeuner
    ADD COLUMN urgence_nom   TEXT NOT NULL DEFAULT '',
    ADD COLUMN urgence_tel   TEXT NOT NULL DEFAULT '',
    ADD COLUMN sante_type    TEXT NOT NULL DEFAULT '' CHECK (sante_type IN ('', 'pps', 'licence')),
    ADD COLUMN sante_numero  TEXT NOT NULL DEFAULT '',
    ADD COLUMN fact_nom      TEXT NOT NULL DEFAULT '',
    ADD COLUMN fact_adresse  TEXT NOT NULL DEFAULT '',
    ADD COLUMN fact_tva      TEXT NOT NULL DEFAULT '',
    ADD COLUMN decision_motif TEXT NOT NULL DEFAULT '',   -- ce que l'organisation a répondu (complément demandé, refus)
    ADD COLUMN valide_le     TIMESTAMPTZ;

-- Un dossier peut ne pas être retenu.
ALTER TABLE dossiers DROP CONSTRAINT dossiers_etat_check;
ALTER TABLE dossiers ADD CONSTRAINT dossiers_etat_check
    CHECK (etat IN ('preinscrit', 'demande', 'justificatif', 'valide', 'paye', 'refuse'));

-- ------------------------------------------------------------ 2. Les pièces

CREATE TABLE pieces (
    id          UUID        PRIMARY KEY,
    dossier_id  UUID        NOT NULL REFERENCES dossiers (id) ON DELETE CASCADE,
    type        TEXT        NOT NULL CHECK (type IN ('kbis', 'sirene', 'attestation', 'autre')),
    nom         TEXT        NOT NULL,
    mime        TEXT        NOT NULL CHECK (mime IN ('application/pdf', 'image/jpeg', 'image/png')),
    taille      INTEGER     NOT NULL,
    sha256      TEXT        NOT NULL,
    contenu     BYTEA,                                    -- NULL une fois la pièce supprimée (dossard émis)
    etat        TEXT        NOT NULL DEFAULT 'recue' CHECK (etat IN ('recue', 'acceptee', 'refusee')),
    motif       TEXT        NOT NULL DEFAULT '',
    deposee_le  TIMESTAMPTZ NOT NULL,
    traitee_le  TIMESTAMPTZ,
    purgee_le   TIMESTAMPTZ
);
CREATE INDEX pieces_dossier_id ON pieces (dossier_id);

-- ------------------------------------------------------------ 3. Le journal

CREATE TABLE evenements (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    dossier_id  UUID        NOT NULL REFERENCES dossiers (id) ON DELETE CASCADE,
    type        TEXT        NOT NULL,
    detail      TEXT        NOT NULL DEFAULT '',
    acteur      TEXT        NOT NULL,                     -- titulaire, organisation, controle
    cree        TIMESTAMPTZ NOT NULL
);
CREATE INDEX evenements_dossier_id ON evenements (dossier_id, id);

-- ------------------------------------------------------------ 4. La billetterie

-- Le premier chiffre du dossard dit la distance : 1xxxx pour le 10 km, 5xxxx pour le 5 km.
CREATE SEQUENCE dossard_10 START WITH 10001 MAXVALUE 49999 NO CYCLE;
CREATE SEQUENCE dossard_5  START WITH 50001 MAXVALUE 89999 NO CYCLE;

-- Un règlement. `cle` est la référence de l'opération (virement, transaction) :
-- elle est unique, donc un même règlement enregistré deux fois n'émet qu'un billet.
-- La ligne survit à la suppression du compte : c'est une pièce comptable.
CREATE TABLE paiements (
    id            UUID        PRIMARY KEY,
    dossier_id    UUID        REFERENCES dossiers (id) ON DELETE SET NULL,
    reference     TEXT        NOT NULL,                   -- la référence du dossier, gardée
    montant       INTEGER     NOT NULL CHECK (montant >= 0),   -- en centimes
    moyen         TEXT        NOT NULL CHECK (moyen IN ('carte', 'virement', 'cheque', 'offert', 'cession')),
    cle           TEXT        NOT NULL UNIQUE,
    note          TEXT        NOT NULL DEFAULT '',
    etat          TEXT        NOT NULL DEFAULT 'encaisse' CHECK (etat IN ('encaisse', 'rembourse')),
    encaisse_le   TIMESTAMPTZ NOT NULL,
    rembourse_le  TIMESTAMPTZ
);
CREATE INDEX paiements_dossier_id ON paiements (dossier_id);

-- Un billet : le droit à un dossard. Le code imprimé dans le QR se recalcule à
-- partir du numéro et de `alea` avec le secret du serveur : rien de ce qui est
-- en base ne suffit à fabriquer un billet.
CREATE TABLE billets (
    id            UUID        PRIMARY KEY,
    dossier_id    UUID        REFERENCES dossiers (id) ON DELETE SET NULL,
    reference     TEXT        NOT NULL,
    paiement_id   UUID        NOT NULL REFERENCES paiements (id),
    numero        INTEGER     NOT NULL UNIQUE,            -- le numéro de dossard, jamais réattribué
    distance      TEXT        NOT NULL CHECK (distance IN ('5', '10')),
    alea          TEXT        NOT NULL,                   -- change quand le code est renouvelé : l'ancien QR ne vaut plus rien
    etat          TEXT        NOT NULL DEFAULT 'emis' CHECK (etat IN ('emis', 'retire', 'annule', 'remplace', 'cede')),
    prenom        TEXT        NOT NULL,                   -- le titulaire au jour de l'émission
    nom           TEXT        NOT NULL,
    emis_le       TIMESTAMPTZ NOT NULL,
    retire_le     TIMESTAMPTZ,
    retire_poste  TEXT        NOT NULL DEFAULT '',
    clos_le       TIMESTAMPTZ,                            -- annulé, remplacé ou cédé
    motif         TEXT        NOT NULL DEFAULT '',
    remplace_par  UUID        REFERENCES billets (id)
);
-- Jamais deux billets en cours pour un même dossier, quoi qu'il arrive dans le code.
CREATE UNIQUE INDEX billets_un_en_cours ON billets (dossier_id) WHERE etat IN ('emis', 'retire');
CREATE INDEX billets_etat ON billets (etat);

-- La cession : le titulaire désigne la personne qui le remplace, par son adresse.
-- Elle n'aboutit que si cette personne a un dossier validé, et l'accepte.
CREATE TABLE cessions (
    id          UUID        PRIMARY KEY,
    billet_id   UUID        NOT NULL REFERENCES billets (id),
    cedant_id   UUID        REFERENCES dossiers (id) ON DELETE SET NULL,
    email       TEXT        NOT NULL,                     -- l'adresse de la personne qui reprend le dossard
    etat        TEXT        NOT NULL DEFAULT 'proposee' CHECK (etat IN ('proposee', 'acceptee', 'annulee')),
    cree        TIMESTAMPTZ NOT NULL,
    expire_le   TIMESTAMPTZ NOT NULL,
    close_le    TIMESTAMPTZ
);
CREATE UNIQUE INDEX cessions_une_ouverte ON cessions (billet_id) WHERE etat = 'proposee';
CREATE INDEX cessions_email ON cessions (email) WHERE etat = 'proposee';

-- Chaque lecture d'un billet au retrait des dossards, réussie ou non.
CREATE TABLE controles (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    billet_id   UUID        REFERENCES billets (id),
    numero      INTEGER,
    resultat    TEXT        NOT NULL,
    poste       TEXT        NOT NULL DEFAULT '',
    manuel      BOOLEAN     NOT NULL DEFAULT FALSE,       -- saisi au numéro, sans QR
    cree        TIMESTAMPTZ NOT NULL
);
CREATE INDEX controles_billet_id ON controles (billet_id);

-- Les réglages que le serveur se donne lui-même (le secret des billets, s'il n'est pas fourni).
CREATE TABLE reglages (
    cle     TEXT PRIMARY KEY,
    valeur  TEXT NOT NULL
);
