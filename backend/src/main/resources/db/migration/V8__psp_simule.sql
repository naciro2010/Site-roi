-- Le prestataire de paiement (PSP) simulé : chaque règlement garde le
-- prestataire qui l'a traité, et une ligne lisible du moyen utilisé
-- (« Visa •••• 4242 », « Apple Pay »). Jamais de numéro complet, de date
-- d'expiration ni de cryptogramme : seuls la marque et les 4 derniers chiffres.

ALTER TABLE paiements_simules ADD COLUMN psp    TEXT NOT NULL DEFAULT 'simule';
ALTER TABLE paiements_simules ADD COLUMN detail TEXT NOT NULL DEFAULT '';
