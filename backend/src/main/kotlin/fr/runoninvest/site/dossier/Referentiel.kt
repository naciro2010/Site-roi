package fr.runoninvest.site.dossier

import java.time.Clock
import java.time.Instant

/* Les listes fermées du dossier. Elles vivent aussi dans le navigateur
   (assets/compte.js, les <select> des formulaires) : à garder alignées. */
object Referentiel {
    /** Deux distances, un seul départ commun : le semi-marathon et les sas ont été retirés. */
    val DISTANCES = listOf("5", "10")
    val FORMULES = listOf("dossard", "premium", "cercle")
    val PROFILS = listOf("entrepreneur", "intrapreneur", "dirigeant", "commercial", "investisseur", "autre")
    val VOIES = listOf("kbis", "sirene", "cooptation")

    /** Ce que le participant vient chercher : affiché sur son profil dans l'app. */
    val OBJECTIFS = listOf("recruter", "financer", "vendre", "associer", "pairs")

    /** Le dossier complet : ces listes vivent aussi dans espace/index.html. */
    val GENRES = listOf("f", "h", "x")
    val REGIMES = listOf("", "vegetarien", "vegan", "sans-gluten", "sans-porc", "autre")
    val SANTE = listOf("pps", "licence")
    val SECTEURS = listOf(
        "", "tech", "finance", "conseil", "industrie", "commerce", "sante", "immobilier", "energie", "medias", "juridique",
        "education", "public", "autre",
    )
    val PIECES = listOf("kbis", "sirene", "attestation", "autre")
    /** Les moyens de règlement qu'on enregistre à la main ; `cession` est réservé au système. */
    val MOYENS = listOf("carte", "virement", "cheque", "offert")

    fun dansListe(valeur: String?, liste: List<String>, defaut: String): String =
        if (valeur != null && valeur in liste) valeur else defaut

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
