-- Les signalements envoyés depuis l'app (exigence des stores : tout contenu
-- d'un membre peut être signalé, et quelqu'un le lit). Le signalement survit à
-- la suppression du compte de celui qui l'a envoyé.

CREATE TABLE signalements (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    dossier_id    UUID        REFERENCES dossiers (id) ON DELETE SET NULL,  -- qui signale
    reference     TEXT        NOT NULL DEFAULT '',                          -- sa référence, gardée même après suppression
    cible         TEXT        NOT NULL,                                     -- le membre ou le contenu signalé
    motif         TEXT        NOT NULL,
    detail        TEXT        NOT NULL DEFAULT '',
    traite_le     TIMESTAMPTZ,                                              -- rempli quand la modération a agi
    cree          TIMESTAMPTZ NOT NULL
);
CREATE INDEX signalements_cree ON signalements (cree);
