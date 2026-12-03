-- L'app partage cette base : on y entre par la préinscription du site ou par
-- l'invitation d'un membre. Chaque dossier porte son code d'invitation ;
-- un dossier créé avec le code d'un autre garde son parrain.

ALTER TABLE dossiers ADD COLUMN code_invitation TEXT;
UPDATE dossiers SET code_invitation = upper(substr(md5(id::text || clock_timestamp()::text || random()::text), 1, 8));
ALTER TABLE dossiers ALTER COLUMN code_invitation SET NOT NULL;
ALTER TABLE dossiers ADD CONSTRAINT dossiers_code_invitation_key UNIQUE (code_invitation);

ALTER TABLE dossiers ADD COLUMN parrain_id UUID REFERENCES dossiers (id) ON DELETE SET NULL;
CREATE INDEX dossiers_parrain_id ON dossiers (parrain_id);

-- Le profil que l'on complète dans l'app : quelques lignes de présentation.
ALTER TABLE dossiers ADD COLUMN bio TEXT NOT NULL DEFAULT '';
