# R.O.I — le site et son backend

## Livrer

- **Pousse directement sur `main`**, sans demander. Une fois le travail vérifié, fusionne-le dans `main` et pousse ; ne termine pas par « veux-tu que je fusionne ? ». Pas de pull request, sauf demande.
- Avant de pousser : `cd backend && ./gradlew test` doit passer (PostgreSQL est lancé par le hook de session), et toute page modifiée doit avoir été ouverte dans un navigateur.
- `main` est déployé sur Railway : une migration Flyway (`backend/src/main/resources/db/migration`) ne se modifie plus une fois poussée, on en ajoute une nouvelle.
- Si `main` a avancé entre-temps, fusionne-le d'abord ; jamais de push forcé sur `main`.
- Demande quand même avant ce qui ne se rattrape pas : supprimer des données ou une table, toucher aux secrets.

## Repères

- Réponds en français, au tutoiement. Les textes du site sont au vouvoiement (voir « Le registre » dans `README.md`).
- L'app est dans le dépôt `roi` : une fonction qui touche les deux se livre dans les deux.
- Les tests sont des tests d'intégration contre un vrai PostgreSQL (`roi_test`) ; un service extérieur se simule par un faux serveur HTTP, comme dans `StravaTest`.
