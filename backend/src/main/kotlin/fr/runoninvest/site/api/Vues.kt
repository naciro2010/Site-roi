package fr.runoninvest.site.api

import fr.runoninvest.site.billet.Billet
import fr.runoninvest.site.billet.Billetterie
import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.dossier.Piece
import fr.runoninvest.site.dossier.Pieces
import org.springframework.stereotype.Component

/* Ce que l'espace et l'administration lisent d'un dossier au-delà de la fiche :
   ce qu'il reste à compléter, les pièces, le journal, le billet, les cessions. */
@Component
class Vues(private val pieces: Pieces, private val billetterie: Billetterie, private val dossiers: DossierRepository) {

    /** Le dossier vu par son titulaire. */
    fun dossier(d: Dossier): Map<String, Any?> {
        val deposees = pieces.du(d.id)
        val billet = billetterie.enCours(d.id)
        return linkedMapOf(
            "completude" to completude(d, deposees),
            "decisionMotif" to d.decisionMotif,
            "pieces" to deposees.map(::piece),
            "depotOuvert" to (d.etat == "demande" || d.etat == "justificatif"),
            "billet" to billet?.let { billet(it, d, avecCode = true) },
            "cession" to billet?.let { b -> billetterie.cessionProposee(b.id)?.let { mapOf("email" to it.email, "expireLe" to it.expireLe.toString()) } },
            "cessionsRecues" to billetterie.cessionsPour(d.email).map { c ->
                val cedant = c.cedantId?.let(dossiers::parId)
                mapOf(
                    "id" to c.id.toString(),
                    // Assez pour reconnaître qui cède, sans rien livrer de plus.
                    "de" to (cedant?.let { "${it.prenom} ${it.nom.take(1)}." } ?: "Un participant"),
                    "expireLe" to c.expireLe.toString(),
                    "possible" to (d.etat == "valide"),
                )
            },
            "paiements" to billetterie.paiements(d.id).map {
                mapOf("montant" to it.montant, "moyen" to it.moyen, "etat" to it.etat, "le" to it.encaisseLe.toString())
            },
            "historique" to pieces.journal(d.id).map { mapOf("type" to it.type, "detail" to it.detail, "acteur" to it.acteur, "le" to it.cree.toString()) },
        )
    }

    fun piece(p: Piece): Map<String, Any?> = linkedMapOf(
        "id" to p.id.toString(), "type" to p.type, "nom" to p.nom, "mime" to p.mime, "taille" to p.taille, "etat" to p.etat,
        "motif" to p.motif, "deposeeLe" to p.deposeeLe.toString(), "supprimee" to (p.purgeeLe != null),
    )

    /** Le code n'est rendu qu'au titulaire : c'est lui, le billet. */
    fun billet(b: Billet, d: Dossier?, avecCode: Boolean): Map<String, Any?> = linkedMapOf(
        "numero" to b.numero, "distance" to b.distance, "etat" to b.etat, "prenom" to b.prenom, "nom" to b.nom, "reference" to b.reference,
        "emisLe" to b.emisLe.toString(), "retireLe" to b.retireLe?.toString(), "retirePoste" to b.retirePoste,
        "closLe" to b.closLe?.toString(), "motif" to b.motif,
        "code" to if (avecCode && b.etat == "emis") billetterie.code(b) else null,
        "alertes" to billetterie.alertes(d),
    )

    /** Ce qu'il reste à compléter, rubrique par rubrique. La facturation est facultative : elle ne compte pas. */
    fun completude(d: Dossier, deposees: List<Piece>): Map<String, Any?> {
        val x = d.details
        fun manque(vararg champs: Pair<String, Boolean>) = champs.filter { !it.second }.map { it.first }
        // Une invitation vaut justificatif ; une pièce refusée ne compte pas ; un dossier validé n'en attend plus.
        val justifie = d.parrainId != null || d.etat == "valide" || d.etat == "paye" || deposees.any { it.etat != "refusee" }
        val rubriques = listOf(
            Triple("identite", "Identité", manque("Date de naissance" to (x.naissance != null), "Catégorie de classement" to x.genre.isNotEmpty(), "Nationalité" to x.nationalite.isNotEmpty())),
            Triple("coordonnees", "Coordonnées", manque("Téléphone" to x.telephone.isNotEmpty(), "Ville" to x.ville.isNotEmpty(), "Pays" to x.pays.isNotEmpty())),
            Triple("activite", "Activité", manque("Fonction" to d.fonction.isNotEmpty(), "Entreprise" to d.entreprise.isNotEmpty(), "Secteur" to x.secteur.isNotEmpty())),
            Triple("justificatif", "Justificatif professionnel", manque("Pièce à déposer" to justifie)),
            Triple("course", "Course", manque("Contact d'urgence" to (x.urgenceNom.isNotEmpty() && x.urgenceTel.isNotEmpty()), "PPS ou licence FFA (obligatoire)" to billetterie.santeEnRegle(d))),
        )
        val total = 12
        val manquants = rubriques.sumOf { it.third.size }
        return mapOf(
            "pourcent" to ((total - manquants) * 100 / total),
            "rubriques" to rubriques.map { mapOf("cle" to it.first, "titre" to it.second, "faite" to it.third.isEmpty(), "manque" to it.third) },
        )
    }
}
