package fr.runoninvest.site.api

import fr.runoninvest.site.Proprietes
import fr.runoninvest.site.strava.Strava
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/* Strava, vu de l'app. Quatre routes au nom du membre, et le retour de Strava :

     GET  /api/app/strava                 proposé ? relié ?
     POST /api/app/strava/depart          l'adresse de la page d'accord de Strava
     GET  /api/strava/retour?code&state   retour de Strava, puis retour à l'app
     GET  /api/app/strava/sorties         ses courses des dix dernières semaines
     POST /api/app/strava/deconnexion     retire l'accord et oublie les jetons

   L'app ne reçoit jamais un jeton Strava : seulement des sorties (jour,
   distance, durée, à combien). */
@RestController
class StravaController(
    private val strava: Strava,
    private val membres: Membres,
    private val proprietes: Proprietes,
    @Value("\${roi.site-url:}") siteUrl: String,
) {
    private val journal = LoggerFactory.getLogger(javaClass)
    private val siteUrl = siteUrl.trim().trimEnd('/')

    @GetMapping("/api/app/strava")
    fun etat(@RequestParam(required = false) jeton: String?, requete: HttpServletRequest): Map<String, Any> {
        val d = membres.membre(jeton, requete)
        return mapOf("strava" to mapOf("disponible" to strava.actif, "connecte" to (strava.actif && strava.relie(d.id))))
    }

    @PostMapping("/api/app/strava/depart")
    fun depart(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        val d = membres.membre(corps?.jeton, requete)
        if (!strava.actif) throw ErreurApi(HttpStatus.SERVICE_UNAVAILABLE, "La connexion à Strava n'est pas encore ouverte.")
        return mapOf("url" to strava.pageAccord(d.id, base(requete) + RETOUR, retourPermis(corps?.retour, requete)))
    }

    @GetMapping(RETOUR)
    fun retour(
        @RequestParam(required = false) code: String?,
        @RequestParam(required = false) state: String?,
        @RequestParam(required = false) scope: String?,
        requete: HttpServletRequest, reponse: HttpServletResponse,
    ) {
        // Un état qui n'est pas le nôtre, ou trop vieux : retour à l'app, sans rien lier.
        val etat = strava.etat(state) ?: return redirige(reponse, suite(base(requete) + "/app/", "erreur"))
        // Refus chez Strava, ou accord sans la lecture des activités : rien à garder.
        if (code.isNullOrEmpty() || "activity:read" !in (scope ?: "")) return redirige(reponse, suite(etat.retour, "refus"))
        val issue = try {
            strava.relie(etat.dossier, code); "ok"
        } catch (e: Exception) {
            journal.warn("Strava : l'échange du code a échoué ({}).", e.message); "erreur"
        }
        redirige(reponse, suite(etat.retour, issue))
    }

    @GetMapping("/api/app/strava/sorties")
    fun sorties(@RequestParam(required = false) jeton: String?, requete: HttpServletRequest): Map<String, Any> {
        val d = membres.membre(jeton, requete)
        if (!strava.actif) throw ErreurApi(HttpStatus.SERVICE_UNAVAILABLE, "La connexion à Strava n'est pas encore ouverte.")
        val sorties = try {
            strava.sorties(d.id)
        } catch (e: Exception) {
            journal.warn("Strava : la lecture des sorties a échoué ({}).", e.message)
            throw ErreurApi(HttpStatus.BAD_GATEWAY, "Strava ne répond pas. Réessaie dans un instant.")
        } ?: throw ErreurApi(HttpStatus.CONFLICT, "Strava n'est pas relié.")
        return mapOf("sorties" to sorties)
    }

    @PostMapping("/api/app/strava/deconnexion")
    fun deconnexion(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        strava.delie(membres.membre(corps?.jeton, requete).id)
        return mapOf("ok" to true)
    }

    /* Où ramener le membre : l'app installée (roi://entrer), ou une adresse de
       l'app web. Toute autre adresse est remplacée par l'app sous /app : cette
       route ne sert pas à rediriger ailleurs. */
    private fun retourPermis(demande: String?, requete: HttpServletRequest): String {
        val r = texte(demande, 300)
        if (r == "app") return "roi://entrer"
        val permises = listOf(base(requete) + "/", proprietes.appUrl.trimEnd('/') + "/", "http://localhost:")
        val adresse = r.substringBefore('?').substringBefore('#')
        return if (permises.any { adresse.startsWith(it) || "$adresse/" == it }) adresse else base(requete) + "/app/"
    }

    private fun suite(retour: String, issue: String) = retour + (if ('?' in retour) "&" else "?") + "strava=$issue"

    /** L'adresse publique du site : ROI_SITE_URL si elle est posée, sinon celle de la requête (derrière le proxy). */
    private fun base(requete: HttpServletRequest): String {
        if (siteUrl.isNotEmpty()) return siteUrl
        val proto = requete.getHeader("X-Forwarded-Proto")?.substringBefore(',')?.trim() ?: requete.scheme
        val hote = requete.getHeader("X-Forwarded-Host")?.substringBefore(',')?.trim() ?: requete.getHeader("Host") ?: requete.serverName
        return "$proto://$hote"
    }

    private fun redirige(reponse: HttpServletResponse, adresse: String) {
        reponse.status = HttpServletResponse.SC_FOUND
        reponse.setHeader(HttpHeaders.LOCATION, adresse)
        reponse.setHeader(HttpHeaders.CACHE_CONTROL, "no-store")
    }

    private companion object {
        const val RETOUR = "/api/strava/retour"
    }
}
