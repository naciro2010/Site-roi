package fr.runoninvest.site

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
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
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/* La recherche d'entreprise de la préinscription, contre le vrai serveur, un
   vrai PostgreSQL, et un faux répertoire des entreprises tenu par ce test : il
   répond comme recherche-entreprises.api.gouv.fr (mêmes champs), et peut être
   mis en panne pour voir que rien ne bloque. Aucun appel ne sort de la machine.
   Lancer : ./gradlew test */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.datasource.url=jdbc:postgresql://\${PGHOST:localhost}:\${PGPORT:5432}/\${ROI_TEST_DB:roi_test}",
        "roi.admin-token=jeton-admin-de-test",
    ],
)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class EntreprisesTest {

    @LocalServerPort
    private var port: Int = 0

    @Autowired
    private lateinit var jdbc: JdbcClient

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    private fun appel(methode: String, chemin: String, corps: Any? = null, cookie: String? = null, jeton: String? = null, ip: String = "10.7.0.1"): Triple<Int, JsonNode, String?> {
        val requete = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$chemin"))
            .method(methode, corps?.let { HttpRequest.BodyPublishers.ofString(json.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody())
            .header("X-Forwarded-For", ip)
        if (corps != null) requete.header("Content-Type", "application/json")
        cookie?.let { requete.header("Cookie", it) }
        jeton?.let { requete.header("Authorization", "Bearer $it") }
        val r = http.send(requete.build(), HttpResponse.BodyHandlers.ofString())
        return Triple(r.statusCode(), json.readTree(r.body()), r.headers().firstValue("set-cookie").orElse(null)?.substringBefore(';'))
    }

    private fun preinscrit(prenom: String, entreprise: String, siren: String?, ip: String = "10.7.0.1") = appel(
        "POST", "/api/preinscription",
        mapOf("prenom" to prenom, "nom" to "Repertoire", "email" to "${prenom.lowercase()}@entreprises.test", "fonction" to "Gérante",
            "entreprise" to entreprise, "siren" to siren, "consent" to true),
        ip = ip,
    )

    private fun ligne(prenom: String) = jdbc.sql("SELECT siren, siren_verifie_le IS NOT NULL AS verifie, entreprise_officiel FROM dossiers WHERE email = ?")
        .param("${prenom.lowercase()}@entreprises.test").query { rs, _ -> Triple(rs.getString(1), rs.getBoolean(2), rs.getString(3)) }.single()

    @Test @Order(1)
    fun `la recherche rend les entreprises du repertoire`() {
        jdbc.sql("DELETE FROM dossiers WHERE email LIKE '%@entreprises.test'").update()
        enPanne = false
        val (statut, corps) = appel("GET", "/api/entreprises?q=nordwind")
        assertEquals(200, statut)
        assertTrue(corps["disponible"].asBoolean())
        assertEquals(2, corps["entreprises"].size())
        val e = corps["entreprises"][0]
        assertEquals("732829320", e["siren"].asString())
        assertEquals("NORDWIND CONSEIL", e["nom"].asString())
        assertEquals("PARIS", e["ville"].asString())
        assertEquals("75011", e["codePostal"].asString())
        assertEquals("70.22Z", e["activite"].asString())
        assertTrue(e["active"].asBoolean())
        assertFalse(corps["entreprises"][1]["active"].asBoolean(), "une entreprise cessée reste trouvable, et le dit")
        // Rien de plus que ce qui sert à la reconnaître : ni dirigeants, ni adresse complète.
        assertEquals(setOf("siren", "nom", "ville", "codePostal", "cp", "activite", "naf", "active"), e.propertyNames().toSet())
    }

    @Test @Order(2)
    fun `deux lettres ne lancent pas de recherche, et la même recherche ne repart pas au répertoire`() {
        val avant = appels
        assertEquals(0, appel("GET", "/api/entreprises?q=no").second["entreprises"].size())
        assertEquals(0, appel("GET", "/api/entreprises").second["entreprises"].size())
        assertEquals(2, appel("GET", "/api/entreprises?q=NORDWIND").second["entreprises"].size())
        assertEquals(avant, appels, "trop court : pas d'appel ; déjà cherché : la réponse est gardée dix minutes")
    }

    @Test @Order(3)
    fun `la préinscription garde le SIREN choisi, et ce que le répertoire en dit`() {
        val (statut, corps) = preinscrit("Ines", "Nordwind Conseil", "732 829 320")
        assertEquals(201, statut, corps.toString())
        val (siren, verifie, officiel) = ligne("Ines")
        assertEquals("732829320", siren)
        assertTrue(verifie)
        assertEquals("NORDWIND CONSEIL · 75011 PARIS · 70.22Z · en activité", officiel)
        val fiche = appel("GET", "/api/admin/dossiers/${corps["preinscription"]["reference"].asString()}", jeton = "jeton-admin-de-test", ip = "10.7.9.9").second
        assertEquals(officiel, fiche["compte"]["entrepriseVerifiee"].asString(), "l'instruction part de là")
        assertTrue(fiche["dossier"]["historique"].any { it["type"].asString() == "entreprise_verifiee" })
    }

    @Test @Order(4)
    fun `un SIREN faux est refusé, un SIREN absent du répertoire est gardé sans être dit vérifié`() {
        val (faux, corps) = preinscrit("Jade", "Nordwind", "123456789")
        assertEquals(422, faux)
        assertTrue(corps["champs"].has("siren"))
        assertEquals(201, preinscrit("Jade", "Société étrangère", "552100554").first)
        assertEquals(Triple("552100554", false, ""), ligne("Jade"))
        // Sans SIREN, la préinscription passe comme avant : la recherche n'est pas un passage obligé.
        assertEquals(201, preinscrit("Kim", "En nom propre", null).first)
        assertEquals(Triple("", false, ""), ligne("Kim"))
    }

    @Test @Order(5)
    fun `le repertoire en panne ne bloque rien`() {
        enPanne = true
        val (statut, corps) = appel("GET", "/api/entreprises?q=atelier")
        assertEquals(200, statut)
        assertFalse(corps["disponible"].asBoolean())
        assertEquals(0, corps["entreprises"].size())
        assertEquals(201, preinscrit("Lou", "Atelier Lou", "356000000").first)
        assertEquals(Triple("356000000", false, ""), ligne("Lou"))
        enPanne = false
    }

    @Test @Order(6)
    fun `le constat suit le SIREN quand le dossier est ouvert, puis modifié`() {
        // La préinscription d'Ines devient un dossier : le constat de la préinscription est gardé.
        val (statut, corps, cookie) = appel(
            "POST", "/api/inscription",
            mapOf("prenom" to "Ines", "nom" to "Repertoire", "email" to "ines@entreprises.test", "mdp" to "motdepasse1", "fonction" to "Gérante",
                "entreprise" to "Nordwind Conseil", "voie" to "kbis", "siren" to "732829320", "consent" to true),
        )
        assertEquals(201, statut, corps.toString())
        assertEquals("NORDWIND CONSEIL · 75011 PARIS · 70.22Z · en activité", corps["compte"]["entrepriseVerifiee"].asString())
        // Lou ouvre son dossier une fois le répertoire revenu : son SIREN y est cherché.
        val lou = appel(
            "POST", "/api/inscription",
            mapOf("prenom" to "Lou", "nom" to "Repertoire", "email" to "lou@entreprises.test", "mdp" to "motdepasse1", "fonction" to "Gérante",
                "entreprise" to "Atelier Lou", "voie" to "sirene", "siren" to "356000000", "consent" to true),
            ip = "10.7.0.2",
        )
        assertEquals("ATELIER LOU · 69001 LYON · 74.10Z · en activité", lou.second["compte"]["entrepriseVerifiee"].asString())
        // Un autre SIREN : l'ancien constat ne reste pas.
        val autre = appel("PATCH", "/api/moi", mapOf("siren" to "552100554"), cookie)
        assertEquals(200, autre.first)
        assertEquals("", autre.second["compte"]["entrepriseVerifiee"].asString())
        assertEquals(Triple("552100554", false, ""), ligne("Ines"))
        val retour = appel("PATCH", "/api/moi", mapOf("siren" to "732829320"), cookie)
        assertEquals("NORDWIND CONSEIL · 75011 PARIS · 70.22Z · en activité", retour.second["compte"]["entrepriseVerifiee"].asString())
    }

    companion object {
        @Volatile var enPanne = false
        @Volatile var appels = 0

        private fun fiche(siren: String, nom: String, cp: String, ville: String, naf: String, etat: String = "A") =
            """{"siren":"$siren","nom_complet":"$nom","nom_raison_sociale":"$nom","etat_administratif":"$etat","activite_principale":"$naf",""" +
                """"dirigeants":[{"nom":"SECRET","prenoms":"NE DOIT PAS SORTIR"}],"siege":{"siret":"${siren}00017","adresse":"1 RUE DU TEST $cp $ville","code_postal":"$cp","libelle_commune":"$ville"}}"""

        private val REPERTOIRE = listOf(
            fiche("732829320", "NORDWIND CONSEIL", "75011", "PARIS", "70.22Z"),
            fiche("123456782", "NORDWIND ANCIENNE", "33000", "BORDEAUX", "70.22Z", "C"),
            fiche("356000000", "ATELIER LOU", "69001", "LYON", "74.10Z"),
        )

        /** Le faux répertoire : cherche dans le nom ou le SIREN, comme le vrai. */
        private val repertoire: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/search") { echange ->
                appels++
                val q = URLDecoder.decode(echange.requestURI.rawQuery.substringAfter("q=").substringBefore('&'), Charsets.UTF_8).lowercase()
                val corps = (if (enPanne) "{\"erreur\":\"indisponible\"}" else """{"results":[${REPERTOIRE.filter { q in it.lowercase() }.joinToString(",")}],"total_results":0}""").toByteArray()
                echange.responseHeaders.add("Content-Type", "application/json")
                echange.sendResponseHeaders(if (enPanne) 503 else 200, corps.size.toLong())
                echange.responseBody.use { it.write(corps) }
            }
            start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun proprietes(registre: DynamicPropertyRegistry) {
            registre.add("roi.entreprises-url") { "http://127.0.0.1:${repertoire.address.port}" }
        }
    }
}
