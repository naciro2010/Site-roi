package fr.runoninvest.site.api

import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.dossier.NouveauDossier
import fr.runoninvest.site.dossier.Referentiel
import fr.runoninvest.site.dossier.Referentiel.dansListe
import fr.runoninvest.site.securite.GardeFou
import fr.runoninvest.site.securite.Sso
import jakarta.servlet.http.HttpServletRequest
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Clock

@RestController
class PreinscriptionController(
    private val dossiers: DossierRepository,
    private val gardeFou: GardeFou,
    private val horloge: Clock,
    private val sso: Sso,
    private val strava: fr.runoninvest.site.strava.Strava,
    private val paiements: Paiements,
) {
    @GetMapping("/api/sante")
    fun sante(): Map<String, Any> {
        val sante = mutableMapOf<String, Any>("ok" to true, "vague" to Referentiel.vagueCourante(horloge), "sso" to sso.actif)
        // Rien de secret : où l'application doit envoyer se connecter, et sous quel client public.
        if (sso.actif) sante["oidc"] = mapOf("issuer" to sso.issuer, "client" to sso.clientApp)
        sante["strava"] = strava.actif
        sante["paiement"] = if (paiements.simulation) "simulation" else "ferme"
        return sante
    }

    /* La préinscription : une minute, sans mot de passe ni paiement. Elle crée la
       ligne en base, attribue la référence et garde la vague du jour. La réponse
       porte le jeton d'onboarding : c'est le seul moment où il est remis. */
    @PostMapping("/api/preinscription")
    @ResponseStatus(HttpStatus.CREATED)
    fun preinscrit(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        if (gardeFou.tropDEssais(requete, "ecriture", 20)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop de tentatives. Veuillez réessayer dans une minute.")
        val s = corps ?: Saisie()
        val p = Profil(s)
        val erreurs = p.erreurs(s, "Votre accord est nécessaire pour poursuivre.")
        if (erreurs.isNotEmpty()) throw champsARevoir(erreurs)

        // Sur invitation : le code doit être celui d'un membre. L'invitation vaut cooptation.
        val code = codeInvitation(s.invitation)
        val parrain = if (code.isEmpty()) null else dossiers.parCodeInvitation(code)
            ?: throw champsARevoir(mapOf("invitation" to "Ce code d'invitation n'existe pas."))

        dossiers.parEmail(p.email)?.let { throw dejaLa(it.aUnCompte) }
        val maintenant = horloge.instant()
        val d = try {
            dossiers.cree(
                NouveauDossier(
                    email = p.email, prenom = p.prenom, nom = p.nom, fonction = p.fonction, entreprise = p.entreprise,
                    profil = dansListe(s.profil, Referentiel.PROFILS, "autre"),
                    objectif = dansListe(s.objectif, Referentiel.OBJECTIFS, "pairs"),
                    distance = dansListe(texte(s.distance), Referentiel.DISTANCES, "10"),
                    vague = Referentiel.vagueCourante(horloge),
                    etat = "preinscrit",
                    source = texte(s.source, 80).ifEmpty { if (parrain != null) "invitation" else "" },
                    preinscritLe = maintenant,
                    parrainId = parrain?.id,
                    voie = if (parrain != null) "cooptation" else null,
                    // Choisie dans l'annuaire : son SIREN suit, et accélérera l'instruction du dossier.
                    siren = texte(s.siren, 20).replace(Regex("\\s+"), "").takeIf { fr.runoninvest.site.entreprises.Entreprises.SIREN.matches(it) } ?: "",
                ),
            )
        } catch (e: DuplicateKeyException) {
            // Deux envois au même instant : la contrainte UNIQUE a tranché.
            throw dejaLa(false)
        }
        return mapOf("preinscription" to OnboardingPublic(d, parrain), "jeton" to d.jeton)
    }

    // Rien n'est modifié ni renvoyé : seule la personne qui a le jeton relit sa préinscription.
    private fun dejaLa(compte: Boolean) = ErreurApi(
        HttpStatus.CONFLICT,
        if (compte) mapOf("erreur" to "Un dossier existe déjà avec cette adresse.", "champs" to mapOf("email" to "Adresse déjà inscrite. Veuillez vous connecter."), "compte" to true)
        else mapOf("erreur" to "Cette adresse est déjà préinscrite.", "champs" to mapOf("email" to "Adresse déjà préinscrite : votre tarif est garanti."), "compte" to false),
    )
}
