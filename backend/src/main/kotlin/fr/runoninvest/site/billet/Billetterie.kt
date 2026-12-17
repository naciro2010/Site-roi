package fr.runoninvest.site.billet

import fr.runoninvest.site.Proprietes
import fr.runoninvest.site.api.ErreurApi
import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.dossier.Pieces
import fr.runoninvest.site.dossier.Referentiel
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

data class Billet(
    val id: UUID,
    val dossierId: UUID?,
    val reference: String,
    val paiementId: UUID,
    /** Le numéro de dossard. */
    val numero: Int,
    val distance: String,
    val alea: String,
    /** emis → retire ; ou annule, remplace, cede */
    val etat: String,
    val prenom: String,
    val nom: String,
    val emisLe: Instant,
    val retireLe: Instant?,
    val retirePoste: String,
    val closLe: Instant?,
    val motif: String,
    val remplacePar: UUID?,
)

data class Paiement(
    val id: UUID, val reference: String, val montant: Int, val moyen: String, val cle: String, val note: String,
    val etat: String, val encaisseLe: Instant, val rembourseLe: Instant?,
)

data class Cession(
    val id: UUID, val billetId: UUID, val cedantId: UUID?, val email: String, val etat: String, val cree: Instant, val expireLe: Instant,
)

/** Ce que rend la lecture d'un billet au retrait des dossards. */
data class Controle(
    /** retire (le dossard vient d'être remis), valable (lecture seule), deja_retire, annule, remplace, cede, perime, invalide, inconnu */
    val resultat: String,
    val message: String,
    val billet: Billet? = null,
    val titulaire: Dossier? = null,
    /** Ce qu'il reste à régulariser avant de remettre le dossard. */
    val alertes: List<String> = emptyList(),
) {
    val ok: Boolean get() = resultat == "retire" || resultat == "valable"
}

/* La billetterie des dossards.

   Les règles qu'elle tient, quoi qu'il arrive autour :
   - un billet n'est émis que pour un dossier validé, contre un règlement enregistré ;
   - un même règlement (sa clé) n'émet qu'un billet, même enregistré deux fois ;
   - un dossier n'a jamais deux billets en cours (index unique en base) ;
   - un numéro de dossard n'est jamais réattribué (séquence + contrainte unique) ;
   - la jauge n'est jamais dépassée (les émissions passent une par une) ;
   - un billet ne se retire qu'une fois, même lu au même instant à deux postes ;
   - le dossard est nominatif : il ne change de mains que par une cession, vers
     une personne dont le dossier a été validé.

   Tout ce qui émet, annule ou transfère un billet prend d'abord le même verrou
   (pg_advisory_xact_lock) : ces opérations sont rares, on les fait une par une.
   Le retrait, lui, doit aller vite : c'est une seule mise à jour conditionnelle. */
@Service
class Billetterie(
    private val jdbc: JdbcClient,
    private val dossiers: DossierRepository,
    private val pieces: Pieces,
    private val codes: Codes,
    private val proprietes: Proprietes,
    private val horloge: Clock,
) {
    /* ------------------------------------------------------------ lectures ---- */

    /** Le billet en cours du dossier (émis ou retiré), s'il en a un. */
    fun enCours(dossierId: UUID): Billet? =
        jdbc.sql("SELECT * FROM billets WHERE dossier_id = ? AND etat IN ('emis', 'retire')").param(dossierId).query(::billet).optional().orElse(null)

    fun parNumero(numero: Int): Billet? =
        jdbc.sql("SELECT * FROM billets WHERE numero = ?").param(numero).query(::billet).optional().orElse(null)

    fun du(dossierId: UUID): List<Billet> =
        jdbc.sql("SELECT * FROM billets WHERE dossier_id = ? ORDER BY emis_le DESC, numero DESC").param(dossierId).query(::billet).list()

    fun tous(): List<Billet> = jdbc.sql("SELECT * FROM billets ORDER BY numero").query(::billet).list()

    fun paiements(dossierId: UUID): List<Paiement> =
        jdbc.sql("SELECT * FROM paiements WHERE dossier_id = ? ORDER BY encaisse_le").param(dossierId).query(::paiement).list()

    fun code(b: Billet): String = codes.code(b.numero, b.alea)

    fun qr(b: Billet): String = codes.qr(code(b))

    /** La cession que ce titulaire a proposée et qui attend encore. */
    fun cessionProposee(billetId: UUID): Cession? =
        jdbc.sql("SELECT * FROM cessions WHERE billet_id = ? AND etat = 'proposee' AND expire_le >= ?")
            .param(billetId).param(sql(horloge.instant())).query(::cession).optional().orElse(null)

    /** Les dossards qu'on propose à cette adresse. */
    fun cessionsPour(email: String): List<Cession> =
        jdbc.sql("SELECT * FROM cessions WHERE email = ? AND etat = 'proposee' AND expire_le >= ? ORDER BY cree")
            .param(email).param(sql(horloge.instant())).query(::cession).list()

    fun billetParId(id: UUID): Billet? =
        jdbc.sql("SELECT * FROM billets WHERE id = ?").param(id).query(::billet).optional().orElse(null)

    /** Où en est la billetterie : la jauge, ce qui est émis, ce qui est retiré, par distance. */
    fun etat(): Map<String, Any?> {
        val parEtat = linkedMapOf<String, Int>()
        val parDistance = linkedMapOf<String, MutableMap<String, Int>>()
        jdbc.sql("SELECT etat, distance, COUNT(*) AS n FROM billets GROUP BY etat, distance ORDER BY etat, distance").query { rs, _ ->
            val etat = rs.getString("etat"); val n = rs.getInt("n")
            parEtat.merge(etat, n, Int::plus)
            if (etat == "emis" || etat == "retire") parDistance.getOrPut(rs.getString("distance")) { linkedMapOf() }.merge(etat, n, Int::plus)
        }.list()
        val enCours = (parEtat["emis"] ?: 0) + (parEtat["retire"] ?: 0)
        return mapOf(
            "jauge" to proprietes.jauge, "enCours" to enCours, "retires" to (parEtat["retire"] ?: 0),
            "restants" to if (proprietes.jauge > 0) (proprietes.jauge - enCours).coerceAtLeast(0) else null,
            "parEtat" to parEtat, "parDistance" to parDistance,
        )
    }

    /* ------------------------------------------------------------ émission ---- */

    /** Enregistre un règlement et émet le billet. Rejouer la même clé rend le même billet. */
    @Transactional
    fun emet(dossierId: UUID, montant: Int, moyen: String, cle: String, note: String = "", acteur: String = Pieces.ORGANISATION): Billet {
        unParUn()
        val d = dossiers.verrouille(dossierId) ?: throw refus(HttpStatus.NOT_FOUND, "Dossier introuvable.")

        // Le même règlement, rejoué (double clic, nouvelle tentative après une coupure) : le billet déjà émis.
        jdbc.sql("SELECT dossier_id FROM paiements WHERE cle = ?").param(cle).query { rs, _ -> rs.getObject(1, UUID::class.java) }.list().firstOrNull()?.let { deja ->
            if (deja != d.id) throw refus(HttpStatus.CONFLICT, "Cette référence de règlement est déjà enregistrée sur un autre dossier.")
            return enCours(d.id) ?: throw refus(HttpStatus.CONFLICT, "Ce règlement a déjà été enregistré, et son billet n'est plus en cours.")
        }
        if (enCours(d.id) != null || d.etat == "paye") throw refus(HttpStatus.CONFLICT, "Ce dossier a déjà son dossard.")
        if (d.etat != "valide") throw refus(HttpStatus.CONFLICT, "Le dossier doit être validé avant d'enregistrer un règlement.")
        if (d.distance !in Referentiel.DISTANCES) throw refus(HttpStatus.CONFLICT, "La distance du dossier est à choisir (5 ou 10 km) avant d'émettre le dossard.")
        placeDisponible()

        val maintenant = horloge.instant()
        val paiementId = UUID.randomUUID()
        jdbc.sql("INSERT INTO paiements (id, dossier_id, reference, montant, moyen, cle, note, encaisse_le) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
            .param(paiementId).param(d.id).param(d.reference).param(montant).param(moyen).param(cle).param(note.take(300)).param(sql(maintenant)).update()
        val b = nouveau(d, paiementId, d.distance, maintenant)
        dossiers.maj(d.id, mapOf("etat" to "paye"))
        // Le dossard est confirmé : les justificatifs n'ont plus de raison d'être gardés.
        pieces.purge(d.id)
        pieces.note(d.id, "paiement", "${euros(montant)} · $moyen", acteur)
        pieces.note(d.id, "billet_emis", "Dossard nº ${b.numero} · ${b.distance} km", acteur)
        return b
    }

    /** Annule le billet (désistement, erreur). Le dossier reste validé : il peut être réglé de nouveau. */
    @Transactional
    fun annule(numero: Int, motif: String, rembourse: Boolean, acteur: String = Pieces.ORGANISATION): Billet {
        unParUn()
        val b = verrouille(numero)
        if (b.etat == "retire") throw refus(HttpStatus.CONFLICT, "Ce dossard a déjà été retiré : il ne s'annule plus.")
        if (b.etat != "emis") throw refus(HttpStatus.CONFLICT, "Ce billet n'est plus en cours.")
        val maintenant = horloge.instant()
        jdbc.sql("UPDATE billets SET etat = 'annule', clos_le = ?, motif = ? WHERE id = ?").param(sql(maintenant)).param(motif.take(300)).param(b.id).update()
        jdbc.sql("UPDATE cessions SET etat = 'annulee', close_le = ? WHERE billet_id = ? AND etat = 'proposee'").param(sql(maintenant)).param(b.id).update()
        if (rembourse) jdbc.sql("UPDATE paiements SET etat = 'rembourse', rembourse_le = ? WHERE id = ?").param(sql(maintenant)).param(b.paiementId).update()
        b.dossierId?.let {
            dossiers.maj(it, mapOf("etat" to "valide"))
            pieces.note(it, "billet_annule", "Dossard nº ${b.numero}" + (if (rembourse) " · remboursé" else "") + (if (motif.isNotBlank()) " · $motif" else ""), acteur)
        }
        return parNumero(numero)!!
    }

    /** Change la distance d'un billet émis : nouveau numéro, nouveau code ; l'ancien billet est clos. */
    @Transactional
    fun changeDistance(numero: Int, distance: String, acteur: String = Pieces.ORGANISATION): Billet {
        unParUn()
        val b = verrouille(numero)
        if (b.etat != "emis") throw refus(HttpStatus.CONFLICT, "Seul un billet émis et non retiré peut changer de distance.")
        if (distance !in Referentiel.DISTANCES) throw refus(HttpStatus.UNPROCESSABLE_ENTITY, "Distance inconnue.")
        if (distance == b.distance) return b
        val d = b.dossierId?.let(dossiers::verrouille) ?: throw refus(HttpStatus.CONFLICT, "Ce billet n'a plus de titulaire.")
        val maintenant = horloge.instant()
        jdbc.sql("UPDATE billets SET etat = 'remplace', clos_le = ?, motif = ? WHERE id = ?")
            .param(sql(maintenant)).param("Changement de distance").param(b.id).update()
        jdbc.sql("UPDATE cessions SET etat = 'annulee', close_le = ? WHERE billet_id = ? AND etat = 'proposee'").param(sql(maintenant)).param(b.id).update()
        dossiers.maj(d.id, mapOf("distance" to distance))
        val neuf = nouveau(d, b.paiementId, distance, maintenant)
        jdbc.sql("UPDATE billets SET remplace_par = ? WHERE id = ?").param(neuf.id).param(b.id).update()
        pieces.note(d.id, "billet_reemis", "Dossard nº ${b.numero} → nº ${neuf.numero} · $distance km", acteur)
        return neuf
    }

    /** Un nouveau code pour le même dossard : l'ancien QR (capture égarée, partagée) est refusé dès maintenant. */
    @Transactional
    fun renouvelleCode(dossierId: UUID, acteur: String = Pieces.TITULAIRE): Billet {
        val b = jdbc.sql("SELECT * FROM billets WHERE dossier_id = ? AND etat = 'emis' FOR UPDATE").param(dossierId).query(::billet).optional().orElse(null)
            ?: throw refus(HttpStatus.CONFLICT, "Aucun billet à renouveler.")
        jdbc.sql("UPDATE billets SET alea = ? WHERE id = ?").param(codes.alea()).param(b.id).update()
        pieces.note(dossierId, "code_renouvele", "Dossard nº ${b.numero}", acteur)
        return parNumero(b.numero)!!
    }

    /** Avant la suppression d'un compte : son billet et ses cessions sont clos. Le numéro n'est pas réattribué. */
    @Transactional
    fun libere(dossierId: UUID) {
        unParUn()
        val maintenant = sql(horloge.instant())
        jdbc.sql("UPDATE cessions SET etat = 'annulee', close_le = ? WHERE etat = 'proposee' AND (cedant_id = ? OR billet_id IN (SELECT id FROM billets WHERE dossier_id = ?))")
            .param(maintenant).param(dossierId).param(dossierId).update()
        jdbc.sql("UPDATE billets SET etat = 'annule', clos_le = ?, motif = 'Compte supprimé' WHERE dossier_id = ? AND etat = 'emis'")
            .param(maintenant).param(dossierId).update()
    }

    /* ------------------------------------------------------------- cession ---- */

    /** Le titulaire désigne la personne qui le remplace. Une nouvelle proposition remplace la précédente. */
    @Transactional
    fun proposeCession(cedant: Dossier, email: String): Cession {
        unParUn()
        val b = jdbc.sql("SELECT * FROM billets WHERE dossier_id = ? AND etat IN ('emis', 'retire') FOR UPDATE").param(cedant.id).query(::billet).optional().orElse(null)
            ?: throw refus(HttpStatus.CONFLICT, "Vous n'avez pas de dossard à céder.")
        if (b.etat == "retire") throw refus(HttpStatus.CONFLICT, "Votre dossard a été retiré : il ne peut plus être cédé.")
        if (email == cedant.email) throw champ("email", "Indiquez l'adresse de la personne qui vous remplace.")
        val maintenant = horloge.instant()
        jdbc.sql("UPDATE cessions SET etat = 'annulee', close_le = ? WHERE billet_id = ? AND etat = 'proposee'").param(sql(maintenant)).param(b.id).update()
        val id = UUID.randomUUID()
        jdbc.sql("INSERT INTO cessions (id, billet_id, cedant_id, email, cree, expire_le) VALUES (?, ?, ?, ?, ?, ?)")
            .param(id).param(b.id).param(cedant.id).param(email).param(sql(maintenant)).param(sql(maintenant.plus(DELAI_CESSION))).update()
        // L'adresse n'est pas écrite en clair dans le journal : il est relu par le titulaire, pas par des tiers, mais reste sobre.
        pieces.note(cedant.id, "cession_proposee", "Dossard nº ${b.numero} · ${masque(email)}")
        return cessionProposee(b.id)!!
    }

    @Transactional
    fun retireCession(cedant: Dossier): Boolean {
        val n = jdbc.sql("UPDATE cessions SET etat = 'annulee', close_le = ? WHERE cedant_id = ? AND etat = 'proposee'")
            .param(sql(horloge.instant())).param(cedant.id).update()
        if (n > 0) pieces.note(cedant.id, "cession_retiree")
        return n > 0
    }

    /** La personne désignée accepte : le billet du cédant est clos, le sien est émis, sous un nouveau numéro. */
    @Transactional
    fun accepteCession(cessionId: UUID, beneficiaireId: UUID): Billet {
        unParUn()
        val c = jdbc.sql("SELECT * FROM cessions WHERE id = ? FOR UPDATE").param(cessionId).query(::cession).optional().orElse(null)
        val maintenant = horloge.instant()
        val beneficiaire = dossiers.verrouille(beneficiaireId) ?: throw refus(HttpStatus.NOT_FOUND, "Dossier introuvable.")
        // Même réponse qu'elle n'existe pas, qu'elle soit destinée à un autre ou qu'elle ait expiré : rien à énumérer.
        if (c == null || c.email != beneficiaire.email || c.etat != "proposee" || c.expireLe.isBefore(maintenant)) {
            throw refus(HttpStatus.NOT_FOUND, "Cette proposition n'existe plus.")
        }
        val ancien = jdbc.sql("SELECT * FROM billets WHERE id = ? FOR UPDATE").param(c.billetId).query(::billet).single()
        if (ancien.etat != "emis") throw refus(HttpStatus.CONFLICT, "Ce dossard n'est plus cessible.")
        if (beneficiaire.etat == "paye" || enCours(beneficiaire.id) != null) throw refus(HttpStatus.CONFLICT, "Vous avez déjà votre dossard.")
        if (beneficiaire.etat != "valide") throw refus(HttpStatus.CONFLICT, "Votre dossier doit d'abord être validé : le dossard vous sera attribué ensuite.")
        if (beneficiaire.distance !in Referentiel.DISTANCES) throw refus(HttpStatus.CONFLICT, "Choisissez d'abord votre distance (5 ou 10 km).")

        jdbc.sql("UPDATE cessions SET etat = 'acceptee', close_le = ? WHERE id = ?").param(sql(maintenant)).param(c.id).update()
        jdbc.sql("UPDATE billets SET etat = 'cede', clos_le = ?, motif = 'Cédé' WHERE id = ?").param(sql(maintenant)).param(ancien.id).update()
        val paiementId = UUID.randomUUID()
        jdbc.sql("INSERT INTO paiements (id, dossier_id, reference, montant, moyen, cle, note, encaisse_le) VALUES (?, ?, ?, 0, 'cession', ?, ?, ?)")
            .param(paiementId).param(beneficiaire.id).param(beneficiaire.reference).param("cession:${c.id}")
            .param("Reprise du dossard nº ${ancien.numero} (${ancien.reference})").param(sql(maintenant)).update()
        val neuf = nouveau(beneficiaire, paiementId, beneficiaire.distance, maintenant)
        jdbc.sql("UPDATE billets SET remplace_par = ? WHERE id = ?").param(neuf.id).param(ancien.id).update()
        dossiers.maj(beneficiaire.id, mapOf("etat" to "paye"))
        pieces.purge(beneficiaire.id)
        pieces.note(beneficiaire.id, "cession_recue", "Dossard nº ${neuf.numero} · ${neuf.distance} km")
        ancien.dossierId?.let {
            dossiers.maj(it, mapOf("etat" to "valide"))
            pieces.note(it, "cession_acceptee", "Dossard nº ${ancien.numero} cédé")
        }
        return neuf
    }

    /* ------------------------------------------------------------- contrôle ---- */

    /** Lit un billet au retrait des dossards, par son code (QR) ou, à défaut, par son numéro.
     *  Avec `retrait`, le dossard est remis : cela ne réussit qu'une fois. */
    fun controle(code: String?, numero: Int?, poste: String, retrait: Boolean): Controle {
        val manuel = code.isNullOrBlank()
        val lu = if (manuel) null else codes.lit(code!!) ?: return consigne(Controle("invalide", "Ce code n'est pas un billet R.O.I."), null, poste, manuel)
        val n = lu?.first ?: numero ?: return consigne(Controle("invalide", "Aucun code ni numéro."), null, poste, manuel)
        var b = parNumero(n) ?: return consigne(Controle("inconnu", "Aucun billet sous le numéro $n."), n, poste, manuel)
        val titulaire = b.dossierId?.let(dossiers::parId)
        fun rend(resultat: String, message: String) =
            consigne(Controle(resultat, message, b, titulaire, if (resultat == "retire" || resultat == "valable" || resultat == "incomplet") alertes(titulaire) else emptyList()), n, poste, manuel)

        if (lu != null && lu.second != b.alea) return rend("perime", "Ce code a été renouvelé par son titulaire : demander le billet à jour.")
        when (b.etat) {
            "annule" -> return rend("annule", "Billet annulé.")
            "remplace" -> return rend("remplace", "Billet remplacé par un autre dossard.")
            "cede" -> return rend("cede", "Dossard cédé : ce billet n'est plus celui du titulaire.")
            "retire" -> return rend("deja_retire", dejaRetire(b))
        }
        if (!retrait) return rend("valable", "Billet valable. Dossard nº ${b.numero}, ${b.distance} km.")
        // Le PPS (ou la licence FFA) est obligatoire : sans lui, le dossard reste au poste.
        if (titulaire != null && !santeEnRegle(titulaire)) return rend("incomplet", "Dossard non remis : $SANS_PPS Le titulaire le renseigne dans son espace, puis le billet se relit.")
        // Deux postes lisent le même billet au même instant : un seul des deux passe.
        val pris = jdbc.sql("UPDATE billets SET etat = 'retire', retire_le = ?, retire_poste = ? WHERE id = ? AND etat = 'emis'")
            .param(sql(horloge.instant())).param(poste.take(40)).param(b.id).update() == 1
        b = parNumero(n)!!
        if (!pris) return rend(if (b.etat == "retire") "deja_retire" else b.etat, if (b.etat == "retire") dejaRetire(b) else "Ce billet n'est plus en cours.")
        b.dossierId?.let { pieces.note(it, "dossard_retire", "Dossard nº ${b.numero}" + (if (poste.isNotBlank()) " · $poste" else ""), Pieces.CONTROLE) }
        return rend("retire", "Dossard nº ${b.numero} remis. ${b.distance} km.")
    }

    /** Ce qu'il manque au dossier pour prendre le départ : dit au poste de retrait, et dans l'espace. */
    fun alertes(d: Dossier?): List<String> {
        if (d == null) return emptyList()
        val a = mutableListOf<String>()
        if (!santeEnRegle(d)) a += SANS_PPS.replaceFirstChar { it.uppercase() }
        if (d.details.urgenceNom.isEmpty() || d.details.urgenceTel.isEmpty()) a += "Contact d'urgence non renseigné."
        if (d.details.naissance == null) a += "Date de naissance non renseignée."
        return a
    }

    /** Le numéro du PPS, ou celui de la licence FFA, est au dossier. */
    fun santeEnRegle(d: Dossier): Boolean = d.details.santeType.isNotEmpty() && d.details.santeNumero.isNotEmpty()

    private fun dejaRetire(b: Billet) =
        "Dossard déjà retiré" + (b.retireLe?.let { " le ${it.atZone(PARIS).format(HEURE)}" } ?: "") + (if (b.retirePoste.isNotBlank()) ", poste ${b.retirePoste}" else "") + "."

    private fun consigne(c: Controle, numero: Int?, poste: String, manuel: Boolean): Controle {
        jdbc.sql("INSERT INTO controles (billet_id, numero, resultat, poste, manuel, cree) VALUES (?, ?, ?, ?, ?, ?)")
            .param(c.billet?.id).param(numero).param(c.resultat).param(poste.take(40)).param(manuel).param(sql(horloge.instant())).update()
        return c
    }

    /* -------------------------------------------------------------- interne ---- */

    /** Les opérations qui émettent, annulent ou transfèrent passent une par une, jusqu'à la fin de la transaction. */
    private fun unParUn() {
        jdbc.sql("SELECT pg_advisory_xact_lock(?)").param(VERROU).query { _, _ -> 0 }.list()
    }

    private fun placeDisponible() {
        if (proprietes.jauge <= 0) return
        val enCours = jdbc.sql("SELECT COUNT(*) FROM billets WHERE etat IN ('emis', 'retire')").query(Int::class.java).single()
        if (enCours >= proprietes.jauge) throw refus(HttpStatus.CONFLICT, "Complet : tous les dossards de l'édition sont attribués.")
    }

    private fun nouveau(d: Dossier, paiementId: UUID, distance: String, maintenant: Instant): Billet {
        val numero = try {
            jdbc.sql("SELECT nextval('dossard_$distance')").query(Int::class.java).single()
        } catch (e: org.springframework.dao.DataAccessException) {
            throw refus(HttpStatus.CONFLICT, "Plus de numéro de dossard disponible pour le $distance km.")
        }
        val id = UUID.randomUUID()
        jdbc.sql("INSERT INTO billets (id, dossier_id, reference, paiement_id, numero, distance, alea, prenom, nom, emis_le) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
            .param(id).param(d.id).param(d.reference).param(paiementId).param(numero).param(distance).param(codes.alea())
            .param(d.prenom).param(d.nom).param(sql(maintenant)).update()
        return parNumero(numero)!!
    }

    private fun verrouille(numero: Int): Billet =
        jdbc.sql("SELECT * FROM billets WHERE numero = ? FOR UPDATE").param(numero).query(::billet).optional().orElse(null)
            ?: throw refus(HttpStatus.NOT_FOUND, "Aucun billet sous ce numéro.")

    private fun refus(statut: HttpStatus, message: String) = ErreurApi(statut, message)

    private fun champ(nom: String, message: String) =
        ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, mapOf("erreur" to message, "champs" to mapOf(nom to message)))

    private fun sql(t: Instant): OffsetDateTime = t.atOffset(ZoneOffset.UTC)

    private fun instant(rs: ResultSet, colonne: String): Instant? = rs.getObject(colonne, OffsetDateTime::class.java)?.toInstant()

    @Suppress("UNUSED_PARAMETER")
    private fun billet(rs: ResultSet, n: Int) = Billet(
        id = rs.getObject("id", UUID::class.java), dossierId = rs.getObject("dossier_id", UUID::class.java),
        reference = rs.getString("reference"), paiementId = rs.getObject("paiement_id", UUID::class.java),
        numero = rs.getInt("numero"), distance = rs.getString("distance"), alea = rs.getString("alea"), etat = rs.getString("etat"),
        prenom = rs.getString("prenom"), nom = rs.getString("nom"), emisLe = instant(rs, "emis_le")!!, retireLe = instant(rs, "retire_le"),
        retirePoste = rs.getString("retire_poste"), closLe = instant(rs, "clos_le"), motif = rs.getString("motif"),
        remplacePar = rs.getObject("remplace_par", UUID::class.java),
    )

    @Suppress("UNUSED_PARAMETER")
    private fun paiement(rs: ResultSet, n: Int) = Paiement(
        id = rs.getObject("id", UUID::class.java), reference = rs.getString("reference"), montant = rs.getInt("montant"),
        moyen = rs.getString("moyen"), cle = rs.getString("cle"), note = rs.getString("note"), etat = rs.getString("etat"),
        encaisseLe = instant(rs, "encaisse_le")!!, rembourseLe = instant(rs, "rembourse_le"),
    )

    @Suppress("UNUSED_PARAMETER")
    private fun cession(rs: ResultSet, n: Int) = Cession(
        id = rs.getObject("id", UUID::class.java), billetId = rs.getObject("billet_id", UUID::class.java),
        cedantId = rs.getObject("cedant_id", UUID::class.java), email = rs.getString("email"), etat = rs.getString("etat"),
        cree = instant(rs, "cree")!!, expireLe = instant(rs, "expire_le")!!,
    )

    companion object {
        private const val VERROU = 730_001L
        const val SANS_PPS = "le PPS (Parcours Prévention Santé) ou la licence FFA manque au dossier."
        val DELAI_CESSION: Duration = Duration.ofDays(7)
        private val PARIS = java.time.ZoneId.of("Europe/Paris")
        private val HEURE = java.time.format.DateTimeFormatter.ofPattern("dd/MM 'à' HH'h'mm")

        fun euros(centimes: Int): String = if (centimes % 100 == 0) "${centimes / 100} €" else "%d,%02d €".format(centimes / 100, centimes % 100)

        /** l••@domaine.fr : assez pour s'y reconnaître, pas assez pour être recopiée. */
        fun masque(email: String): String = email.substringBefore('@').take(1) + "••@" + email.substringAfter('@', "")
    }
}
