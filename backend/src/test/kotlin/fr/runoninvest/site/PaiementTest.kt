package fr.runoninvest.site

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.simple.JdbcClient
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/* Le règlement simulé : il ne débite rien, confirme le dossard, et se
   distingue toujours d'un encaissement. Lancer : ./gradlew test */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.datasource.url=jdbc:postgresql://\${PGHOST:localhost}:\${PGPORT:5432}/\${ROI_TEST_DB:roi_test}",
        "roi.admin-token=jeton-admin-paiement",
    ],
)
class PaiementTest {

    @LocalServerPort
    private var port: Int = 0

    @Autowired
    private lateinit var jdbc: JdbcClient

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    private fun appel(methode: String, chemin: String, corps: Any? = null, porteur: String? = null): HttpResponse<String> {
        val requete = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$chemin"))
            .method(methode, corps?.let { HttpRequest.BodyPublishers.ofString(json.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody())
        if (corps != null) requete.header("Content-Type", "application/json")
        porteur?.let { requete.header("Authorization", "Bearer $it") }
        return http.send(requete.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun corps(r: HttpResponse<String>): JsonNode = json.readTree(r.body())

    private class Pre(val jeton: String, val reference: String, val prix: Int)

    private fun preinscrit(): Pre {
        val r = appel(
            "POST", "/api/preinscription",
            mapOf("prenom" to "Camille", "nom" to "Durand", "email" to "paie-${System.nanoTime()}@exemple.fr", "fonction" to "DG", "entreprise" to "Atelier Nord", "consent" to true),
        )
        assertEquals(201, r.statusCode(), r.body())
        val p = corps(r)
        return Pre(p.path("jeton").asString(), p.path("preinscription").path("reference").asString(), p.path("preinscription").path("vague").path("prix").asInt())
    }

    @Test
    fun `le site annonce le mode simulation, et rien n'est regle au depart`() {
        assertEquals("simulation", corps(appel("GET", "/api/sante")).path("paiement").asString())
        val e = corps(appel("GET", "/api/paiement?jeton=${preinscrit().jeton}"))
        assertEquals("simulation", e.path("mode").asString())
        assertTrue(e.path("paiement").isNull)
    }

    @Test
    fun `le reglement simule confirme le dossard, au prix de la vague`() {
        val pre = preinscrit()
        val r = appel("POST", "/api/paiement", mapOf("jeton" to pre.jeton, "moyen" to "applepay"))
        assertEquals(200, r.statusCode(), r.body())
        val recu = corps(r).path("paiement")
        assertTrue(recu.path("reference").asString().matches(Regex("SIM-[A-Z0-9]{8}")), r.body())
        assertEquals("simulation", recu.path("mode").asString())
        assertEquals(true, recu.path("simulation").asBoolean())
        assertEquals("applepay", recu.path("moyen").asString())
        assertEquals(pre.prix, recu.path("montant").asInt())
        // Un règlement simulé ne confirme pas le dossard : l'état du dossier ne bouge pas, aucun billet n'est émis.
        assertEquals("preinscrit", corps(r).path("preinscription").path("etat").asString())
        assertEquals("preinscrit", corps(appel("GET", "/api/onboarding?jeton=${pre.jeton}")).path("onboarding").path("etat").asString())
        assertEquals(0, jdbc.sql("SELECT count(*) FROM billets b JOIN dossiers d ON d.id = b.dossier_id WHERE d.reference = ?").param(pre.reference).query(Int::class.java).single())
        assertEquals(0, jdbc.sql("SELECT count(*) FROM paiements p JOIN dossiers d ON d.id = p.dossier_id WHERE d.reference = ?").param(pre.reference).query(Int::class.java).single())
        assertEquals(recu.path("reference").asString(), corps(appel("GET", "/api/paiement?jeton=${pre.jeton}")).path("paiement").path("reference").asString())
        // L'état d'avant est gardé : on sait d'où venait le dossier.
        assertEquals("preinscrit", jdbc.sql("SELECT etat_avant FROM paiements_simules WHERE reference = ?").param(recu.path("reference").asString()).query(String::class.java).single())
    }

    @Test
    fun `regler deux fois rend le meme recu`() {
        val pre = preinscrit()
        val un = corps(appel("POST", "/api/paiement", mapOf("jeton" to pre.jeton, "moyen" to "paypal"))).path("paiement")
        val deux = appel("POST", "/api/paiement", mapOf("jeton" to pre.jeton, "moyen" to "carte"))
        assertEquals(200, deux.statusCode())
        assertEquals(un.path("reference").asString(), corps(deux).path("paiement").path("reference").asString())
        assertEquals("paypal", corps(deux).path("paiement").path("moyen").asString())
        assertEquals(1, jdbc.sql("SELECT count(*) FROM paiements_simules p JOIN dossiers d ON d.id = p.dossier_id WHERE d.reference = ?").param(pre.reference).query(Int::class.java).single())
    }

    @Test
    fun `sans jeton, sans moyen ou avec un moyen inconnu - refus, et rien n'est regle`() {
        val pre = preinscrit()
        assertEquals(400, appel("POST", "/api/paiement", mapOf("moyen" to "carte")).statusCode())
        assertEquals(404, appel("POST", "/api/paiement", mapOf("jeton" to "x".repeat(32), "moyen" to "carte")).statusCode())
        assertEquals(422, appel("POST", "/api/paiement", mapOf("jeton" to pre.jeton)).statusCode())
        val inconnu = appel("POST", "/api/paiement", mapOf("jeton" to pre.jeton, "moyen" to "virement"))
        assertEquals(422, inconnu.statusCode())
        assertTrue(corps(inconnu).path("champs").has("moyen"))
        assertEquals("preinscrit", corps(appel("GET", "/api/onboarding?jeton=${pre.jeton}")).path("onboarding").path("etat").asString())
    }

    @Test
    fun `aucune donnee de carte n'est acceptee ni gardee`() {
        val pre = preinscrit()
        // Un numéro envoyé par erreur est ignoré : le corps n'a pas de champ pour lui.
        val r = appel("POST", "/api/paiement", mapOf("jeton" to pre.jeton, "moyen" to "carte", "numero" to "4242424242424242", "cvc" to "123"))
        assertEquals(200, r.statusCode(), r.body())
        assertFalse("4242" in r.body())
        val colonnes = jdbc.sql("SELECT column_name FROM information_schema.columns WHERE table_name = 'paiements_simules'").query(String::class.java).list()
        assertEquals(setOf("id", "dossier_id", "reference", "mode", "moyen", "montant", "etat_avant", "cree"), colonnes.toSet())
    }

    @Test
    fun `l'export d'administration distingue un reglement simule`() {
        val regle = preinscrit()
        val pas = preinscrit()
        appel("POST", "/api/paiement", mapOf("jeton" to regle.jeton, "moyen" to "googlepay"))
        val lignes = corps(appel("GET", "/api/admin/dossiers", porteur = "jeton-admin-paiement")).path("dossiers")
        fun ligne(ref: String) = lignes.first { it.path("reference").asString() == ref }
        assertEquals("simulation", ligne(regle.reference).path("paiement").asString())
        assertEquals("preinscrit", ligne(regle.reference).path("etat").asString())
        assertEquals("", ligne(pas.reference).path("paiement").asString())
        val csv = appel("GET", "/api/admin/dossiers?format=csv", porteur = "jeton-admin-paiement").body()
        assertTrue(csv.lineSequence().first().endsWith(";paiement"), csv.lineSequence().first())
    }
}

/* Le mode « ferme » : le jour où un vrai encaissement est branché, plus aucun
   dossard ne se confirme sans payer. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.datasource.url=jdbc:postgresql://\${PGHOST:localhost}:\${PGPORT:5432}/\${ROI_TEST_DB:roi_test}",
        "roi.paiement.mode=ferme",
    ],
)
class PaiementFermeTest {

    @LocalServerPort
    private var port: Int = 0

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    private fun appel(methode: String, chemin: String, corps: Any? = null): HttpResponse<String> {
        val requete = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$chemin"))
            .method(methode, corps?.let { HttpRequest.BodyPublishers.ofString(json.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody())
        if (corps != null) requete.header("Content-Type", "application/json")
        return http.send(requete.build(), HttpResponse.BodyHandlers.ofString())
    }

    @Test
    fun `ferme - le reglement simule est refuse et le dossier ne bouge pas`() {
        assertEquals("ferme", json.readTree(appel("GET", "/api/sante").body()).path("paiement").asString())
        val pre = appel(
            "POST", "/api/preinscription",
            mapOf("prenom" to "Camille", "nom" to "Durand", "email" to "ferme-${System.nanoTime()}@exemple.fr", "fonction" to "DG", "entreprise" to "Atelier Nord", "consent" to true),
        )
        val jeton = json.readTree(pre.body()).path("jeton").asString()
        assertEquals(503, appel("POST", "/api/paiement", mapOf("jeton" to jeton, "moyen" to "carte")).statusCode())
        assertEquals("preinscrit", json.readTree(appel("GET", "/api/onboarding?jeton=$jeton").body()).path("onboarding").path("etat").asString())
    }
}
