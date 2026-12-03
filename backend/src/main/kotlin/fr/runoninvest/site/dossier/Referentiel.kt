package fr.runoninvest.site.dossier

import java.time.Clock
import java.time.Instant

/* Les listes fermées du dossier. Elles vivent aussi dans le navigateur
   (assets/compte.js, les <select> des formulaires) : à garder alignées. */
object Referentiel {
    val DISTANCES = listOf("5", "10", "21")
    val FORMULES = listOf("dossard", "premium", "cercle")
    val PROFILS = listOf("entrepreneur", "intrapreneur", "dirigeant", "commercial", "investisseur", "autre")
    val VOIES = listOf("kbis", "sirene", "cooptation")

    /** Ce que le participant vient chercher : affiché sur son profil dans l'app. */
    val OBJECTIFS = listOf("recruter", "financer", "vendre", "associer", "pairs")

    /** Les sas de départ, par distance, du plus lent au plus rapide. Le temps visé choisit le sas. */
    val SAS = mapOf("5" to listOf("C1", "C2"), "10" to listOf("D1", "D2", "D3"), "21" to listOf("S1", "S2", "S3"))

    fun dansListe(valeur: String?, liste: List<String>, defaut: String): String =
        if (valeur != null && valeur in liste) valeur else defaut

    /** Un sas qui n'appartient pas à la distance retombe sur le premier sas de celle-ci :
     *  le plus lent, donc le départ le plus tôt. */
    fun sasPour(distance: String, sas: String?): String {
        val liste = SAS[distance] ?: SAS.getValue("10")
        return dansListe(sas, liste, liste.first())
    }

    private val FIN_EARLY = Instant.parse("2026-11-30T22:59:59Z")     // 30/11/2026 23:59:59, heure de Paris
    private val FIN_REGULIER = Instant.parse("2027-01-31T22:59:59Z")  // 31/01/2027 23:59:59, heure de Paris

    /** La vague tarifaire du jour. Les dates vivent aussi dans index.html et
     *  assets/roi.js (roiVague) : à garder alignées. */
    fun vagueCourante(horloge: Clock): Vague {
        val t = horloge.instant()
        return when {
            !t.isAfter(FIN_EARLY) -> Vague("early", "Early Bird", 350)
            !t.isAfter(FIN_REGULIER) -> Vague("regulier", "Régulier", 400)
            else -> Vague("last", "Dernière vague", 500)
        }
    }
}
