-- Les règlements. Pour l'instant un seul mode : « simulation », qui ne débite
-- rien (aucun prestataire de paiement n'est branché) mais confirme le dossard,
-- pour dérouler le parcours de bout en bout. Le mode est gardé sur chaque
-- ligne : un règlement simulé ne se confondra jamais avec un encaissement.
-- Aucune donnée de carte n'est reçue ni stockée.

CREATE TABLE paiements (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    dossier_id    UUID        NOT NULL UNIQUE REFERENCES dossiers (id) ON DELETE CASCADE,  -- un règlement par dossier
    reference     TEXT        NOT NULL UNIQUE,          -- le numéro du reçu, ex. SIM-7K2M9QXD
    mode          TEXT        NOT NULL,                 -- 'simulation'
    moyen         TEXT        NOT NULL,                 -- applepay · googlepay · paypal · carte
    montant       INTEGER     NOT NULL,                 -- en euros : le prix de la vague gardée
    etat_avant    TEXT        NOT NULL,                 -- l'état du dossier avant le règlement
    cree          TIMESTAMPTZ NOT NULL
);
