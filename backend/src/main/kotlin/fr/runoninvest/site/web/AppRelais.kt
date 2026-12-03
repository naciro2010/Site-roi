package fr.runoninvest.site.web

import fr.runoninvest.site.Proprietes
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/* L'app web vit sous /app, sur le même domaine que le site. Elle est construite
   et servie par son propre service (dépôt `roi`) ; le site lui relaie ce qui
   arrive sous /app/ : /app/assets/x.js → ROI_APP_ORIGINE/assets/x.js.
   Lecture seule (GET, HEAD), aucun cookie ni en-tête du visiteur n'est transmis.
   Tant que ROI_APP_ORIGINE n'est pas posée, /app répond 503. */
@Component
class AppRelais(proprietes: Proprietes) {
    private val origine = proprietes.appOrigine.trim().trimEnd('/')
    private val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    fun concerne(chemin: String) = chemin == "/app" || chemin.startsWith("/app/")

    fun relaie(requete: HttpServletRequest, reponse: HttpServletResponse) {
        val chemin = requete.requestURI
        val suite = requete.queryString?.let { "?$it" } ?: ""
        if (chemin == "/app") {
            // Les fichiers de l'app sont liés en relatif : il lui faut la barre finale.
            reponse.status = HttpServletResponse.SC_MOVED_PERMANENTLY
            reponse.setHeader(HttpHeaders.LOCATION, "/app/$suite")
            return
        }
        if (requete.method != "GET" && requete.method != "HEAD") return ferme(reponse, 405, "Méthode refusée.")
        val reste = chemin.removePrefix("/app")
        if (".." in reste || "//" in reste || '\\' in reste || !CHEMIN.matches(reste)) return ferme(reponse, 404, "Page introuvable.")
        if (origine.isEmpty()) return ferme(reponse, 503, "L’app n’est pas encore ouverte ici.")

        val amont = try {
            val demande = HttpRequest.newBuilder(URI.create(origine + reste + suite.take(2000).replace(" ", "%20")))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", requete.getHeader("Accept") ?: "*/*")
                .GET()
            requete.getHeader(HttpHeaders.IF_NONE_MATCH)?.let { demande.header(HttpHeaders.IF_NONE_MATCH, it) }
            client.send(demande.build(), HttpResponse.BodyHandlers.ofByteArray())
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            return ferme(reponse, 502, "L’app ne répond pas. Réessaie dans un instant.")
        }

        reponse.status = amont.statusCode()
        for (nom in TRANSMIS) amont.headers().firstValue(nom).ifPresent { reponse.setHeader(nom, it) }
        // Le HTML et le service worker se revalident ; les fichiers au nom haché se gardent un an.
        val dernier = reste.substringAfterLast('/')
        reponse.setHeader(
            HttpHeaders.CACHE_CONTROL,
            when {
                amont.statusCode() >= 400 -> "no-store"
                reste.startsWith("/assets/") || dernier.endsWith(".woff2") -> "public, max-age=31536000, immutable"
                '.' !in dernier || dernier.endsWith(".html") || dernier == "sw.js" || dernier.endsWith(".webmanifest") -> "no-cache"
                else -> "public, max-age=3600"
            },
        )
        if (requete.method == "GET" && amont.statusCode() != 304) {
            reponse.setContentLength(amont.body().size)
            reponse.outputStream.write(amont.body())
        }
    }

    private fun ferme(reponse: HttpServletResponse, statut: Int, message: String) {
        reponse.status = statut
        reponse.contentType = "text/plain;charset=UTF-8"
        reponse.setHeader(HttpHeaders.CACHE_CONTROL, "no-store")
        reponse.writer.write(message)
    }

    private companion object {
        val CHEMIN = Regex("/[A-Za-z0-9._~/-]*")
        val TRANSMIS = listOf(HttpHeaders.CONTENT_TYPE, HttpHeaders.ETAG, HttpHeaders.LAST_MODIFIED)
    }
}
