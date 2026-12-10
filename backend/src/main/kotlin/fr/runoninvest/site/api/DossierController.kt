package fr.runoninvest.site.api

import fr.runoninvest.site.billet.Billetterie
import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.dossier.Piece
import fr.runoninvest.site.dossier.Pieces
import fr.runoninvest.site.dossier.Referentiel
import fr.runoninvest.site.securite.GardeFou
import fr.runoninvest.site.securite.Sessions
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.util.UUID

/* Le dossier, côté titulaire, sous la session du site : déposer ses pièces,
   relire son billet, renouveler son code, céder son dossard. */
@RestController
class DossierController(
    private val dossiers: DossierRepository,
    private val pieces: Pieces,
    private val billetterie: Billetterie,
    private val sessions: Sessions,
    private val gardeFou: GardeFou,
    private val vues: Vues,
) {
    /* ---------------------------------------------------------------- pièces ---- */

    @PostMapping("/api/moi/pieces")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    fun depose(
        @RequestParam("fichier") fichier: MultipartFile,
        @RequestParam(required = false) type: String?,
        requete: HttpServletRequest,
    ): Map<String, Any> {
        if (gardeFou.tropDEssais(requete, "depot", 12)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop d'envois. Veuillez réessayer dans une minute.")
        // La ligne est verrouillée : deux dépôts simultanés ne passent pas le plafond, ni un dépôt une validation.
        val d = dossiers.verrouille(titulaire(requete).id) ?: throw pasDeSession()
        if (d.etat != "demande" && d.etat != "justificatif") {
            throw ErreurApi(HttpStatus.CONFLICT, if (d.etat == "preinscrit") "Constituez d'abord votre dossier." else "Votre dossier n'attend plus de pièce.")
        }
        val contenu = fichier.bytes
        val mime = Pieces.mime(contenu)
        if (contenu.isEmpty() || contenu.size > Pieces.TAILLE_MAX || mime == null) throw fichierRefuse("Fichier refusé : 5 Mo au maximum, en PDF, JPEG ou PNG.")
        val deja = pieces.du(d.id)
        if (deja.size >= Pieces.NOMBRE_MAX) throw fichierRefuse("Six pièces au plus par dossier : supprimez-en une pour en déposer une autre.")
        val p = pieces.depose(d.id, Referentiel.dansListe(type, Referentiel.PIECES, typeDe(d)), Pieces.nomPropre(fichier.originalFilename), mime, contenu)
        // Le même fichier déposé deux fois (double clic) : un seul est gardé.
        if (deja.any { it.sha256 == p.sha256 && it.etat != "refusee" }) {
            pieces.supprime(p.id)
            throw fichierRefuse("Cette pièce est déjà dans votre dossier.")
        }
        pieces.note(d.id, "piece_deposee", "${LIBELLES[p.type]} · ${p.nom}")
        // La première pièce fait avancer le dossier : il attend maintenant sa validation.
        val suite = if (d.etat == "demande") dossiers.maj(d.id, mapOf("etat" to "justificatif", "decision_motif" to "")) else d
        return mapOf("piece" to vues.piece(p), "compte" to ComptePublic(suite), "dossier" to vues.dossier(suite))
    }

    @GetMapping("/api/moi/pieces/{id}")
    fun lit(@PathVariable id: UUID, requete: HttpServletRequest): ResponseEntity<ByteArray> {
        val d = titulaire(requete)
        val p = pieces.parId(id)?.takeIf { it.dossierId == d.id } ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Pièce introuvable.")
        return fichier(p, pieces.contenu(p.id) ?: throw ErreurApi(HttpStatus.GONE, "Cette pièce a été supprimée, comme prévu une fois le dossard confirmé."))
    }

    @DeleteMapping("/api/moi/pieces/{id}")
    @Transactional
    fun supprime(@PathVariable id: UUID, requete: HttpServletRequest): Map<String, Any> {
        val d = dossiers.verrouille(titulaire(requete).id) ?: throw pasDeSession()
        val p = pieces.parId(id)?.takeIf { it.dossierId == d.id } ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Pièce introuvable.")
        if (d.etat != "demande" && d.etat != "justificatif") throw ErreurApi(HttpStatus.CONFLICT, "Votre dossier est instruit : ses pièces ne se retirent plus.")
        if (p.etat == "acceptee") throw ErreurApi(HttpStatus.CONFLICT, "Cette pièce a été acceptée : elle reste au dossier.")
        pieces.supprime(p.id)
        pieces.note(d.id, "piece_retiree", "${LIBELLES[p.type]} · ${p.nom}")
        // Plus aucune pièce à instruire : le dossier attend de nouveau son justificatif.
        val suite = if (d.etat == "justificatif" && pieces.du(d.id).none { it.etat != "refusee" }) dossiers.maj(d.id, mapOf("etat" to "demande")) else d
        return mapOf("compte" to ComptePublic(suite), "dossier" to vues.dossier(suite))
    }

    /* ---------------------------------------------------------------- billet ---- */

    /** Le QR du billet. Il n'existe que tant que le dossard n'a pas été retiré. */
    @GetMapping("/api/moi/billet/qr.svg")
    fun qr(requete: HttpServletRequest): ResponseEntity<String> {
        val b = billetterie.enCours(titulaire(requete).id)?.takeIf { it.etat == "emis" } ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Aucun billet en cours.")
        return ResponseEntity.ok().contentType(MediaType("image", "svg+xml", Charsets.UTF_8)).body(billetterie.qr(b))
    }

    /** Un nouveau code : l'ancien QR est refusé au contrôle dès maintenant. */
    @PostMapping("/api/moi/billet/code")
    fun renouvelle(requete: HttpServletRequest): Map<String, Any> {
        val d = titulaire(requete)
        if (gardeFou.tropDEssais(requete, "billet", 6)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop de tentatives. Veuillez réessayer dans une minute.")
        billetterie.renouvelleCode(d.id)
        return vue(d)
    }

    /* --------------------------------------------------------------- cession ---- */

    @PostMapping("/api/moi/billet/cession")
    fun cede(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        val d = titulaire(requete)
        if (gardeFou.tropDEssais(requete, "billet", 6)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop de tentatives. Veuillez réessayer dans une minute.")
        val email = texte(corps?.email, 160).lowercase()
        if (!emailValide(email)) throw champsARevoir(mapOf("email" to "Veuillez saisir une adresse e-mail valide."))
        billetterie.proposeCession(d, email)
        return vue(d)
    }

    @DeleteMapping("/api/moi/billet/cession")
    fun retireCession(requete: HttpServletRequest): Map<String, Any> {
        val d = titulaire(requete)
        billetterie.retireCession(d)
        return vue(d)
    }

    @PostMapping("/api/moi/cessions/{id}/acceptation")
    fun accepte(@PathVariable id: UUID, requete: HttpServletRequest): Map<String, Any> {
        val d = titulaire(requete)
        if (gardeFou.tropDEssais(requete, "billet", 6)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop de tentatives. Veuillez réessayer dans une minute.")
        billetterie.accepteCession(id, d.id)
        return vue(d)
    }

    /* --------------------------------------------------------------- interne ---- */

    private fun vue(d: Dossier): Map<String, Any> = dossiers.parId(d.id)!!.let { mapOf("compte" to ComptePublic(it), "dossier" to vues.dossier(it)) }

    private fun titulaire(requete: HttpServletRequest): Dossier = sessions.courant(requete) ?: throw pasDeSession()

    private fun pasDeSession() = ErreurApi(HttpStatus.UNAUTHORIZED, "Pas de session.")

    private fun fichierRefuse(message: String) =
        ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, mapOf("erreur" to message, "champs" to mapOf("fichier" to message)))

    /** À défaut de précision, la pièce est celle de la voie choisie au dossier. */
    private fun typeDe(d: Dossier): String = when (d.voie) { "kbis" -> "kbis"; "sirene" -> "sirene"; "cooptation" -> "attestation"; else -> "autre" }

    companion object {
        val LIBELLES = mapOf("kbis" to "Extrait Kbis", "sirene" to "Avis de situation SIRENE", "attestation" to "Attestation employeur ou parrainage", "autre" to "Autre pièce")

        /** Le fichier, tel qu'il a été déposé. Jamais interprété par le navigateur comme autre chose que ce qu'il est. */
        fun fichier(p: Piece, contenu: ByteArray): ResponseEntity<ByteArray> = ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(p.mime))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(p.nom, Charsets.UTF_8).build().toString())
            .header("Content-Security-Policy", "default-src 'none'; sandbox")
            .body(contenu)
    }
}
