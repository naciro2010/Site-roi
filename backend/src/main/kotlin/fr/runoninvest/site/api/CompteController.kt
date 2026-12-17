package fr.runoninvest.site.api

import fr.runoninvest.site.billet.Billetterie
import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.dossier.Entreprises
import fr.runoninvest.site.dossier.Pieces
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
    private val vues: Vues,
    private val pieces: Pieces,
    private val billetterie: Billetterie,
    private val entreprises: Entreprises,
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
        if (siren.isNotEmpty() && !sirenValide(siren)) throw champsARevoir(mapOf("siren" to SIREN))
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
        pieces.note(d.id, "dossier_ouvert", "Référence ${d.reference} · vague ${d.vague.nom}")
        sessions.ouvre(requete, reponse, d.id)
        // Le SIREN est cherché au répertoire public, sauf s'il l'a déjà été à la préinscription.
        val suite = if (siren.isEmpty() || (deja != null && deja.siren == siren && deja.sirenVerifieLe != null)) d else constate(d, siren)
        return vue(suite)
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
    fun moi(requete: HttpServletRequest): Map<String, Any> = vue(sessions.courant(requete) ?: throw pasDeSession())

    @PatchMapping("/api/moi")
    fun modifie(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        val c = sessions.courant(requete) ?: throw pasDeSession()
        val s = corps ?: Saisie()
        val (m, erreurs) = detailsSaisis(s).let { LinkedHashMap(it.first) to LinkedHashMap(it.second) }
        // Un champ du profil vidé garde sa valeur ; une valeur hors liste est ignorée.
        val prenom = s.prenom?.let { texte(it, 60).ifEmpty { c.prenom } }
        val nom = s.nom?.let { texte(it, 60).ifEmpty { c.nom } }
        // Le dossier est validé au nom d'une personne, et le dossard est nominatif :
        // après la validation, l'identité ne se corrige plus seule. Un dossard change de mains par une cession.
        val fige = c.etat == "valide" || c.etat == "paye"
        if (fige) {
            if (prenom != null && prenom != c.prenom) erreurs["prenom"] = IDENTITE_FIGEE
            if (nom != null && nom != c.nom) erreurs["nom"] = IDENTITE_FIGEE
            if (m.containsKey("naissance") && m["naissance"] != c.details.naissance && c.details.naissance != null) erreurs["naissance"] = IDENTITE_FIGEE
        } else {
            prenom?.let { m["prenom"] = it }
            nom?.let { m["nom"] = it }
            s.voie?.let { m["voie"] = dansListe(it, Referentiel.VOIES, c.voie ?: "kbis") }
        }
        s.fonction?.let { m["fonction"] = texte(it, 80).ifEmpty { c.fonction } }
        s.entreprise?.let { m["entreprise"] = texte(it, 80).ifEmpty { c.entreprise } }
        s.profil?.let { m["profil"] = dansListe(it, Referentiel.PROFILS, c.profil) }
        s.siren?.let {
            val siren = texte(it, 20).replace(Regex("\\s+"), "")
            if (siren.isEmpty() || sirenValide(siren)) m["siren"] = siren else erreurs["siren"] = SIREN
        }
        s.objectif?.let { m["objectif"] = dansListe(it, Referentiel.OBJECTIFS, c.objectif) }
        s.distance?.let { dansListe(texte(it), Referentiel.DISTANCES, c.distance) }?.let { distance ->
            // Le numéro de dossard dit la distance : une fois le billet émis, elle se change avec l'organisation.
            if (distance != c.distance && billetterie.enCours(c.id) != null) erreurs["distance"] = "Votre dossard est émis pour le ${c.distance} km. Pour changer de distance, écrivez à dossiers@runoninvestment.com."
            else m["distance"] = distance
        }
        s.formule?.let { m["formule"] = dansListe(it, Referentiel.FORMULES, c.formule) }
        if (!s.mdp.isNullOrEmpty()) {
            if (s.mdp.length < 8) erreurs["mdp"] = MDP_COURT else m["mdp"] = motsDePasse.hache(s.mdp)
        }
        if (erreurs.isNotEmpty()) throw champsARevoir(erreurs)
        val d = dossiers.maj(c.id, m)
        return vue(if (d.siren != c.siren) constate(d, d.siren) else d)
    }

    /** Le SIREN change : ce que le répertoire public en dit est relu, et l'ancien constat ne reste pas. */
    private fun constate(d: Dossier, siren: String): Dossier {
        val constat = entreprises.constat(siren, horloge.instant())
        (constat["entreprise_officiel"] as String).takeIf { it.isNotEmpty() }?.let { pieces.note(d.id, "entreprise_verifiee", "SIREN $siren · $it") }
        return dossiers.maj(d.id, constat)
    }

    /** La fiche, et tout ce que l'espace affiche autour : complétude, pièces, billet, journal. */
    private fun vue(d: Dossier): Map<String, Any> = mapOf("compte" to ComptePublic(d), "dossier" to vues.dossier(d))

    private fun pasDeSession() = ErreurApi(HttpStatus.UNAUTHORIZED, "Pas de session.")

    private fun dejaInscrit() = ErreurApi(
        HttpStatus.CONFLICT,
        mapOf("erreur" to "Un compte existe déjà avec cette adresse.", "champs" to mapOf("email" to "Adresse déjà utilisée. Veuillez vous connecter.")),
    )

    private companion object {
        const val MDP_COURT = "Huit caractères au minimum."
        const val SIREN = "Ce SIREN n'est pas valide : neuf chiffres, tels qu'ils figurent sur votre Kbis."
        const val IDENTITE_FIGEE = "Votre dossier est validé à ce nom. Pour une correction, écrivez à dossiers@runoninvestment.com."
    }
}
