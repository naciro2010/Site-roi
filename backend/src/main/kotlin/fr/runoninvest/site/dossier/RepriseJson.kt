package fr.runoninvest.site.dossier

import fr.runoninvest.site.Proprietes
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.time.Instant
import java.util.UUID

/* Reprise de l'ancien stockage du serveur Node (data/comptes.json).
   Si ROI_REPRISE_JSON désigne un fichier, ses comptes sont insérés au
   démarrage : référence, mot de passe (même format scrypt), vague et dates
   d'origine. Une adresse déjà en base est laissée telle quelle : la reprise
   peut tourner plusieurs fois sans dommage. Les sessions ne sont pas reprises. */
@Component
class RepriseJson(private val proprietes: Proprietes, private val dossiers: DossierRepository) : ApplicationRunner {
    private val journal = LoggerFactory.getLogger(RepriseJson::class.java)

    override fun run(args: ApplicationArguments) {
        if (proprietes.repriseJson.isBlank()) return
        val fichier = File(proprietes.repriseJson)
        if (!fichier.isFile) {
            journal.warn("Reprise : {} est introuvable, rien n'est importé.", fichier)
            return
        }
        var repris = 0
        for (c in JsonMapper.builder().build().readTree(fichier).path("comptes")) {
            val email = c.texte("email").lowercase()
            val reference = c.texte("reference")
            if (email.isEmpty() || reference.isEmpty() || dossiers.parEmail(email) != null) continue
            val cree = c.date("cree")
            val v = c.path("vague")
            dossiers.cree(
                NouveauDossier(
                    id = runCatching { UUID.fromString(c.texte("id")) }.getOrNull(),
                    reference = reference, email = email, mdp = c.texte("mdp").ifEmpty { null },
                    prenom = c.texte("prenom"), nom = c.texte("nom"), fonction = c.texte("fonction"), entreprise = c.texte("entreprise"),
                    profil = Referentiel.dansListe(c.texte("profil"), Referentiel.PROFILS, "autre"),
                    voie = Referentiel.dansListe(c.texte("voie"), Referentiel.VOIES, "kbis"),
                    siren = c.texte("siren"),
                    objectif = Referentiel.dansListe(c.texte("objectif"), Referentiel.OBJECTIFS, "pairs"),
                    distance = Referentiel.dansListe(c.texte("distance"), Referentiel.DISTANCES, "10"),
                    sas = c.texte("sas").ifEmpty { null },
                    formule = Referentiel.dansListe(c.texte("formule"), Referentiel.FORMULES, "dossard"),
                    vague = if (v.isObject) Vague(v.path("code").asString("regulier"), v.path("nom").asString("Régulier"), v.path("prix").asInt(400))
                    else Vague("regulier", "Régulier", 400),
                    etat = Referentiel.dansListe(c.texte("etat"), listOf("demande", "justificatif", "valide", "paye"), "demande"),
                    inscritLe = cree, cree = cree, maj = c.date("maj"),
                ),
            )
            repris++
        }
        dossiers.recaleNumero()
        journal.info("Reprise : {} compte(s) importé(s) depuis {}.", repris, fichier)
    }

    private fun JsonNode.texte(champ: String): String = path(champ).asString("").trim()
    private fun JsonNode.date(champ: String): Instant? = runCatching { Instant.parse(texte(champ)) }.getOrNull()
}
