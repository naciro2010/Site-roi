package fr.runoninvest.site.api

import fr.runoninvest.site.Proprietes
import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.securite.GardeFou
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Clock
import java.time.LocalDate

/* L'export d'administration. Fermé (404) tant que ROI_ADMIN_TOKEN n'est pas posé.
   Avec le jeton en Authorization: Bearer, rend les préinscriptions et les
   dossiers, en JSON ou en CSV (?format=csv), filtrables par état (?etat=preinscrit). */
@RestController
class AdminController(
    private val dossiers: DossierRepository,
    private val gardeFou: GardeFou,
    private val proprietes: Proprietes,
    private val horloge: Clock,
    private val paiements: Paiements,
) {
    @GetMapping("/api/admin/dossiers")
    fun export(
        @RequestParam(required = false) etat: String?,
        @RequestParam(required = false) format: String?,
        requete: HttpServletRequest,
    ): ResponseEntity<Any> {
        if (!autorise(requete) || gardeFou.tropDEssais(requete, "admin", 30)) throw ErreurApi(HttpStatus.NOT_FOUND, "Route inconnue.")
        // Un règlement simulé se lit dans la colonne « paiement » : il ne vaut pas encaissement.
        val modes = paiements.modes()
        val lignes = dossiers.liste(texte(etat, 20).ifEmpty { null }).map { ligne(it) + ("paiement" to (modes[it.id] ?: "")) }
        if (format == "csv") {
            val csv = "﻿" + (listOf(COLONNES.joinToString(";")) + lignes.map { l -> COLONNES.joinToString(";") { cellule(l[it]) } })
                .joinToString("\r\n") + "\r\n"
            return ResponseEntity.ok()
                .contentType(MediaType("text", "csv", Charsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"roi-dossiers-${LocalDate.now(horloge)}.csv\"")
                .body(csv)
        }
        return ResponseEntity.ok(mapOf("total" to lignes.size, "parEtat" to dossiers.parEtat(), "dossiers" to lignes))
    }

    /** Les signalements envoyés depuis l'app, du plus récent au plus ancien : à lire et à traiter. */
    @GetMapping("/api/admin/signalements")
    fun signalements(requete: HttpServletRequest): Map<String, Any> {
        if (!autorise(requete) || gardeFou.tropDEssais(requete, "admin", 30)) throw ErreurApi(HttpStatus.NOT_FOUND, "Route inconnue.")
        val liste = dossiers.signalements()
        return mapOf("total" to liste.size, "signalements" to liste)
    }

    private fun autorise(requete: HttpServletRequest): Boolean {
        if (proprietes.adminToken.isEmpty()) return false
        val recu = (requete.getHeader(HttpHeaders.AUTHORIZATION) ?: "").replaceFirst(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")
        return MessageDigest.isEqual(recu.toByteArray(), proprietes.adminToken.toByteArray())
    }

    /** Le lien personnel vers l'app : c'est lui qu'on envoie pour y faire entrer un préinscrit. */
    private fun lienApp(d: Dossier): String =
        "${proprietes.appUrl.trimEnd('/')}/?dossier=${url(d.reference)}&email=${url(d.email)}&jeton=${url(d.jeton)}"

    private fun url(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private fun ligne(d: Dossier): Map<String, Any?> = linkedMapOf(
        "reference" to d.reference, "etat" to d.etat, "prenom" to d.prenom, "nom" to d.nom, "email" to d.email,
        "fonction" to d.fonction, "entreprise" to d.entreprise, "profil" to d.profil, "objectif" to d.objectif,
        "distance" to d.distance, "sas" to (d.sas ?: ""), "formule" to d.formule, "vague" to d.vague.nom, "prix" to d.vague.prix,
        "voie" to (d.voie ?: ""), "siren" to d.siren, "source" to d.source,
        "preinscrit_le" to (d.preinscritLe?.toString() ?: ""), "inscrit_le" to (d.inscritLe?.toString() ?: ""),
        "app_le" to (d.appLe?.toString() ?: ""), "code_invitation" to d.codeInvitation,
        "invite" to if (d.parrainId != null) "oui" else "", "lien_app" to lienApp(d),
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
            "formule", "vague", "prix", "voie", "siren", "source", "preinscrit_le", "inscrit_le", "app_le", "code_invitation", "invite", "lien_app", "paiement",
        )
    }
}
