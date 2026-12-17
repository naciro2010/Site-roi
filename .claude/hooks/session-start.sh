#!/bin/bash
# Prépare une session Claude Code dans le cloud pour le backend (backend/) :
# PostgreSQL lancé avec les bases que les tests attendent, et les dépendances
# Gradle téléchargées, pour que `./gradlew test` marche dès le premier message.
set -euo pipefail

if [ "${CLAUDE_CODE_REMOTE:-}" != "true" ]; then
  exit 0
fi

cd "${CLAUDE_PROJECT_DIR:-.}"

# ---- PostgreSQL : installé s'il manque, lancé à chaque session (un service ne survit pas au conteneur)
if ! command -v psql >/dev/null; then
  apt-get update
  DEBIAN_FRONTEND=noninteractive apt-get install -y postgresql
fi
service postgresql start >/dev/null
for _ in $(seq 1 30); do
  if su postgres -c "pg_isready -q"; then break; fi
  sleep 1
done
# Le rôle et les bases de application.yml (roi) et des tests (roi_test). Sans effet s'ils existent.
su postgres -c "psql -v ON_ERROR_STOP=1 -qtA" <<'SQL'
DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'roi') THEN
    CREATE ROLE roi LOGIN PASSWORD 'roi';
  END IF;
END $$;
SELECT 'CREATE DATABASE roi OWNER roi' WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'roi') \gexec
SELECT 'CREATE DATABASE roi_test OWNER roi' WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'roi_test') \gexec
SQL

# ---- Gradle : les dépendances et la compilation, seulement si ce qui les décide a changé.
# Les empreintes vivent dans le cache de Gradle : elles disparaissent avec lui.
hashes="${GRADLE_USER_HOME:-$HOME/.gradle}/.session-start-site-roi.sha256"
if ! sha256sum --check --status "$hashes" 2>/dev/null; then
  rm -f "$hashes"
  (cd backend && ./gradlew testClasses --console=plain -q)
  mkdir -p "$(dirname "$hashes")"
  sha256sum "$PWD/.claude/hooks/session-start.sh" "$PWD/backend/build.gradle.kts" "$PWD/backend/settings.gradle.kts" \
    "$PWD/backend/gradle/wrapper/gradle-wrapper.properties" > "$hashes" || rm -f "$hashes"
fi
