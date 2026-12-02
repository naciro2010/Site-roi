package fr.runoninvest.site.api

import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.securite.GardeFou
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Clock

/* Le pont vers l'app R.O.I (annuaire, rencontres, sorties — toute l'année), qui
   vit sur une autre origine. Deux lectures publiques, CORS ouvert, sans cookie :

     GET /api/onboarding?jeton=…            le profil à reprendre à l'onboarding
     GET /api/dossier?reference=…&email=…   l'état du dossard, sans coordonnées

   et une seule écriture : POST /api/onboarding { jeton } note que l'onboarding
   est terminé dans l'app. Rien d'autre ne change depuis l'app.
   Le CORS de ces deux routes est réglé dans web/SiteConfig.kt. */
@RestController
class AppController(
    private val dossiers: DossierRepository,
    private val gardeFou: GardeFou,
    private val horloge: Clock,
) {
    @GetMapping("/api/onboarding")
    fun onboarding(@RequestParam(required = false) jeton: String?, requete: HttpServletRequest): Map<String, Any> =
        mapOf("onboarding" to OnboardingPublic(parJeton(jeton, requete)))

    @PostMapping("/api/onboarding")
    fun onboardingTermine(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        var d = parJeton(corps?.jeton, requete)
        // Seule la première fois compte : la date ne bouge plus ensuite.
        if (d.appLe == null) d = dossiers.maj(d.id, mapOf("app_le" to horloge.instant()))
        return mapOf("onboarding" to OnboardingPublic(d))
    }

    @GetMapping("/api/dossier")
    fun dossier(
        @RequestParam(required = false) reference: String?,
        @RequestParam(required = false) email: String?,
        requete: HttpServletRequest,
    ): Map<String, Any> {
        limite(requete)
        val ref = texte(reference, 20).uppercase()
        val mail = texte(email, 160).lowercase()
        if (ref.isEmpty() || mail.isEmpty()) throw ErreurApi(HttpStatus.BAD_REQUEST, "Référence et e-mail requis.")
        // Même message que la référence ou l'e-mail soit faux : on n'énumère pas.
        val d = dossiers.parReference(ref, mail)
            ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Aucun dossier avec cette référence et cet e-mail.")
        return mapOf("dossier" to DossierPublic(d))
    }

    private fun parJeton(jeton: String?, requete: HttpServletRequest): Dossier {
        limite(requete)
        val j = texte(jeton, 80)
        if (j.isEmpty()) throw ErreurApi(HttpStatus.BAD_REQUEST, "Jeton requis.")
        return dossiers.parJeton(j) ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Aucune préinscription avec ce jeton.")
    }

    private fun limite(requete: HttpServletRequest) {
        if (gardeFou.tropDEssais(requete)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop d'essais. Réessaie dans une minute.")
    }
}
