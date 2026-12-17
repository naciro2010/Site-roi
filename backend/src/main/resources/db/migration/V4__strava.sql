-- Le lien d'un membre avec Strava : ses jetons, pour relire ses sorties.
-- Une ligne par membre, qui tombe avec son dossier. Aucune sortie n'est
-- gardée ici : elles sont relues chez Strava à la demande.

CREATE TABLE strava (
    dossier_id    UUID        PRIMARY KEY REFERENCES dossiers (id) ON DELETE CASCADE,
    athlete       BIGINT      NOT NULL,                 -- l'identifiant du membre chez Strava
    acces         TEXT        NOT NULL,                 -- jeton d'accès (six heures)
    rafraichi     TEXT        NOT NULL,                 -- jeton de rafraîchissement
    expire        TIMESTAMPTZ NOT NULL,                 -- fin de validité du jeton d'accès
    cree          TIMESTAMPTZ NOT NULL
);
