package fr.runoninvest.site

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import java.net.URI
import java.net.URLDecoder
import java.time.Clock

/* R.O.I — RUN ON INVESTMENT · le backend.
   Sert le site statique (embarqué dans le jar) et l'API : la préinscription,
   le compte, le pont vers l'app, l'export d'administration. Les données sont
   dans PostgreSQL, le schéma est tenu par Flyway. */
@SpringBootApplication
@ConfigurationPropertiesScan
class SiteApplication {
    /* L'horloge est un bean : les tests peuvent la remplacer pour changer de vague. */
    @Bean
    fun horloge(): Clock = Clock.systemUTC()
}

@ConfigurationProperties("roi")
data class Proprietes(
    /** Jeton de l'export d'administration. Vide : l'export répond 404. */
    val adminToken: String = "",
    /** Adresse de l'app R.O.I, pour écrire les liens d'onboarding. */
    val appUrl: String = "https://roi-mvp.up.railway.app",
    /** Adresse du service qui sert l'app web, relayée sous /app. Vide : /app répond 503. */
    val appOrigine: String = "",
    /** Chemin d'un ancien `comptes.json` (serveur Node) à reprendre au démarrage. */
    val repriseJson: String = "",
    /** Le secret qui scelle les codes des billets. Vide : le serveur en tire un et le garde en base. */
    val billetSecret: String = "",
    /** Jeton des postes de retrait des dossards : il ne donne accès qu'au contrôle des billets. Vide : seul le jeton d'administration contrôle. */
    val controleToken: String = "",
    /** Le nombre de dossards de l'édition. 0 : pas de limite. */
    val jauge: Int = 10_000,
    /** L'API publique de recherche d'entreprises. Vide : pas de recherche, la saisie reste libre. */
    val entreprisesUrl: String = "https://recherche-entreprises.api.gouv.fr",
)

fun main(args: Array<String>) {
    baseDepuisDatabaseUrl(System.getenv("DATABASE_URL"))
    runApplication<SiteApplication>(*args)
}

/* Railway (comme Heroku ou Render) donne la base sous la forme
   postgresql://utilisateur:motdepasse@hote:port/base. Si DATABASE_URL est là,
   elle l'emporte sur les variables PG* de application.yml. */
fun baseDepuisDatabaseUrl(url: String?) {
    if (url == null || !(url.startsWith("postgres://") || url.startsWith("postgresql://"))) return
    val u = URI(url)
    val (utilisateur, motDePasse) = (u.rawUserInfo ?: "").split(":", limit = 2).map { URLDecoder.decode(it, Charsets.UTF_8) }.let { it.first() to it.getOrElse(1) { "" } }
    System.setProperty("spring.datasource.url", "jdbc:postgresql://${u.host}:${if (u.port > 0) u.port else 5432}${u.rawPath}${u.rawQuery?.let { "?$it" } ?: ""}")
    System.setProperty("spring.datasource.username", utilisateur)
    System.setProperty("spring.datasource.password", motDePasse)
}
