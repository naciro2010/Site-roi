# R.O.I — le site et son backend, en une image.
# Étape 1 : Gradle compile le backend et embarque le site statique dans le jar.
FROM eclipse-temurin:21-jdk AS construction
WORKDIR /src
COPY . .
RUN cd backend && ./gradlew bootJar --no-daemon

# Étape 2 : un JRE, le jar, un utilisateur sans droits.
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --no-create-home roi
COPY --from=construction /src/backend/build/libs/roi-site.jar roi-site.jar
USER roi
EXPOSE 3000
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "roi-site.jar"]
