package fr.runoninvest.site.api

import fr.runoninvest.site.dossier.Details
import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.Referentiel
import java.time.LocalDate
import fr.runoninvest.site.dossier.Vague
import org.springframework.http.HttpStatus

/* Ce qui entre et ce qui sort de l'API. Les noms des champs sont ceux que le
   site et l'app lisent déjà : ils ne changent pas. */

/** Le corps de toutes les écritures. Tout est facultatif : chaque route prend ce qui la concerne,
 *  et un champ absent (`null`) n'est pas modifié. */
data class Saisie(
    val prenom: String? = null,
    val nom: String? = null,
    val email: String? = null,
    val mdp: String? = null,
    val fonction: String? = null,
    val entreprise: String? = null,
    val profil: String? = null,
    val voie: String? = null,
    val siren: String? = null,
    val objectif: String? = null,
    /** "10" ou 10 : les deux sont acceptés. */
    val distance: Any? = null,
    val sas: String? = null,
    val formule: String? = null,
    val consent: Any? = null,
    val source: String? = null,
    val jeton: String? = null,
    /** Le code d'invitation d'un membre (préinscription sur invitation). */
    val invitation: String? = null,
    val bio: String? = null,
    /** Signalement : le membre ou le contenu signalé, le motif, le détail. */
    val name: String? = null,
    val motif: String? = null,
    val detail: String? = null,
    /** Strava : où ramener le membre après son accord ("app" pour l'app installée, sinon une adresse de l'app web). */
    val retour: String? = null,
    /* Le dossier complet. Ici, un champ vidé est vidé ; un champ absent n'est pas modifié. */
    val telephone: String? = null,
    val naissance: String? = null,
    val genre: String? = null,
    val nationalite: String? = null,
    val adresse: String? = null,
    val codePostal: String? = null,
    val ville: String? = null,
    val pays: String? = null,
    val secteur: String? = null,
    val linkedin: String? = null,
    val regime: String? = null,
    val urgenceNom: String? = null,
    val urgenceTel: String? = null,
    val santeType: String? = null,
    val santeNumero: String? = null,
    val factNom: String? = null,
    val factAdresse: String? = null,
    val factTva: String? = null,
    /* L'administration et le contrôle des billets. */
    val decision: String? = null,
    val montant: Any? = null,
    val moyen: String? = null,
    val cle: String? = null,
    val note: String? = null,
    val rembourse: Any? = null,
    val code: String? = null,
    val numero: Any? = null,
    val poste: String? = null,
    val retrait: Any? = null,
)

/** Ce que le navigateur a le droit de voir d'un compte : jamais le hachage ni le jeton d'onboarding. */
data class ComptePublic(
    val id: String, val reference: String, val prenom: String, val nom: String, val email: String,
    val fonction: String, val entreprise: String, val profil: String, val voie: String?, val siren: String,
    val objectif: String, val distance: String, val sas: String?, val formule: String, val vague: Vague,
    val etat: String, val cree: String, val maj: String,
    /** Le dossier complet : coordonnées, course, facturation. */
    val details: Map<String, String>,
    /** Ce que le répertoire public dit du SIREN ; vide s'il n'y a pas été retrouvé. */
    val entrepriseVerifiee: String = "",
) {
    constructor(d: Dossier) : this(
        d.id.toString(), d.reference, d.prenom, d.nom, d.email, d.fonction, d.entreprise, d.profil, d.voie, d.siren,
        d.objectif, d.distance, d.sas, d.formule, d.vague, d.etat, d.cree.toString(), d.maj.toString(), detailsPublics(d.details),
        if (d.sirenVerifieLe != null) d.entrepriseOfficiel else "",
    )
}

/** Les détails du dossier, tels que le formulaire de l'espace les relit : des chaînes, vides si non renseignées. */
fun detailsPublics(x: Details): Map<String, String> = linkedMapOf(
    "telephone" to x.telephone, "naissance" to (x.naissance?.toString() ?: ""), "genre" to x.genre, "nationalite" to x.nationalite,
    "adresse" to x.adresse, "codePostal" to x.codePostal, "ville" to x.ville, "pays" to x.pays, "secteur" to x.secteur,
    "linkedin" to x.linkedin, "regime" to x.regime, "urgenceNom" to x.urgenceNom, "urgenceTel" to x.urgenceTel,
    "santeType" to x.santeType, "santeNumero" to x.santeNumero, "factNom" to x.factNom, "factAdresse" to x.factAdresse,
    "factTva" to x.factTva,
)

/** Ce que l'app a le droit de voir d'un dossier : ni e-mail, ni id, ni SIREN, ni hachage, ni dates. */
data class DossierPublic(
    val reference: String, val prenom: String, val nom: String, val fonction: String, val entreprise: String,
    val profil: String, val objectif: String, val distance: String, val sas: String?, val formule: String,
    val vague: Vague, val etat: String, val edition: String = "01",
    /** Le numéro de dossard, une fois le billet émis. */
    val dossard: Int? = null,
) {
    constructor(d: Dossier, dossard: Int? = null) : this(
        d.reference, d.prenom, d.nom, d.fonction, d.entreprise, d.profil, d.objectif, d.distance, d.sas, d.formule, d.vague, d.etat,
        dossard = dossard,
    )
}

/** Ce que rend le jeton d'onboarding : le profil à reprendre, e-mail compris. Le jeton est personnel
 *  (192 bits, remis une seule fois) : qui le présente est la personne elle-même. */
data class OnboardingPublic(
    val reference: String, val prenom: String, val nom: String, val fonction: String, val entreprise: String,
    val profil: String, val objectif: String, val distance: String, val sas: String?, val formule: String,
    val vague: Vague, val etat: String, val edition: String = "01", val email: String,
    /** Un mot de passe existe : l'espace est ouvert. */
    val compte: Boolean,
    /** L'onboarding de l'app a déjà été terminé. */
    val onboarde: Boolean,
    /** Le code que ce membre donne pour inviter. */
    val invitation: String,
    /** Qui l'a invité, s'il est venu par invitation. */
    val parrain: Parrain?,
    val bio: String,
) {
    constructor(d: Dossier, parrain: Dossier? = null) : this(
        d.reference, d.prenom, d.nom, d.fonction, d.entreprise, d.profil, d.objectif, d.distance, d.sas, d.formule, d.vague, d.etat,
        email = d.email, compte = d.aUnCompte, onboarde = d.appLe != null,
        invitation = d.codeInvitation, parrain = parrain?.let(::Parrain), bio = d.bio,
    )
}

/** Ce qu'on montre de la personne qui invite, ou d'une personne invitée : ce que l'app affiche déjà de chacun. */
data class Parrain(val prenom: String, val nom: String, val fonction: String, val entreprise: String) {
    constructor(d: Dossier) : this(d.prenom, d.nom, d.fonction, d.entreprise)
}

/** Une réponse d'erreur de l'API : `{ erreur, champs?, … }` avec son statut. */
class ErreurApi(val statut: HttpStatus, val corps: Map<String, Any?>, val entetes: Map<String, String> = emptyMap()) : RuntimeException(corps["erreur"]?.toString()) {
    constructor(statut: HttpStatus, message: String) : this(statut, mapOf("erreur" to message))
}

/* ---- Lecture tolérante de la saisie ---- */
fun texte(valeur: Any?, max: Int = 120): String = (valeur?.toString() ?: "").trim().take(max)

/** Un code d'invitation tel qu'on le tape ou le colle : sans espaces, en capitales. */
fun codeInvitation(valeur: Any?): String = texte(valeur, 20).uppercase().replace(Regex("[^A-Z0-9]"), "")

fun vrai(valeur: Any?): Boolean = valeur == true || valeur == "true" || valeur == "on" || valeur == 1

private val EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")
fun emailValide(email: String): Boolean = email.length <= 160 && EMAIL.matches(email)

/** Les champs communs à la préinscription et à l'inscription, nettoyés. */
data class Profil(val email: String, val prenom: String, val nom: String, val fonction: String, val entreprise: String) {
    constructor(s: Saisie) : this(
        texte(s.email, 160).lowercase(), texte(s.prenom, 60), texte(s.nom, 60), texte(s.fonction, 80), texte(s.entreprise, 80),
    )

    /** Les messages par champ, au vouvoiement, identiques à ceux du navigateur (dossier assets). */
    fun erreurs(s: Saisie, consentement: String): MutableMap<String, String> {
        val e = linkedMapOf<String, String>()
        if (prenom.isEmpty()) e["prenom"] = "Veuillez indiquer votre prénom."
        if (nom.isEmpty()) e["nom"] = "Veuillez indiquer votre nom."
        if (!emailValide(email)) e["email"] = "Veuillez saisir une adresse e-mail valide."
        if (fonction.isEmpty()) e["fonction"] = "Veuillez indiquer votre fonction, telle qu'elle figurera sur le dossard."
        if (entreprise.isEmpty()) e["entreprise"] = "Veuillez indiquer votre entreprise, ou votre nom si vous exercez en nom propre."
        if (!vrai(s.consent)) e["consent"] = consentement
        return e
    }
}

fun champsARevoir(erreurs: Map<String, String>) =
    ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, mapOf("erreur" to "Certains champs appellent une correction.", "champs" to erreurs))

/* ---- Le dossier complet : ce que le titulaire saisit depuis son espace ---- */

private val TELEPHONE = Regex("^\\+?[0-9]{6,15}$")
private val LINKEDIN = Regex("^https://([a-z]{2,3}\\.)?linkedin\\.com/[^\\s]+$")
private val TVA = Regex("^[A-Z]{2}[A-Z0-9]{2,13}$")

/** Un numéro tel qu'on le tape (espaces, points, tirets, parenthèses) → +33612345678. `null` s'il n'en est pas un. */
fun telephone(valeur: String): String? =
    valeur.replace(Regex("[\\s.()\\-]"), "").let { if (it.startsWith("00")) "+" + it.drop(2) else it }.takeIf(TELEPHONE::matches)

/** Les neuf chiffres d'un SIREN (ou les quatorze d'un SIRET), contrôlés par leur clé. */
fun sirenValide(valeur: String): Boolean {
    if (!Regex("^(\\d{9}|\\d{14})$").matches(valeur)) return false
    val siren = valeur.take(9)
    val somme = siren.reversed().mapIndexed { i, c -> (c - '0').let { if (i % 2 == 1) (it * 2).let { d -> if (d > 9) d - 9 else d } else it } }.sum()
    return somme % 10 == 0
}

/** Le premier jour du mois de l'événement : les participants sont majeurs ce jour-là. */
val JOUR_EVENEMENT: LocalDate = LocalDate.of(2027, 9, 1)

/** Lit les champs du dossier complet présents dans la saisie : les colonnes à écrire, et les erreurs par champ. */
fun detailsSaisis(s: Saisie): Pair<Map<String, Any?>, Map<String, String>> {
    val m = linkedMapOf<String, Any?>()
    val e = linkedMapOf<String, String>()
    fun tel(valeur: String?, colonne: String, champ: String) {
        val v = texte(valeur ?: return, 30)
        if (v.isEmpty()) { m[colonne] = ""; return }
        telephone(v)?.let { m[colonne] = it } ?: run { e[champ] = "Numéro de téléphone invalide. Exemple : +33 6 12 34 56 78." }
    }
    tel(s.telephone, "telephone", "telephone")
    tel(s.urgenceTel, "urgence_tel", "urgenceTel")
    s.naissance?.let {
        val v = texte(it, 10)
        if (v.isEmpty()) { m["naissance"] = null; return@let }
        val jour = try { LocalDate.parse(v) } catch (x: Exception) { null }
        when {
            jour == null || jour.isBefore(JOUR_EVENEMENT.minusYears(100)) -> e["naissance"] = "Date de naissance invalide."
            jour.isAfter(JOUR_EVENEMENT.minusYears(18)) -> e["naissance"] = "Les participants doivent être majeurs le jour de l'événement."
            else -> m["naissance"] = jour
        }
    }
    s.genre?.let { m["genre"] = Referentiel.dansListe(it, Referentiel.GENRES, "") }
    s.regime?.let { m["regime"] = Referentiel.dansListe(it, Referentiel.REGIMES, "") }
    s.secteur?.let { m["secteur"] = Referentiel.dansListe(it, Referentiel.SECTEURS, "") }
    s.santeType?.let { m["sante_type"] = Referentiel.dansListe(it, Referentiel.SANTE, "") }
    s.santeNumero?.let { m["sante_numero"] = texte(it, 40).uppercase().replace(Regex("\\s+"), "") }
    s.nationalite?.let { m["nationalite"] = texte(it, 60) }
    s.adresse?.let { m["adresse"] = texte(it, 160) }
    s.codePostal?.let { m["code_postal"] = texte(it, 12) }
    s.ville?.let { m["ville"] = texte(it, 80) }
    s.pays?.let { m["pays"] = texte(it, 60) }
    s.urgenceNom?.let { m["urgence_nom"] = texte(it, 120) }
    s.factNom?.let { m["fact_nom"] = texte(it, 120) }
    s.factAdresse?.let { m["fact_adresse"] = texte(it, 240) }
    s.linkedin?.let {
        var v = texte(it, 200)
        if (v.isEmpty()) { m["linkedin"] = ""; return@let }
        v = "https://" + v.replaceFirst(Regex("^https?://", RegexOption.IGNORE_CASE), "").replaceFirst(Regex("^www\\.", RegexOption.IGNORE_CASE), "")
        if (LINKEDIN.matches(v)) m["linkedin"] = v else e["linkedin"] = "Indiquez l'adresse de votre profil LinkedIn (linkedin.com/in/…)."
    }
    s.factTva?.let {
        val v = texte(it, 20).uppercase().replace(Regex("[\\s.]"), "")
        if (v.isEmpty() || TVA.matches(v)) m["fact_tva"] = v else e["factTva"] = "Numéro de TVA intracommunautaire invalide. Exemple : FR12345678901."
    }
    // Un justificatif médical se donne en entier : son type et son numéro.
    val type = m["sante_type"] as String?
    val numero = m["sante_numero"] as String?
    if (type != null && numero != null && type.isEmpty() != numero.isEmpty()) {
        e["santeNumero"] = "Indiquez le type du justificatif médical et son numéro."
    }
    return m to e
}
