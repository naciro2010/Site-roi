package fr.runoninvest.site.entreprises

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/* L'annuaire des entreprises françaises, pour proposer le nom exact et le
   SIREN pendant la saisie. Source : l'API Recherche d'entreprises de l'État
   (recherche-entreprises.api.gouv.fr), ouverte, gratuite, sans clé. Elle
   accepte un nom, un SIREN ou un SIRET.

   Le site y passe par ici plutôt que depuis le navigateur : une seule adresse
   à autoriser, un garde-fou par IP, et des réponses gardées dix minutes pour
   rester loin de sa limite (7 appels par seconde).

   C'est une aide à la saisie : si l'annuaire ne répond pas, la liste est vide
   et le champ se remplit à la main. `roi.entreprises.base` vide la coupe. */
@Component
class Entreprises(@Value("\${roi.entreprises.base:https://recherche-entreprises.api.gouv.fr}") base: String) {
    private val base = base.trim().trimEnd('/')
    private val journal = LoggerFactory.getLogger(javaClass)
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()
    private val json = JsonMapper.builder().build()
    private val memoire = ConcurrentHashMap<String, Pair<Long, List<Map<String, String>>>>()

    val actif: Boolean get() = base.isNotEmpty()

    /** Cinq entreprises en activité au plus : { siren, nom, ville, cp, naf }. */
    fun cherche(demande: String): List<Map<String, String>> {
        val q = demande.trim().replace(Regex("\\s+"), " ").take(80).lowercase()
        if (!actif || q.length < 3) return emptyList()
        val maintenant = System.currentTimeMillis()
        memoire[q]?.takeIf { maintenant - it.first < GARDE }?.let { return it.second }
        val trouvees = try {
            val r = http.send(
                HttpRequest.newBuilder(
                    URI("$base/search?q=${URLEncoder.encode(q, Charsets.UTF_8)}&etat_administratif=A&page=1&per_page=5&limite_matching_etablissements=1&minimal=true&include=siege"),
                ).timeout(Duration.ofSeconds(3)).header("Accept", "application/json").GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            check(r.statusCode() == 200) { "réponse ${r.statusCode()}" }
            json.readTree(r.body()).path("results").mapNotNull { e ->
                val siren = e.path("siren").asString("")
                val nom = e.path("nom_complet").asString("").ifEmpty { e.path("nom_raison_sociale").asString("") }
                if (!SIREN.matches(siren) || nom.isEmpty()) return@mapNotNull null
                val siege = e.path("siege")
                mapOf(
                    "siren" to siren, "nom" to nom.take(120),
                    "ville" to siege.path("libelle_commune").asString("").take(60),
                    "cp" to siege.path("code_postal").asString("").take(5),
                    "naf" to e.path("activite_principale").asString("").take(8),
                )
            }
        } catch (e: Exception) {
            // Une panne de l'annuaire ne doit jamais gêner une préinscription. Elle n'est pas gardée en mémoire.
            journal.warn("Annuaire des entreprises injoignable ({}).", e.message)
            return emptyList()
        }
        if (memoire.size > 2000) memoire.entries.removeIf { maintenant - it.value.first >= GARDE }
        if (memoire.size <= 2000) memoire[q] = maintenant to trouvees
        return trouvees
    }

    companion object {
        private const val GARDE = 10 * 60_000L
        val SIREN = Regex("\\d{9}")
    }
}
