package fr.runoninvest.site.dossier

import fr.runoninvest.site.Proprietes
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/** Une entreprise telle que le répertoire public la publie. Rien de plus que ce qui sert à la reconnaître. */
data class Entreprise(
    val siren: String,
    val nom: String,
    val ville: String,
    val codePostal: String,
    /** Code NAF de l'activité principale, ex. 62.01Z. */
    val activite: String,
    /** En activité (état administratif « A ») ; une entreprise cessée reste trouvable. */
    val active: Boolean,
) {
    /** Une ligne lisible, gardée au dossier : « DOCTOLIB · 92300 LEVALLOIS-PERRET · 62.01Z · en activité ». */
    fun resume(): String = listOf(nom, "$codePostal $ville".trim(), activite, if (active) "en activité" else "cessée").filter { it.isNotEmpty() }.joinToString(" · ")
}

/* La recherche d'entreprises, par l'API publique de l'État
   (https://recherche-entreprises.api.gouv.fr — ouverte, sans clé, données
   SIRENE et RNE). Le navigateur ne l'appelle pas lui-même : il passe par
   GET /api/entreprises, pour que l'adresse du visiteur ne parte pas chez un
   tiers, que le débit soit tenu, et que le serveur vérifie lui-même le SIREN
   qu'on lui envoie.

   Elle n'est jamais un passage obligé : si l'API ne répond pas, la recherche
   rend une liste vide, la vérification rend `null`, et le formulaire continue
   en saisie libre. */
@Component
class Entreprises(private val proprietes: Proprietes) {

    private val journal = LoggerFactory.getLogger(javaClass)
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(DELAI).build()
    private val json = JsonMapper.builder().build()
    private val memoire = ConcurrentHashMap<String, Pair<Long, List<Entreprise>>>()

    val active: Boolean get() = proprietes.entreprisesUrl.isNotBlank()

    /** Les entreprises qui répondent à ces mots (dénomination, dirigeant, adresse) ou à ce SIREN. `null` : l'API n'a pas répondu. */
    fun cherche(q: String, max: Int = 6): List<Entreprise>? {
        val termes = q.trim().replace(Regex("\\s+"), " ").take(80)
        if (!active || termes.length < 3) return emptyList()
        val cle = termes.lowercase()
        val maintenant = System.currentTimeMillis()
        memoire[cle]?.takeIf { maintenant - it.first < DUREE_MEMOIRE }?.let { return it.second.take(max) }
        return try {
            val adresse = "${proprietes.entreprisesUrl.trimEnd('/')}/search?q=${URLEncoder.encode(termes, Charsets.UTF_8)}&per_page=10&page=1"
            val requete = HttpRequest.newBuilder(URI(adresse)).timeout(DELAI).header("Accept", "application/json").GET().build()
            val reponse = http.send(requete, HttpResponse.BodyHandlers.ofString())
            if (reponse.statusCode() != 200) {
                journal.warn("Recherche d'entreprises : réponse {}.", reponse.statusCode())
                return null
            }
            val trouvees = json.readTree(reponse.body()).path("results").mapNotNull(::entreprise)
            if (memoire.size > 2_000) memoire.clear()
            memoire[cle] = maintenant to trouvees
            trouvees.take(max)
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            journal.warn("Recherche d'entreprises indisponible ({}).", e.toString())
            null
        }
    }

    /** L'entreprise de ce SIREN, telle que publiée ; `null` si elle est introuvable ou si l'API n'a pas répondu. */
    fun parSiren(siren: String): Entreprise? = cherche(siren.take(9))?.firstOrNull { it.siren == siren.take(9) }

    /** Ce que le dossier garde d'un SIREN : la date et la fiche publiée s'il est au répertoire, rien sinon. */
    fun constat(siren: String, maintenant: java.time.Instant): Map<String, Any?> {
        val e = if (siren.isEmpty()) null else parSiren(siren)
        return mapOf("siren_verifie_le" to e?.let { maintenant }, "entreprise_officiel" to (e?.resume() ?: ""))
    }

    private fun entreprise(n: JsonNode): Entreprise? {
        val siren = n.path("siren").asString("")
        val nom = n.path("nom_complet").asString("").ifEmpty { n.path("nom_raison_sociale").asString("") }
        if (!Regex("^\\d{9}$").matches(siren) || nom.isEmpty()) return null
        val siege = n.path("siege")
        return Entreprise(
            siren = siren, nom = nom.take(120),
            ville = siege.path("libelle_commune").asString("").take(80),
            codePostal = siege.path("code_postal").asString("").take(12),
            activite = n.path("activite_principale").asString("").take(10),
            active = n.path("etat_administratif").asString("") == "A",
        )
    }

    private companion object {
        val DELAI: Duration = Duration.ofSeconds(3)
        const val DUREE_MEMOIRE = 10 * 60_000L
    }
}
