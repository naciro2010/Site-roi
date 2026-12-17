package fr.runoninvest.site.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.Resource
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.servlet.config.annotation.CorsRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/* Le CORS : seules les routes que l'app utilise s'ouvrent à une autre origine.
   Aucun cookie n'y entre en jeu (la session du site reste SameSite=Lax) : l'app
   s'identifie par son jeton d'accès (Authorization: Bearer) ou, sans connexion
   unique, par le jeton du membre — jamais par la session du site. */
@Configuration
class SiteConfig : WebMvcConfigurer {
    override fun addCorsMappings(registre: CorsRegistry) {
        registre.addMapping("/api/onboarding").allowedOrigins("*")
            .allowedMethods("GET", "HEAD", "POST", "OPTIONS").allowedHeaders("Content-Type", "Authorization").maxAge(86400)
        registre.addMapping("/api/dossier").allowedOrigins("*")
            .allowedMethods("GET", "HEAD", "OPTIONS").allowedHeaders("Content-Type").maxAge(86400)
        registre.addMapping("/api/invitation").allowedOrigins("*")
            .allowedMethods("GET", "HEAD", "OPTIONS").allowedHeaders("Content-Type").maxAge(86400)
        // L'app préinscrit sur invitation, et lit et écrit sous le jeton du membre.
        registre.addMapping("/api/preinscription").allowedOrigins("*")
            .allowedMethods("POST", "OPTIONS").allowedHeaders("Content-Type").maxAge(86400)
        registre.addMapping("/api/app/**").allowedOrigins("*")
            .allowedMethods("GET", "HEAD", "POST", "PATCH", "OPTIONS").allowedHeaders("Content-Type", "Authorization").maxAge(86400)
        // L'aide à la saisie de l'entreprise, aussi depuis l'app.
        registre.addMapping("/api/entreprises").allowedOrigins("*").allowedMethods("GET", "HEAD", "OPTIONS").maxAge(86400)
        // L'app relit le règlement d'un membre (lecture seule).
        registre.addMapping("/api/paiement").allowedOrigins("*").allowedMethods("GET", "HEAD", "OPTIONS").maxAge(86400)
        registre.addMapping("/api/sante").allowedOrigins("*").allowedMethods("GET", "HEAD", "OPTIONS").maxAge(86400)
    }
}

/* Le manifeste de l'application web : son type MIME n'est pas dans la table de Spring. */
@RestController
class Manifeste {
    @GetMapping("/site.webmanifest", produces = ["application/manifest+json"])
    fun manifeste(): Resource = ClassPathResource("static/site.webmanifest")
}

/* Le site statique est embarqué dans le jar sous static/ (voir build.gradle.kts).
   Ce filtre ajoute ce que Spring ne fait pas seul :
   - /pour-qui  → 301 /pour-qui/ (les liens relatifs des pages en dépendent) ;
   - /pour-qui/ → pour-qui/index.html ;
   - le cache : jamais pour l'API, à revalider pour le HTML, les feuilles de
     style et les scripts, un an pour les fontes et les affiches, une heure
     pour le reste ;
   - un corps d'API limité à 64 Ko (6 Mo pour le dépôt d'une pièce). */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class SiteFiltre(private val app: AppRelais) : OncePerRequestFilter() {

    override fun doFilterInternal(requete: HttpServletRequest, reponse: HttpServletResponse, chaine: FilterChain) {
        val chemin = requete.requestURI
        reponse.setHeader("X-Content-Type-Options", "nosniff")

        // L'app web, sous /app : relayée vers son service (voir AppRelais).
        if (app.concerne(chemin)) return app.relaie(requete, reponse)

        if (chemin.startsWith("/api/")) {
            reponse.setHeader(HttpHeaders.CACHE_CONTROL, "no-store")
            // Seul le dépôt d'une pièce justificative porte un fichier ; tout le reste est du JSON court.
            if (requete.contentLengthLong > (if (chemin == "/api/moi/pieces") PIECE_MAX else CORPS_MAX)) {
                reponse.status = HttpServletResponse.SC_BAD_REQUEST
                reponse.contentType = "application/json;charset=UTF-8"
                reponse.writer.write("{\"erreur\":\"Requête illisible.\"}")
                return
            }
            chaine.doFilter(requete, reponse)
            return
        }

        if (requete.method == "GET" || requete.method == "HEAD") {
            val dernier = chemin.substringAfterLast('/')
            if ('.' !in dernier && ".." !in chemin && '%' !in chemin) {
                val dossier = if (chemin.endsWith("/")) chemin else "$chemin/"
                if (ClassPathResource("static${dossier}index.html").exists()) {
                    if (!chemin.endsWith("/")) {
                        reponse.status = HttpServletResponse.SC_MOVED_PERMANENTLY
                        reponse.setHeader(HttpHeaders.LOCATION, dossier + (requete.queryString?.let { "?$it" } ?: ""))
                        return
                    }
                    reponse.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache")
                    requete.getRequestDispatcher("${dossier}index.html").forward(requete, reponse)
                    return
                }
            } else {
                reponse.setHeader(
                    HttpHeaders.CACHE_CONTROL,
                    when (dernier.substringAfterLast('.').lowercase()) {
                        // Feuilles et scripts changent avec les pages : toujours revalidés,
                        // sinon une page neuve tourne une heure avec un script périmé.
                        "html", "css", "js" -> "no-cache"
                        "woff2", "jpg" -> "public, max-age=31536000, immutable"
                        else -> "public, max-age=3600"
                    },
                )
            }
        }
        chaine.doFilter(requete, reponse)
    }

    private companion object {
        const val CORPS_MAX = 64 * 1024L
        const val PIECE_MAX = 6 * 1024 * 1024L
    }
}
