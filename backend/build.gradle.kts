plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.spring") version "2.5.0"
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "fr.runoninvest"
version = "2.0.0"

java {
    toolchain { languageVersion = JavaLanguageVersion.of(21) }
}

kotlin {
    compilerOptions { freeCompilerArgs.addAll("-Xjsr305=strict") }
}

repositories { mavenCentral() }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("tools.jackson.module:jackson-module-kotlin")
    // scrypt : le format des mots de passe de l'ancien serveur Node, gardé tel quel.
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    // Les jetons d'accès de Keycloak (JWT) : signature, émetteur, audience, échéance.
    implementation("com.nimbusds:nimbus-jose-jwt:10.11")
    // Le QR des billets, rendu en SVG par le serveur.
    implementation("com.google.zxing:core:3.5.3")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

/* Le site statique vit à la racine du dépôt. Il est embarqué dans le jar,
   sous static/, par liste blanche : rien d'autre que ces fichiers n'est servi. */
val site = listOf(
    "index.html", "assets/**", "fonts/**", "connexion/**", "espace/**", "inscription/**", "pour-qui/**", "admin/**", "controle/**",
    "cv/**", "v2/**", "favicon.svg", "favicon-32.png", "apple-touch-icon.png", "icon-512.png", "og.png",
    "robots.txt", "sitemap.xml", "site.webmanifest",
)
tasks.processResources {
    from(rootProject.projectDir.parentFile) {
        include(site)
        into("static")
    }
}

tasks.bootJar { archiveFileName = "roi-site.jar" }
tasks.jar { enabled = false }

tasks.withType<Test> {
    useJUnitPlatform()
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = false }
}
