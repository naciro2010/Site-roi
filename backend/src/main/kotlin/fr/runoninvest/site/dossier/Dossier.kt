package fr.runoninvest.site.dossier

import java.time.Instant
import java.util.UUID

data class Vague(val code: String, val nom: String, val prix: Int)

/** Une ligne de la table `dossiers` : la préinscription, puis le dossier. */
data class Dossier(
    val id: UUID,
    val reference: String,
    val email: String,
    /** Hachage scrypt. `null` tant que ce n'est qu'une préinscription. */
    val mdp: String?,
    val prenom: String,
    val nom: String,
    val fonction: String,
    val entreprise: String,
    val profil: String,
    val voie: String?,
    val siren: String,
    val objectif: String,
    val distance: String,
    val sas: String?,
    val formule: String,
    val vague: Vague,
    /** preinscrit → demande → justificatif → valide → paye */
    val etat: String,
    /** Jeton d'onboarding : le lien personnel vers l'app. */
    val jeton: String,
    val source: String,
    val consentiLe: Instant,
    val preinscritLe: Instant?,
    val inscritLe: Instant?,
    val appLe: Instant?,
    val cree: Instant,
    val maj: Instant,
    /** Le code que ce membre donne pour inviter. */
    val codeInvitation: String,
    /** Le membre qui l'a invité, s'il y en a un. */
    val parrainId: UUID?,
    /** Quelques lignes de présentation, écrites dans l'app. */
    val bio: String,
) {
    /** Le dossier est constitué : par mot de passe, ou par la connexion unique (pas de mot de passe ici). */
    val aUnCompte: Boolean get() = mdp != null || inscritLe != null
}

/** Ce qu'il faut pour créer une ligne ; l'id, la référence et le jeton sont attribués par le dépôt. */
data class NouveauDossier(
    val email: String,
    val prenom: String,
    val nom: String,
    val fonction: String,
    val entreprise: String,
    val profil: String,
    val objectif: String,
    val distance: String,
    val vague: Vague,
    val etat: String,
    val source: String = "",
    val mdp: String? = null,
    val voie: String? = null,
    val siren: String = "",
    val sas: String? = null,
    val formule: String = "dossard",
    val preinscritLe: Instant? = null,
    val inscritLe: Instant? = null,
    val parrainId: UUID? = null,
    /** Reprise de l'ancien stockage : la référence et les dates d'origine sont gardées. */
    val reference: String? = null,
    val id: UUID? = null,
    val cree: Instant? = null,
    val maj: Instant? = null,
)
