# R.O.I. · Run On Investment — Keycloak, prêt pour Railway.
#
# L'image officielle, construite en deux temps comme le recommande Keycloak :
# `kc.sh build` fige la configuration de construction (base PostgreSQL, sondes
# de santé), puis l'image finale démarre en mode optimisé. Le thème « roi » et
# la définition du royaume sont embarqués ; le royaume est importé au premier
# démarrage, puis laissé tel quel (un royaume existant n'est jamais écrasé).
ARG KEYCLOAK_VERSION=26.8

FROM quay.io/keycloak/keycloak:${KEYCLOAK_VERSION} AS construction
ENV KC_DB=postgres \
    KC_HEALTH_ENABLED=true
COPY themes/roi /opt/keycloak/themes/roi
RUN /opt/keycloak/bin/kc.sh build

FROM quay.io/keycloak/keycloak:${KEYCLOAK_VERSION}
COPY --from=construction /opt/keycloak/ /opt/keycloak/
COPY realm/roi-realm.json /opt/keycloak/data/import/roi-realm.json

# Derrière le proxy de Railway : TLS terminé en amont, en-têtes X-Forwarded-*.
ENV KC_DB=postgres \
    KC_HEALTH_ENABLED=true \
    KC_HTTP_ENABLED=true \
    KC_PROXY_HEADERS=xforwarded \
    KC_HTTP_PORT=8080

EXPOSE 8080
ENTRYPOINT ["/opt/keycloak/bin/kc.sh"]
CMD ["start", "--optimized", "--import-realm"]
