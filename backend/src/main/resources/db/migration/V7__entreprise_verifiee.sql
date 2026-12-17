-- L'entreprise est cherchée dans le répertoire public des entreprises
-- (recherche-entreprises.api.gouv.fr) dès la préinscription. Quand le SIREN du
-- dossier y figure, la date de la vérification est gardée, avec ce que le
-- répertoire en dit : l'instruction du dossier part de là.
ALTER TABLE dossiers
    ADD COLUMN siren_verifie_le   TIMESTAMPTZ,
    ADD COLUMN entreprise_officiel TEXT NOT NULL DEFAULT '';   -- dénomination, ville, activité, état : tels que publiés
