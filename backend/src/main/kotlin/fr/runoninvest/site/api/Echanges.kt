package fr.runoninvest.site.api

import fr.runoninvest.site.dossier.Dossier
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
    /** Le moyen de règlement choisi : applepay, googlepay, paypal, carte. */
    val moyen: String? = null,
)

/** Ce que le navigateur a le droit de voir d'un compte : jamais le hachage ni le jeton d'onboarding. */
data class ComptePublic(
    val id: String, val reference: String, val prenom: String, val nom: String, val email: String,
    val fonction: String, val entreprise: String, val profil: String, val voie: String?, val siren: String,
    val objectif: String, val distance: String, val sas: String?, val formule: String, val vague: Vague,
    val etat: String, val cree: String, val maj: String,
) {
    constructor(d: Dossier) : this(
        d.id.toString(), d.reference, d.prenom, d.nom, d.email, d.fonction, d.entreprise, d.profil, d.voie, d.siren,
        d.objectif, d.distance, d.sas, d.formule, d.vague, d.etat, d.cree.toString(), d.maj.toString(),
    )
}

/** Ce que l'app a le droit de voir d'un dossier : ni e-mail, ni id, ni SIREN, ni hachage, ni dates. */
data class DossierPublic(
    val reference: String, val prenom: String, val nom: String, val fonction: String, val entreprise: String,
    val profil: String, val objectif: String, val distance: String, val sas: String?, val formule: String,
    val vague: Vague, val etat: String, val edition: String = "01",
) {
    constructor(d: Dossier) : this(
        d.reference, d.prenom, d.nom, d.fonction, d.entreprise, d.profil, d.objectif, d.distance, d.sas, d.formule, d.vague, d.etat,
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
