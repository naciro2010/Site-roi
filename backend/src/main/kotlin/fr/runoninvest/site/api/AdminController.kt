package fr.runoninvest.site.api

import fr.runoninvest.site.Proprietes
import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.billet.Billetterie
import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.dossier.Pieces
import fr.runoninvest.site.dossier.Referentiel
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import java.util.UUID
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URLEncoder
import java.time.Clock
import java.time.LocalDate

/* L'export d'administration. Fermé (404) tant que ROI_ADMIN_TOKEN n'est pas posé.
   Avec le jeton en Authorization: Bearer, rend les préinscriptions et les
   dossiers, en JSON ou en CSV (?format=csv), filtrables par état (?etat=preinscrit).
   C'est aussi là qu'un dossier s'instruit (pièces, décision) et que la
   billetterie s'opère (règlement → billet, annulation, changement de distance). */
@RestController
class AdminController(
    private val dossiers: DossierRepository,
    private val proprietes: Proprietes,
    private val horloge: Clock,
    private val paiements: Paiements,
    private val acces: Acces,
    private val pieces: Pieces,
    private val billetterie: Billetterie,
    private val vues: Vues,
) {
    @GetMapping("/api/admin/dossiers")
    fun export(
        @RequestParam(required = false) etat: String?,
        @RequestParam(required = false) format: String?,
        requete: HttpServletRequest,
    ): ResponseEntity<Any> {
        acces.admin(requete)
        // Un règlement simulé se lit dans la colonne « paiement » : il ne vaut pas encaissement.
        val modes = paiements.modes()
        val dossards = billetterie.tous().filter { it.etat == "emis" || it.etat == "retire" }.associate { it.dossierId to it.numero }
        val lignes = dossiers.liste(texte(etat, 20).ifEmpty { null }).map { ligne(it, dossards[it.id]) + ("paiement" to (modes[it.id] ?: "")) }
        if (format == "csv") return csv("roi-dossiers", COLONNES, lignes)
        return ResponseEntity.ok(mapOf("total" to lignes.size, "parEtat" to dossiers.parEtat(), "dossiers" to lignes))
    }

    /** Les signalements envoyés depuis l'app, du plus récent au plus ancien : à lire et à traiter. */
    @GetMapping("/api/admin/signalements")
    fun signalements(requete: HttpServletRequest): Map<String, Any> {
        acces.admin(requete)
        val liste = dossiers.signalements()
        return mapOf("total" to liste.size, "signalements" to liste)
    }

    /* ---------------------------------------------------- instruire un dossier ---- */

    /** Le dossier entier : la fiche, les détails, les pièces, le billet, les règlements, le journal. */
    @GetMapping("/api/admin/dossiers/{reference}")
    fun dossier(@PathVariable reference: String, requete: HttpServletRequest): Map<String, Any?> {
        acces.admin(requete)
        return fiche(parReference(reference))
    }

    @GetMapping("/api/admin/pieces/{id}")
    fun piece(@PathVariable id: UUID, requete: HttpServletRequest): ResponseEntity<ByteArray> {
        acces.admin(requete)
        val p = pieces.parId(id) ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Pièce introuvable.")
        return DossierController.fichier(p, pieces.contenu(id) ?: throw ErreurApi(HttpStatus.GONE, "Pièce supprimée : le dossard a été émis."))
    }

    /** Accepter ou refuser une pièce. `{ decision: "acceptee" | "refusee", motif? }` */
    @PostMapping("/api/admin/pieces/{id}")
    fun decidePiece(@PathVariable id: UUID, @RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any?> {
        acces.admin(requete)
        val p = pieces.parId(id) ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Pièce introuvable.")
        val decision = corps?.decision.takeIf { it == "acceptee" || it == "refusee" } ?: throw ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, "Décision attendue : acceptee ou refusee.")
        val motif = texte(corps?.motif, 300)
        if (decision == "refusee" && motif.isEmpty()) throw ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, "Un refus se motive : le titulaire lit ce motif dans son espace.")
        pieces.decide(id, decision, motif)
        pieces.note(p.dossierId, if (decision == "acceptee") "piece_acceptee" else "piece_refusee", p.nom + (if (motif.isNotEmpty()) " · $motif" else ""), Pieces.ORGANISATION)
        return fiche(dossiers.parId(p.dossierId)!!)
    }

    /** Statuer sur le dossier. `{ decision: "valide" | "refuse" | "complement", motif? }`
     *  `complement` renvoie le dossier à son titulaire, avec ce qu'il manque. */
    @PostMapping("/api/admin/dossiers/{reference}/decision")
    @Transactional
    fun decide(@PathVariable reference: String, @RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any?> {
        acces.admin(requete)
        val d = dossiers.verrouille(parReference(reference).id)!!
        val motif = texte(corps?.motif, 500)
        if (d.etat == "preinscrit") throw ErreurApi(HttpStatus.CONFLICT, "Ce n'est encore qu'une préinscription : le dossier n'est pas constitué.")
        if (d.etat == "paye") throw ErreurApi(HttpStatus.CONFLICT, "Ce dossier a son dossard : annulez d'abord le billet.")
        val suite = when (corps?.decision) {
            "valide" -> {
                pieces.note(d.id, "dossier_valide", motif, Pieces.ORGANISATION)
                dossiers.maj(d.id, mapOf("etat" to "valide", "decision_motif" to "", "valide_le" to horloge.instant()))
            }
            "refuse", "complement" -> {
                if (motif.isEmpty()) throw ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, "Un motif est attendu : le titulaire le lit dans son espace.")
                val refus = corps.decision == "refuse"
                pieces.note(d.id, if (refus) "dossier_refuse" else "complement_demande", motif, Pieces.ORGANISATION)
                dossiers.maj(d.id, mapOf("etat" to (if (refus) "refuse" else "demande"), "decision_motif" to motif, "valide_le" to null))
            }
            else -> throw ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, "Décision attendue : valide, refuse ou complement.")
        }
        return fiche(suite)
    }

    /* ------------------------------------------------------------ billetterie ---- */

    /** Enregistrer le règlement d'un dossier validé : le billet est émis, avec son numéro de dossard.
     *  `{ cle, moyen?, montant?, note? }` — `cle` est la référence de l'opération (virement, transaction) :
     *  rejouer la même clé rend le même billet. `montant` en euros ; à défaut, le tarif garanti du dossier. */
    @PostMapping("/api/admin/dossiers/{reference}/paiement")
    fun paiement(@PathVariable reference: String, @RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any?> {
        acces.admin(requete)
        val d = parReference(reference)
        val cle = texte(corps?.cle, 120)
        if (cle.isEmpty()) throw ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, "La référence du règlement est attendue (cle) : elle empêche d'émettre deux billets pour un même règlement.")
        val moyen = Referentiel.dansListe(corps?.moyen, Referentiel.MOYENS, "virement")
        val centimes = when (val m = texte(corps?.montant, 12).replace(',', '.')) {
            "" -> if (moyen == "offert") 0 else d.vague.prix * 100
            else -> m.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 && it < 100_000.toBigDecimal() }?.movePointRight(2)?.toInt()
                ?: throw ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, "Montant illisible.")
        }
        billetterie.emet(d.id, centimes, moyen, cle, texte(corps?.note, 300))
        return fiche(dossiers.parId(d.id)!!)
    }

    /** Tous les billets, en JSON ou en CSV (?format=csv) : la liste de secours des postes de retrait. */
    @GetMapping("/api/admin/billets")
    fun billets(@RequestParam(required = false) format: String?, requete: HttpServletRequest): ResponseEntity<Any> {
        acces.admin(requete)
        val titulaires = dossiers.liste().associateBy { it.id }
        val lignes = billetterie.tous().map { b ->
            val t = titulaires[b.dossierId]
            linkedMapOf<String, Any?>(
                "numero" to b.numero, "etat" to b.etat, "distance" to b.distance, "reference" to b.reference,
                "prenom" to (t?.prenom ?: b.prenom), "nom" to (t?.nom ?: b.nom), "fonction" to (t?.fonction ?: ""), "entreprise" to (t?.entreprise ?: ""),
                "formule" to (t?.formule ?: ""), "emis_le" to b.emisLe.toString(), "retire_le" to (b.retireLe?.toString() ?: ""), "retire_poste" to b.retirePoste,
            )
        }
        if (format == "csv") return csv("roi-billets", COLONNES_BILLETS, lignes)
        return ResponseEntity.ok(billetterie.etat() + mapOf("billets" to lignes))
    }

    /** `{ motif, rembourse? }` — le dossier redevient « validé », le numéro n'est pas réattribué. */
    @PostMapping("/api/admin/billets/{numero}/annulation")
    fun annule(@PathVariable numero: Int, @RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any?> {
        acces.admin(requete)
        val motif = texte(corps?.motif, 300)
        if (motif.isEmpty()) throw ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, "Un motif est attendu.")
        val b = billetterie.annule(numero, motif, vrai(corps?.rembourse))
        return mapOf("billet" to vues.billet(b, null, avecCode = false), "dossier" to b.dossierId?.let(dossiers::parId)?.let(::fiche))
    }

    /** `{ distance }` — nouveau numéro de dossard, nouveau code ; l'ancien billet est clos. */
    @PostMapping("/api/admin/billets/{numero}/distance")
    fun distance(@PathVariable numero: Int, @RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any?> {
        acces.admin(requete)
        val b = billetterie.changeDistance(numero, texte(corps?.distance, 4))
        return mapOf("billet" to vues.billet(b, null, avecCode = false), "dossier" to b.dossierId?.let(dossiers::parId)?.let(::fiche))
    }

    private fun parReference(reference: String): Dossier =
        dossiers.parReferenceSeule(texte(reference, 20).uppercase()) ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Aucun dossier sous cette référence.")

    private fun fiche(d: Dossier): Map<String, Any?> = linkedMapOf(
        "compte" to ComptePublic(d), "source" to d.source, "invite" to (d.parrainId != null),
        "preinscritLe" to d.preinscritLe?.toString(), "inscritLe" to d.inscritLe?.toString(), "valideLe" to d.valideLe?.toString(),
        "dossier" to vues.dossier(d).filterKeys { it != "billet" && it != "cessionsRecues" },
        // Tous ses billets, clos compris : jamais le code, qui n'appartient qu'au titulaire.
        "billets" to billetterie.du(d.id).map { vues.billet(it, d, avecCode = false) },
    )

    private fun csv(nom: String, colonnes: List<String>, lignes: List<Map<String, Any?>>): ResponseEntity<Any> = ResponseEntity.ok()
        .contentType(MediaType("text", "csv", Charsets.UTF_8))
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"$nom-${LocalDate.now(horloge)}.csv\"")
        .body("\uFEFF" + (listOf(colonnes.joinToString(";")) + lignes.map { l -> colonnes.joinToString(";") { cellule(l[it]) } }).joinToString("\r\n") + "\r\n")

    /** Le lien personnel vers l'app : c'est lui qu'on envoie pour y faire entrer un préinscrit. */
    private fun lienApp(d: Dossier): String =
        "${proprietes.appUrl.trimEnd('/')}/?dossier=${url(d.reference)}&email=${url(d.email)}&jeton=${url(d.jeton)}"

    private fun url(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private fun ligne(d: Dossier, dossard: Int?): Map<String, Any?> = linkedMapOf(
        "reference" to d.reference, "etat" to d.etat, "prenom" to d.prenom, "nom" to d.nom, "email" to d.email,
        "fonction" to d.fonction, "entreprise" to d.entreprise, "profil" to d.profil, "objectif" to d.objectif,
        "distance" to d.distance, "sas" to (d.sas ?: ""), "formule" to d.formule, "vague" to d.vague.nom, "prix" to d.vague.prix,
        "voie" to (d.voie ?: ""), "siren" to d.siren, "siren_verifie" to (d.sirenVerifieLe?.toString() ?: ""), "repertoire" to d.entrepriseOfficiel, "source" to d.source,
        "preinscrit_le" to (d.preinscritLe?.toString() ?: ""), "inscrit_le" to (d.inscritLe?.toString() ?: ""),
        "app_le" to (d.appLe?.toString() ?: ""), "code_invitation" to d.codeInvitation,
        "invite" to if (d.parrainId != null) "oui" else "", "lien_app" to lienApp(d),
        "dossard" to (dossard?.toString() ?: ""), "telephone" to d.details.telephone, "ville" to d.details.ville, "pays" to d.details.pays,
        "naissance" to (d.details.naissance?.toString() ?: ""), "genre" to d.details.genre, "regime" to d.details.regime,
        "sante" to listOf(d.details.santeType, d.details.santeNumero).filter { it.isNotEmpty() }.joinToString(" "),
        "urgence" to listOf(d.details.urgenceNom, d.details.urgenceTel).filter { it.isNotEmpty() }.joinToString(" · "),
        "facturation" to listOf(d.details.factNom, d.details.factAdresse, d.details.factTva).filter { it.isNotEmpty() }.joinToString(" · "),
    )

    private fun cellule(valeur: Any?): String {
        var s = valeur?.toString() ?: ""
        // Un tableur exécute une cellule qui commence par = + - @ : on la désamorce.
        if (s.isNotEmpty() && s[0] in "=+-@\t\r") s = "'$s"
        return "\"" + s.replace("\"", "\"\"") + "\""
    }

    private companion object {
        val COLONNES = listOf(
            "reference", "etat", "prenom", "nom", "email", "fonction", "entreprise", "profil", "objectif", "distance", "sas",
            "formule", "vague", "prix", "voie", "siren", "siren_verifie", "repertoire", "source", "preinscrit_le", "inscrit_le", "app_le", "code_invitation", "invite", "lien_app",
            "dossard", "telephone", "ville", "pays", "naissance", "genre", "regime", "sante", "urgence", "facturation", "paiement",
        )
        val COLONNES_BILLETS = listOf(
            "numero", "etat", "distance", "reference", "prenom", "nom", "fonction", "entreprise", "formule", "emis_le", "retire_le", "retire_poste",
        )
    }
}
