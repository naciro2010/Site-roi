package fr.runoninvest.site.api

import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.dossier.NouveauDossier
import fr.runoninvest.site.dossier.Referentiel
import fr.runoninvest.site.dossier.Referentiel.dansListe
import fr.runoninvest.site.securite.GardeFou
import fr.runoninvest.site.securite.MotsDePasse
import fr.runoninvest.site.securite.Sessions
import fr.runoninvest.site.securite.Sso
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Clock

/* Le compte : créer son dossier, se connecter, le relire, le modifier. */
@RestController
class CompteController(
    private val dossiers: DossierRepository,
    private val sessions: Sessions,
    private val motsDePasse: MotsDePasse,
    private val gardeFou: GardeFou,
    private val horloge: Clock,
    private val sso: Sso,
) {
    @PostMapping("/api/inscription")
    @ResponseStatus(HttpStatus.CREATED)
    fun inscrit(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest, reponse: HttpServletResponse): Map<String, Any> {
        if (gardeFou.tropDEssais(requete, "ecriture", 20)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop de tentatives. Veuillez réessayer dans une minute.")
        /* Connexion unique : l'accès est créé chez Keycloak, la session est déjà
           ouverte, et l'adresse est celle que Keycloak a vérifiée. Aucun mot de
           passe n'est demandé ni gardé ici. */
        val identifie = if (sso.actif) sessions.courant(requete) ?: throw ErreurApi(HttpStatus.UNAUTHORIZED, "Créez d'abord votre accès.") else null
        val s = (corps ?: Saisie()).let { if (identifie != null) it.copy(email = identifie.email) else it }
        val p = Profil(s)
        val mdp = s.mdp ?: ""
        val erreurs = p.erreurs(s, "Votre accord est nécessaire pour poursuivre.")
        if (identifie == null && mdp.length < 8) erreurs["mdp"] = MDP_COURT
        if (erreurs.isNotEmpty()) throw champsARevoir(erreurs)

        val deja = identifie ?: dossiers.parEmail(p.email)
        if (deja != null && deja.aUnCompte) throw dejaInscrit()

        val distance = dansListe(texte(s.distance), Referentiel.DISTANCES, "10")
        val profil = dansListe(s.profil, Referentiel.PROFILS, "autre")
        val voie = dansListe(s.voie, Referentiel.VOIES, "kbis")
        val siren = texte(s.siren, 20).replace(Regex("\\s+"), "")
        val objectif = dansListe(s.objectif, Referentiel.OBJECTIFS, "pairs")
        val formule = dansListe(s.formule, Referentiel.FORMULES, "dossard")
        val maintenant = horloge.instant()

        // Une préinscription devient un dossier : même ligne, même référence, et
        // la vague gardée le jour de la préinscription.
        val d = if (deja != null) {
            dossiers.maj(
                deja.id,
                (if (identifie == null) mapOf<String, Any?>("mdp" to motsDePasse.hache(mdp)) else emptyMap()) + mapOf(
                    "prenom" to p.prenom, "nom" to p.nom, "fonction" to p.fonction,
                    "entreprise" to p.entreprise, "profil" to profil, "voie" to voie, "siren" to siren, "objectif" to objectif,
                    "distance" to distance, "formule" to formule, "etat" to "demande", "inscrit_le" to maintenant,
                ),
            )
        } else {
            try {
                dossiers.cree(
                    NouveauDossier(
                        email = p.email, prenom = p.prenom, nom = p.nom, fonction = p.fonction, entreprise = p.entreprise,
                        profil = profil, objectif = objectif, distance = distance, vague = Referentiel.vagueCourante(horloge),
                        etat = "demande", source = texte(s.source, 80), mdp = motsDePasse.hache(mdp), voie = voie, siren = siren,
                        formule = formule, inscritLe = maintenant,
                    ),
                )
            } catch (e: DuplicateKeyException) {
                throw dejaInscrit()
            }
        }
        sessions.ouvre(requete, reponse, d.id)
        return mapOf("compte" to ComptePublic(d))
    }

    @PostMapping("/api/connexion")
    fun connecte(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest, reponse: HttpServletResponse): Map<String, Any> {
        if (gardeFou.tropDEssais(requete)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop de tentatives. Veuillez réessayer dans une minute.")
        // Avec la connexion unique, il n'y a qu'une porte : Keycloak.
        if (sso.actif) throw ErreurApi(HttpStatus.GONE, "La connexion s'effectue désormais sur la page de connexion sécurisée.")
        val d = dossiers.parEmail(texte(corps?.email, 160).lowercase())
        // Une préinscription n'a pas de mot de passe : elle ne se connecte pas.
        if (d == null || !motsDePasse.verifie(corps?.mdp ?: "", d.mdp)) throw ErreurApi(HttpStatus.UNAUTHORIZED, "Adresse ou mot de passe inconnu.")
        sessions.ouvre(requete, reponse, d.id)
        return mapOf("compte" to ComptePublic(d))
    }

    @PostMapping("/api/deconnexion")
    fun deconnecte(requete: HttpServletRequest, reponse: HttpServletResponse): Map<String, Any> {
        sessions.ferme(requete, reponse)
        // Avec la connexion unique, le navigateur passe ensuite par /api/sso/deconnexion.
        return mapOf("ok" to true, "sso" to sso.actif)
    }

    @GetMapping("/api/moi")
    fun moi(requete: HttpServletRequest): Map<String, Any> =
        mapOf("compte" to ComptePublic(sessions.courant(requete) ?: throw pasDeSession()))

    @PatchMapping("/api/moi")
    fun modifie(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        val c = sessions.courant(requete) ?: throw pasDeSession()
        val s = corps ?: Saisie()
        val m = linkedMapOf<String, Any?>()
        // Un champ vidé garde sa valeur ; une valeur hors liste est ignorée.
        s.prenom?.let { m["prenom"] = texte(it, 60).ifEmpty { c.prenom } }
        s.nom?.let { m["nom"] = texte(it, 60).ifEmpty { c.nom } }
        s.fonction?.let { m["fonction"] = texte(it, 80).ifEmpty { c.fonction } }
        s.entreprise?.let { m["entreprise"] = texte(it, 80).ifEmpty { c.entreprise } }
        s.profil?.let { m["profil"] = dansListe(it, Referentiel.PROFILS, c.profil) }
        s.voie?.let { m["voie"] = dansListe(it, Referentiel.VOIES, c.voie ?: "kbis") }
        s.siren?.let { m["siren"] = texte(it, 20).replace(Regex("\\s+"), "") }
        s.objectif?.let { m["objectif"] = dansListe(it, Referentiel.OBJECTIFS, c.objectif) }
        val distance = s.distance?.let { dansListe(texte(it), Referentiel.DISTANCES, c.distance) }
        distance?.let { m["distance"] = it }
        s.formule?.let { m["formule"] = dansListe(it, Referentiel.FORMULES, c.formule) }
        if (!s.mdp.isNullOrEmpty()) {
            if (s.mdp.length < 8) throw ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, mapOf("erreur" to MDP_COURT, "champs" to mapOf("mdp" to MDP_COURT)))
            m["mdp"] = motsDePasse.hache(s.mdp)
        }
        return mapOf("compte" to ComptePublic(dossiers.maj(c.id, m)))
    }

    private fun pasDeSession() = ErreurApi(HttpStatus.UNAUTHORIZED, "Pas de session.")

    private fun dejaInscrit() = ErreurApi(
        HttpStatus.CONFLICT,
        mapOf("erreur" to "Un compte existe déjà avec cette adresse.", "champs" to mapOf("email" to "Adresse déjà utilisée. Veuillez vous connecter.")),
    )

    private companion object {
        const val MDP_COURT = "Huit caractères au minimum."
    }
}
