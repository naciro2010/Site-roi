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

   Aucun prestataire de paiement n'est branché : rien n'est débité. Le
   prestataire est simulé (`PspSimule`) et se comporte comme un vrai en mode
   test : Apple Pay, Google Pay et PayPal passent, une carte passe ou se voit
   refusée selon ses derniers chiffres (0002 : refusée par la banque, 9995 :
   fonds insuffisants), comme les cartes de test des prestataires. Le
   navigateur ne transmet jamais le numéro complet, l'expiration ni le
   cryptogramme : seulement la marque et les quatre derniers chiffres. Le règlement simulé
   déroule le parcours de bout en bout — préinscription, règlement, accès à
   l'application — et donne un reçu « SIM- ». Il ne change pas l'état du
   dossier et n'émet aucun billet : un dossard ne se confirme que par la
   billetterie (dossier validé, règlement enregistré par l'organisation).
   Ses lignes vivent à part, dans `paiements_simules`.

     GET  /api/paiement?jeton=            { mode, paiement }   où en est-on ?
     POST /api/paiement { jeton, moyen, carte?: { marque, fin } }
                                          { preinscription, paiement }
                                          402 { erreur, refus } : refusé par le prestataire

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

    data class Recu(val reference: String, val mode: String, val moyen: String, val montant: Int, val le: String, val detail: String = "", val psp: String = "simule") {
        val simulation: Boolean get() = mode == "simulation"
    }

    fun parDossier(id: UUID): Recu? =
        jdbc.sql("SELECT reference, mode, moyen, montant, cree, detail, psp FROM paiements_simules WHERE dossier_id = ?").param(id)
            .query { rs, _ ->
                Recu(
                    rs.getString("reference"), rs.getString("mode"), rs.getString("moyen"), rs.getInt("montant"),
                    rs.getObject("cree", java.time.OffsetDateTime::class.java).toInstant().toString(),
                    rs.getString("detail"), rs.getString("psp"),
                )
            }.optional().orElse(null)

    /** Les dossiers réglés, et sous quel mode : pour l'export d'administration. */
    fun modes(): Map<UUID, String> =
        jdbc.sql("SELECT dossier_id, mode FROM paiements_simules").query { rs, _ -> rs.getObject("dossier_id", UUID::class.java) to rs.getString("mode") }
            .list().toMap()

    /** Enregistre le règlement simulé. Régler deux fois rend le premier reçu. */
    @Transactional
    fun simule(d: Dossier, moyen: String, detail: String = ""): Recu {
        parDossier(d.id)?.let { return it }
        val reference = "SIM-" + (1..8).map { ALPHABET[hasard.nextInt(ALPHABET.length)] }.joinToString("")
        try {
            jdbc.sql("INSERT INTO paiements_simules (dossier_id, reference, mode, moyen, montant, etat_avant, cree, psp, detail) VALUES (?, ?, 'simulation', ?, ?, ?, ?, 'simule', ?)")
                .param(d.id).param(reference).param(moyen).param(d.vague.prix).param(d.etat)
                .param(horloge.instant().atOffset(ZoneOffset.UTC)).param(detail).update()
        } catch (e: DuplicateKeyException) {
            // Deux envois au même instant : le premier a gagné.
            return parDossier(d.id)!!
        }
        return parDossier(d.id)!!
    }

    companion object {
        val MARQUES = mapOf("visa" to "Visa", "mastercard" to "Mastercard", "amex" to "American Express", "cb" to "CB")
        val MOYENS = listOf("applepay", "googlepay", "paypal", "carte")
        private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    }
}

/** Ce que le navigateur dit de la carte : la marque et les quatre derniers chiffres, rien d'autre. */
data class CarteSaisie(val marque: String? = null, val fin: String? = null)

data class Reglement(val jeton: String? = null, val moyen: String? = null, val carte: CarteSaisie? = null)

/* Le prestataire de paiement. Aujourd'hui simulé ; le jour où le compte est
   ouvert, une autre implémentation prend sa place sans toucher au reste. */
interface Psp {
    /** Autorise le règlement, ou dit pourquoi le prestataire le refuse (null : accepté). */
    fun refus(moyen: String, carte: CarteSaisie?): Refus?

    data class Refus(val code: String, val message: String)
}

@Component
class PspSimule : Psp {
    override fun refus(moyen: String, carte: CarteSaisie?): Psp.Refus? {
        if (moyen != "carte") return null
        return when (carte?.fin) {
            "0002" -> Psp.Refus("carte_refusee", "Votre banque a refusé ce paiement. Essayez une autre carte ou un autre moyen.")
            "9995" -> Psp.Refus("fonds_insuffisants", "Le paiement a été refusé : fonds insuffisants. Essayez une autre carte.")
            "0069" -> Psp.Refus("carte_expiree", "Cette carte a expiré. Essayez une autre carte.")
            else -> null
        }
    }
}

@RestController
class PaiementController(
    private val psp: Psp,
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
    fun regle(@RequestBody(required = false) corps: Reglement?, requete: HttpServletRequest): Map<String, Any?> {
        val d = dossier(corps?.jeton, requete)
        // Déjà réglé : le reçu d'origine, quel que soit le mode du jour.
        val recu = paiements.parDossier(d.id) ?: run {
            if (!paiements.simulation) throw ErreurApi(HttpStatus.SERVICE_UNAVAILABLE, "Le règlement en ligne n'est pas encore ouvert.")
            val moyen = texte(corps?.moyen, 20).lowercase()
            if (moyen !in Paiements.MOYENS) throw champsARevoir(mapOf("moyen" to "Veuillez choisir un moyen de règlement."))
            if (d.etat == "paye") throw ErreurApi(HttpStatus.CONFLICT, "Ce dossard est déjà réglé.")
            if (d.etat == "refuse") throw ErreurApi(HttpStatus.CONFLICT, "Ce dossier n'a pas été retenu.")
            val carte = if (moyen == "carte") carte(corps?.carte) else null
            psp.refus(moyen, carte)?.let { throw ErreurApi(HttpStatus.PAYMENT_REQUIRED, mapOf("erreur" to it.message, "refus" to it.code)) }
            paiements.simule(d, moyen, detail(moyen, carte))
        }
        return mapOf("preinscription" to OnboardingPublic(dossiers.parId(d.id)!!), "paiement" to recu)
    }

    /* La carte : une marque connue et quatre chiffres, sinon rien n'est gardé. */
    private fun carte(c: CarteSaisie?): CarteSaisie {
        val marque = texte(c?.marque, 20).lowercase().takeIf { it in Paiements.MARQUES } ?: ""
        val fin = texte(c?.fin, 4).takeIf { it.matches(Regex("[0-9]{4}")) }
            ?: throw champsARevoir(mapOf("carte" to "Veuillez saisir votre carte."))
        return CarteSaisie(marque, fin)
    }

    private fun detail(moyen: String, carte: CarteSaisie?): String = when (moyen) {
        "carte" -> listOf(Paiements.MARQUES[carte?.marque] ?: "Carte", "•••• ${carte?.fin}").joinToString(" ")
        else -> mapOf("applepay" to "Apple Pay", "googlepay" to "Google Pay", "paypal" to "PayPal")[moyen] ?: moyen
    }
}
