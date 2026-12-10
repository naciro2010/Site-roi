package fr.runoninvest.site.api

import fr.runoninvest.site.Proprietes
import fr.runoninvest.site.billet.Billetterie
import fr.runoninvest.site.securite.GardeFou
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest

/* Qui a le droit de quoi, côté organisation. Deux jetons, en Authorization: Bearer :
   - ROI_ADMIN_TOKEN : tout (dossiers, pièces, règlements, billets, contrôle) ;
   - ROI_CONTROLE_TOKEN : le contrôle des billets au retrait des dossards, rien d'autre.
   Les postes de retrait n'ont donc jamais entre les mains de quoi lire un dossier
   ou émettre un billet. Sans le bon jeton, ces routes répondent 404. */
@Component
class Acces(private val proprietes: Proprietes, private val gardeFou: GardeFou) {

    fun admin(requete: HttpServletRequest) {
        if (!porte(requete, proprietes.adminToken) || gardeFou.tropDEssais(requete, "admin", 120)) throw inconnue(requete)
    }

    fun controle(requete: HttpServletRequest) {
        if (!(porte(requete, proprietes.adminToken) || porte(requete, proprietes.controleToken))) throw inconnue(requete)
    }

    private fun porte(requete: HttpServletRequest, jeton: String): Boolean {
        if (jeton.isEmpty()) return false
        val recu = (requete.getHeader(HttpHeaders.AUTHORIZATION) ?: "").replaceFirst(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")
        return MessageDigest.isEqual(recu.toByteArray(), jeton.toByteArray())
    }

    /** Un mauvais jeton ne s'essaie pas à l'infini. */
    private fun inconnue(requete: HttpServletRequest): ErreurApi {
        gardeFou.tropDEssais(requete, "refus", 30)
        return ErreurApi(HttpStatus.NOT_FOUND, "Route inconnue.")
    }
}

/* Le retrait des dossards : chaque poste lit le QR d'un billet (ou saisit le
   numéro de dossard, pièce d'identité à l'appui) et remet le dossard.
   La réponse est toujours 200 : c'est `resultat` qui dit quoi faire. */
@RestController
class ControleController(private val billetterie: Billetterie, private val acces: Acces, private val gardeFou: GardeFou) {

    @PostMapping("/api/controle")
    fun controle(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any?> {
        acces.controle(requete)
        if (gardeFou.tropDEssais(requete, "controle", 240)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop de lectures. Réessayez dans un instant.")
        val c = billetterie.controle(
            code = texte(corps?.code, 200).ifEmpty { null },
            numero = texte(corps?.numero, 10).toIntOrNull(),
            poste = texte(corps?.poste, 40),
            retrait = vrai(corps?.retrait),
        )
        val t = c.titulaire
        return linkedMapOf(
            "resultat" to c.resultat, "ok" to c.ok, "message" to c.message, "alertes" to c.alertes,
            "billet" to c.billet?.let { b ->
                mapOf(
                    "numero" to b.numero, "distance" to b.distance, "etat" to b.etat, "reference" to b.reference,
                    "retireLe" to b.retireLe?.toString(), "retirePoste" to b.retirePoste,
                )
            },
            // Ce qu'il faut pour vérifier une pièce d'identité et imprimer le dossard, rien de plus.
            "titulaire" to (t?.let { mapOf("prenom" to it.prenom, "nom" to it.nom, "fonction" to it.fonction, "entreprise" to it.entreprise, "formule" to it.formule) }
                ?: c.billet?.let { mapOf("prenom" to it.prenom, "nom" to it.nom) }),
        )
    }

    /** Où en est le retrait : la jauge, les billets émis, les dossards remis. Sert aussi à vérifier le jeton d'un poste. */
    @GetMapping("/api/controle")
    fun etat(requete: HttpServletRequest): Map<String, Any?> {
        acces.controle(requete)
        return billetterie.etat()
    }
}
