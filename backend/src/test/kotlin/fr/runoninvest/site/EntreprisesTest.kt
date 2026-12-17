package fr.runoninvest.site

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/* L'aide à la saisie de l'entreprise : le site interroge l'annuaire public et
   rend cinq propositions ; la préinscription garde le SIREN choisi.

   Un faux annuaire tient le rôle de recherche-entreprises.api.gouv.fr. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.datasource.url=jdbc:postgresql://\${PGHOST:localhost}:\${PGPORT:5432}/\${ROI_TEST_DB:roi_test}"],
)
class EntreprisesTest {

    @LocalServerPort
    private var port: Int = 0

    @Autowired
    private lateinit var jdbc: JdbcClient

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    private fun appel(methode: String, chemin: String, corps: Any? = null, ip: String? = null): HttpResponse<String> {
        val requete = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$chemin"))
            .method(methode, corps?.let { HttpRequest.BodyPublishers.ofString(json.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody())
        if (corps != null) requete.header("Content-Type", "application/json")
        ip?.let { requete.header("X-Forwarded-For", it) }
        return http.send(requete.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun trouve(q: String): JsonNode {
        val r = appel("GET", "/api/entreprises?q=$q")
        assertEquals(200, r.statusCode(), r.body())
        return json.readTree(r.body()).path("entreprises")
    }

    @Test
    fun `un nom rend des propositions - nom, SIREN, ville`() {
        val e = trouve("atelier%20nord")
        // La ligne sans SIREN valable est écartée.
        assertEquals(2, e.size(), e.toString())
        assertEquals("ATELIER NORD", e[0].path("nom").asString())
        assertEquals("123456789", e[0].path("siren").asString())
        assertEquals("LILLE", e[0].path("ville").asString())
        assertEquals("59000", e[0].path("cp").asString())
        assertEquals("62.01Z", e[0].path("naf").asString())
        // Seules les entreprises en activité sont demandées, cinq au plus.
        assertTrue(recues.any { "q=atelier+nord" in it && "etat_administratif=A" in it && "per_page=5" in it }, recues.toString())
    }

    @Test
    fun `la meme recherche n'interroge l'annuaire qu'une fois`() {
        trouve("memoire"); trouve("Memoire"); trouve("%20memoire%20")
        assertEquals(1, recues.count { "q=memoire" in it })
    }

    @Test
    fun `trop court, ou l'annuaire en panne - une liste vide, jamais une erreur`() {
        assertEquals(0, trouve("ab").size())
        assertEquals(0, appel("GET", "/api/entreprises").let { json.readTree(it.body()).path("entreprises").size() })
        assertEquals(0, trouve("panne").size())
        // Une panne n'est pas gardée en mémoire : la recherche suivante réessaie.
        trouve("panne")
        assertEquals(2, recues.count { "q=panne" in it })
    }

    @Test
    fun `les recherches sont comptees par adresse`() {
        val statuts = (1..62).map { appel("GET", "/api/entreprises?q=ab", ip = "10.9.9.9").statusCode() }
        assertEquals(200, statuts.first())
        assertEquals(429, statuts.last())
    }

    @Test
    fun `la preinscription garde le SIREN choisi, et ignore un SIREN mal forme`() {
        fun preinscrit(siren: String): String {
            val email = "siren-${System.nanoTime()}@exemple.fr"
            val r = appel(
                "POST", "/api/preinscription",
                mapOf("prenom" to "Camille", "nom" to "Durand", "email" to email, "fonction" to "DG", "entreprise" to "ATELIER NORD", "siren" to siren, "consent" to true),
            )
            assertEquals(201, r.statusCode(), r.body())
            return jdbc.sql("SELECT siren FROM dossiers WHERE email = ?").param(email).query(String::class.java).single()
        }
        assertEquals("123456789", preinscrit("123 456 789"))
        assertEquals("", preinscrit("12345"))
        assertEquals("", preinscrit("<script>"))
    }

    companion object {
        private val faux: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        private val recues = CopyOnWriteArrayList<String>()

        private const val RESULTATS = """{"results":[
          {"siren":"123456789","nom_complet":"ATELIER NORD","nom_raison_sociale":"ATELIER NORD","activite_principale":"62.01Z","siege":{"code_postal":"59000","libelle_commune":"LILLE"}},
          {"siren":"987654321","nom_complet":"","nom_raison_sociale":"ATELIER DU NORD CONSEIL","activite_principale":"70.22Z","siege":{"code_postal":"75011","libelle_commune":"PARIS"}},
          {"siren":"12","nom_complet":"LIGNE ABIMEE","siege":{}}
        ],"total_results":3,"page":1,"per_page":5,"total_pages":1}"""

        init {
            faux.createContext("/search") { e ->
                val demande = e.requestURI.rawQuery ?: ""
                recues += demande
                val (statut, corps) = if ("q=panne" in demande) 500 to "{}" else 200 to RESULTATS
                val octets = corps.toByteArray()
                e.responseHeaders.add("Content-Type", "application/json")
                e.sendResponseHeaders(statut, octets.size.toLong())
                e.responseBody.use { it.write(octets) }
            }
            faux.start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun proprietes(registre: DynamicPropertyRegistry) {
            registre.add("roi.entreprises.base") { "http://127.0.0.1:${faux.address.port}" }
        }

        @JvmStatic
        @AfterAll
        fun arrete() = faux.stop(0)
    }
}
