package fr.runoninvest.site.api

import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.securite.GardeFou
import fr.runoninvest.site.securite.Sso
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component

/* Qui appelle ? La même réponse pour toutes les routes de l'app.
   Avec la connexion unique : le porteur d'un jeton d'accès valide, dont
   l'adresse vérifiée désigne le dossier. Sans elle : le jeton d'onboarding. */
@Component
class Membres(
    private val dossiers: DossierRepository,
    private val gardeFou: GardeFou,
    private val sso: Sso,
) {
    /** Le jeton d'accès présenté, vérifié ; null s'il n'y en a pas. Un jeton présenté mais faux est refusé. */
    fun porteur(requete: HttpServletRequest): Sso.Porteur? {
        val entete = requete.getHeader(HttpHeaders.AUTHORIZATION) ?: return null
        if (!entete.startsWith("Bearer ", ignoreCase = true)) return null
        return sso.porteur(entete.substring(7).trim()) ?: throw nonAutorise("invalid_token", "Ta session a expiré. Reconnecte-toi.")
    }

    fun membre(jeton: String?, requete: HttpServletRequest): Dossier {
        if (!sso.actif) return parJeton(jeton, requete)
        if (gardeFou.tropDEssais(requete, "app", 120)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop d'essais. Réessaie dans une minute.")
        val p = porteur(requete) ?: throw nonAutorise(null, "Connexion requise.")
        if (sso.exigeEmailVerifie && !p.emailVerifie) throw ErreurApi(HttpStatus.FORBIDDEN, "Confirme d'abord ton adresse e-mail : le lien est dans ta boîte.")
        return dossiers.parEmail(p.email) ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Aucune préinscription à cette adresse.")
    }

    /* Le jeton fait 192 bits : il ne se devine pas. Les appels qu'il signe ont donc leur
       propre compteur, plus large que celui des lectures qui se tentent (connexion, référence). */
    fun parJeton(jeton: String?, requete: HttpServletRequest): Dossier {
        if (gardeFou.tropDEssais(requete, "app", 120)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop d'essais. Réessaie dans une minute.")
        val j = texte(jeton, 80)
        if (j.isEmpty()) throw ErreurApi(HttpStatus.BAD_REQUEST, "Jeton requis.")
        return dossiers.parJeton(j) ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Aucune préinscription avec ce jeton.")
    }

    /** 401, avec l'en-tête que le standard attend d'un serveur de ressources (RFC 6750). */
    private fun nonAutorise(erreur: String?, message: String) = ErreurApi(
        HttpStatus.UNAUTHORIZED, mapOf("erreur" to message),
        mapOf(HttpHeaders.WWW_AUTHENTICATE to ("Bearer realm=\"roi\"" + (erreur?.let { ", error=\"$it\"" } ?: ""))),
    )
}
