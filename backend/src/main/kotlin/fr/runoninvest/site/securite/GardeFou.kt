package fr.runoninvest.site.securite

import jakarta.servlet.http.HttpServletRequest
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/* Garde-fous par minute et par IP, en mémoire.
   « lecture » : la connexion et les lectures de l'app, un seul compteur pour les deux.
   « ecriture » : les préinscriptions et les inscriptions. « admin » : l'export. */
@Component
class GardeFou {
    private val essais = ConcurrentHashMap<String, MutableList<Long>>()

    fun tropDEssais(requete: HttpServletRequest, seau: String = "lecture", max: Int = 10): Boolean {
        val maintenant = System.currentTimeMillis()
        if (essais.size > 20_000) purge(maintenant)
        var trop = false
        essais.compute("$seau ${ip(requete)}") { _, ancienne ->
            val liste = (ancienne ?: mutableListOf()).apply { removeIf { maintenant - it >= FENETRE } }
            liste.add(maintenant)
            trop = liste.size > max
            liste
        }
        return trop
    }

    /** Derrière le proxy de l'hébergeur, l'adresse du client est la première de X-Forwarded-For. */
    private fun ip(requete: HttpServletRequest): String =
        (requete.getHeader("X-Forwarded-For") ?: requete.remoteAddr ?: "").substringBefore(',').trim()

    // Les compteurs des IP qui ne reviennent pas ne restent pas en mémoire.
    private fun purge(maintenant: Long) {
        essais.entries.removeIf { (_, liste) -> synchronized(liste) { liste.isEmpty() || maintenant - liste.last() >= FENETRE } }
    }

    private companion object {
        const val FENETRE = 60_000L
    }
}
