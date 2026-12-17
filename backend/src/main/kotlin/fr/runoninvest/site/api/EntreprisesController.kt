package fr.runoninvest.site.api

import fr.runoninvest.site.entreprises.Entreprises
import fr.runoninvest.site.securite.GardeFou
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.concurrent.TimeUnit

/* GET /api/entreprises?q=  →  { entreprises: [{ siren, nom, ville, cp, naf }] }

   L'aide à la saisie du champ « Entreprise » : un nom ou un SIREN, cinq
   propositions. Ouverte (on se préinscrit sans compte), donc comptée par IP.
   Elle ne lit que des données publiques et n'enregistre rien. */
@RestController
class EntreprisesController(private val entreprises: Entreprises, private val gardeFou: GardeFou) {
    @GetMapping("/api/entreprises")
    fun cherche(@RequestParam(required = false) q: String?, requete: HttpServletRequest): ResponseEntity<Map<String, Any>> {
        if (gardeFou.tropDEssais(requete, "entreprises", 60)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop de recherches. Veuillez réessayer dans une minute.")
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(10, TimeUnit.MINUTES).cachePublic())
            .body(mapOf("entreprises" to entreprises.cherche(q ?: "")))
    }
}
