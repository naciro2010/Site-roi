package fr.runoninvest.site.api

import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.securite.GardeFou
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.security.SecureRandom
import java.time.Clock
import java.time.ZoneOffset
import java.util.UUID

/* Le règlement du dossard, en SIMULATION.

   Aucun prestataire de paiement n'est branché : rien n'est débité, aucune
   donnée de carte n'est demandée, reçue ni stockée. Le règlement simulé
   déroule le parcours de bout en bout — préinscription, règlement, accès à
   l'application — et donne un reçu « SIM- ». Il ne change pas l'état du
   dossier et n'émet aucun billet : un dossard ne se confirme que par la
   billetterie (dossier validé, règlement enregistré par l'organisation).
   Ses lignes vivent à part, dans `paiements_simules`.

     GET  /api/paiement?jeton=            { mode, paiement }   où en est-on ?
     POST /api/paiement { jeton, moyen }  { preinscription, paiement }

   `roi.paiement.mode` (ROI_PAIEMENT) : « simulation » ou « ferme ». À passer à
   « ferme » le jour où un vrai encaissement est branché. Chaque ligne garde
   son mode, et l'export d'administration le montre. */
@Component
class Paiements(
    @Value("\${roi.paiement.mode:simulation}") mode: String,
    private val jdbc: JdbcClient,
    private val dossiers: DossierRepository,
    private val horloge: Clock,
) {
    val simulation: Boolean = mode.trim().lowercase() == "simulation"
    private val hasard = SecureRandom()

    data class Recu(val reference: String, val mode: String, val moyen: String, val montant: Int, val le: String) {
        val simulation: Boolean get() = mode == "simulation"
    }

    fun parDossier(id: UUID): Recu? =
        jdbc.sql("SELECT reference, mode, moyen, montant, cree FROM paiements_simules WHERE dossier_id = ?").param(id)
            .query { rs, _ ->
                Recu(
                    rs.getString("reference"), rs.getString("mode"), rs.getString("moyen"), rs.getInt("montant"),
                    rs.getObject("cree", java.time.OffsetDateTime::class.java).toInstant().toString(),
                )
            }.optional().orElse(null)

    /** Les dossiers réglés, et sous quel mode : pour l'export d'administration. */
    fun modes(): Map<UUID, String> =
        jdbc.sql("SELECT dossier_id, mode FROM paiements_simules").query { rs, _ -> rs.getObject("dossier_id", UUID::class.java) to rs.getString("mode") }
            .list().toMap()

    /** Enregistre le règlement simulé. Régler deux fois rend le premier reçu. */
    @Transactional
    fun simule(d: Dossier, moyen: String): Recu {
        parDossier(d.id)?.let { return it }
        val reference = "SIM-" + (1..8).map { ALPHABET[hasard.nextInt(ALPHABET.length)] }.joinToString("")
        try {
            jdbc.sql("INSERT INTO paiements_simules (dossier_id, reference, mode, moyen, montant, etat_avant, cree) VALUES (?, ?, 'simulation', ?, ?, ?, ?)")
                .param(d.id).param(reference).param(moyen).param(d.vague.prix).param(d.etat)
                .param(horloge.instant().atOffset(ZoneOffset.UTC)).update()
        } catch (e: DuplicateKeyException) {
            // Deux envois au même instant : le premier a gagné.
            return parDossier(d.id)!!
        }
        return parDossier(d.id)!!
    }

    companion object {
        val MOYENS = listOf("applepay", "googlepay", "paypal", "carte")
        private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    }
}

@RestController
class PaiementController(
    private val paiements: Paiements,
    private val dossiers: DossierRepository,
    private val gardeFou: GardeFou,
) {
    /* Le jeton d'onboarding (192 bits, remis une seule fois à la préinscription)
       désigne le dossier : qui le présente est la personne elle-même. */
    private fun dossier(jeton: String?, requete: HttpServletRequest): Dossier {
        if (gardeFou.tropDEssais(requete, "paiement", 30)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop de tentatives. Veuillez réessayer dans une minute.")
        val j = texte(jeton, 80)
        if (j.isEmpty()) throw ErreurApi(HttpStatus.BAD_REQUEST, "Jeton requis.")
        return dossiers.parJeton(j) ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Aucune préinscription avec ce jeton.")
    }

    private val mode get() = if (paiements.simulation) "simulation" else "ferme"

    @GetMapping("/api/paiement")
    fun etat(@RequestParam(required = false) jeton: String?, requete: HttpServletRequest): Map<String, Any?> =
        mapOf("mode" to mode, "paiement" to paiements.parDossier(dossier(jeton, requete).id))

    @PostMapping("/api/paiement")
    fun regle(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any?> {
        val d = dossier(corps?.jeton, requete)
        // Déjà réglé : le reçu d'origine, quel que soit le mode du jour.
        val recu = paiements.parDossier(d.id) ?: run {
            if (!paiements.simulation) throw ErreurApi(HttpStatus.SERVICE_UNAVAILABLE, "Le règlement en ligne n'est pas encore ouvert.")
            val moyen = texte(corps?.moyen, 20).lowercase()
            if (moyen !in Paiements.MOYENS) throw champsARevoir(mapOf("moyen" to "Veuillez choisir un moyen de règlement."))
            if (d.etat == "paye") throw ErreurApi(HttpStatus.CONFLICT, "Ce dossard est déjà réglé.")
            if (d.etat == "refuse") throw ErreurApi(HttpStatus.CONFLICT, "Ce dossier n'a pas été retenu.")
            paiements.simule(d, moyen)
        }
        return mapOf("preinscription" to OnboardingPublic(dossiers.parId(d.id)!!), "paiement" to recu)
    }
}
