package fr.runoninvest.site.api

import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.securite.GardeFou
import fr.runoninvest.site.securite.Sessions
import fr.runoninvest.site.securite.Sso
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseCookie
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest
import java.time.Duration

/* La connexion unique, vue du navigateur. Trois adresses, toutes des redirections :

     GET /api/sso/connexion?suite=espace|inscription&creer=1&email=…   vers Keycloak
     GET /api/sso/retour?code=…&state=…                                 retour de Keycloak
     GET /api/sso/deconnexion                                           ferme les deux sessions

   Au retour, l'adresse e-mail vérifiée retrouve le dossier : la session du site
   s'ouvre comme après une connexion par mot de passe (securite/Sessions.kt).
   Sans dossier à cette adresse, la personne est ramenée à la préinscription. */
@RestController
class SsoController(
    private val sso: Sso,
    private val sessions: Sessions,
    private val dossiers: DossierRepository,
    private val gardeFou: GardeFou,
    @Value("\${roi.site-url:}") siteUrl: String,
) {
    private val journal = LoggerFactory.getLogger(javaClass)
    private val siteUrl = siteUrl.trim().trimEnd('/')

    @GetMapping("/api/sso/connexion")
    fun connexion(
        @RequestParam(required = false) suite: String?,
        @RequestParam(required = false) creer: String?,
        @RequestParam(required = false) email: String?,
        requete: HttpServletRequest, reponse: HttpServletResponse,
    ) {
        if (!sso.actif) throw ErreurApi(HttpStatus.NOT_FOUND, "La connexion unique n'est pas activée.")
        if (gardeFou.tropDEssais(requete, "sso", 30)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop de tentatives. Veuillez réessayer dans une minute.")
        val destination = if (suite == "inscription") "inscription" else "espace"
        val adresse = texte(email, 160).lowercase().takeIf(::emailValide) ?: ""
        val depart = sso.depart(base(requete) + RETOUR, adresse, creer != null)
        // L'aller-retour tient dans un cookie de dix minutes, lisible par ces seules adresses.
        cookie(requete, reponse, ALLER, "${depart.etat}.${depart.verificateur}.$destination", Duration.ofMinutes(10))
        redirige(reponse, depart.url)
    }

    @GetMapping(RETOUR)
    fun retour(
        @RequestParam(required = false) code: String?,
        @RequestParam(required = false) state: String?,
        @RequestParam(required = false) iss: String?,
        requete: HttpServletRequest, reponse: HttpServletResponse,
    ) {
        if (!sso.actif) throw ErreurApi(HttpStatus.NOT_FOUND, "La connexion unique n'est pas activée.")
        val aller = (lu(requete, ALLER) ?: "").split('.')
        cookie(requete, reponse, ALLER, "", Duration.ZERO)
        // Abandon chez Keycloak, lien rejoué ou état étranger : retour à la page de connexion.
        // Si la réponse nomme son émetteur (RFC 9207), ce doit être le nôtre.
        if (code.isNullOrEmpty() || state.isNullOrEmpty() || aller.size != 3 || !memes(aller[0], state) || (iss != null && iss != sso.issuer)) {
            return redirige(reponse, base(requete) + "/connexion/?sso=interrompu")
        }
        val identite = try {
            sso.identite(code, aller[1], base(requete) + RETOUR)
        } catch (e: Exception) {
            journal.warn("Connexion unique : l'échange avec Keycloak a échoué ({}).", e.message)
            return redirige(reponse, base(requete) + "/connexion/?sso=indisponible")
        }
        if (!emailValide(identite.email) || (sso.exigeEmailVerifie && !identite.emailVerifie)) {
            return redirige(reponse, base(requete) + "/connexion/?sso=email")
        }
        val dossier = dossiers.parEmail(identite.email)
            ?: return redirige(reponse, base(requete) + "/?sso=sans-dossier#preinscription")
        sessions.ouvre(requete, reponse, dossier.id)
        // Gardé pour fermer proprement la session Keycloak à la déconnexion.
        cookie(requete, reponse, IDENTITE, identite.jetonId, Sessions.DUREE)
        // Une préinscription doit encore constituer son dossier ; sinon, la destination demandée.
        val suite = if (!dossier.aUnCompte) "inscription" else aller[2]
        redirige(reponse, base(requete) + "/$suite/")
    }

    @GetMapping("/api/sso/deconnexion")
    fun deconnexion(requete: HttpServletRequest, reponse: HttpServletResponse) {
        val jetonId = lu(requete, IDENTITE) ?: ""
        sessions.ferme(requete, reponse)
        cookie(requete, reponse, IDENTITE, "", Duration.ZERO)
        val accueil = base(requete) + "/"
        redirige(reponse, try { sso.sortie(jetonId, accueil) } catch (e: Exception) { accueil })
    }

    /** L'adresse publique du site : ROI_SITE_URL si elle est posée, sinon celle de la requête (derrière le proxy). */
    private fun base(requete: HttpServletRequest): String {
        if (siteUrl.isNotEmpty()) return siteUrl
        val proto = requete.getHeader("X-Forwarded-Proto")?.substringBefore(',')?.trim() ?: requete.scheme
        val hote = requete.getHeader("X-Forwarded-Host")?.substringBefore(',')?.trim() ?: requete.getHeader("Host") ?: requete.serverName
        return "$proto://$hote"
    }

    private fun lu(requete: HttpServletRequest, nom: String): String? =
        requete.cookies?.firstOrNull { it.name == nom }?.value?.takeIf { it.isNotBlank() }

    private fun cookie(requete: HttpServletRequest, reponse: HttpServletResponse, nom: String, valeur: String, duree: Duration) {
        val https = requete.getHeader("X-Forwarded-Proto")?.substringBefore(',')?.trim() == "https" || requete.isSecure
        reponse.addHeader(
            HttpHeaders.SET_COOKIE,
            ResponseCookie.from(nom, valeur).path("/api/sso").httpOnly(true).sameSite("Lax").maxAge(duree).secure(https).build().toString(),
        )
    }

    private fun redirige(reponse: HttpServletResponse, adresse: String) {
        reponse.status = HttpServletResponse.SC_FOUND
        reponse.setHeader(HttpHeaders.LOCATION, adresse)
        reponse.setHeader(HttpHeaders.CACHE_CONTROL, "no-store")
    }

    private fun memes(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    private companion object {
        const val RETOUR = "/api/sso/retour"
        const val ALLER = "roi_sso"
        const val IDENTITE = "roi_sso_id"
    }
}
