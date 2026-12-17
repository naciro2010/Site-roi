package fr.runoninvest.site

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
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
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/* Le lien avec Strava, de bout en bout : l'accord, l'échange du code, la
   lecture des sorties, le jeton qui expire, l'accord retiré.

   Un faux Strava tient le rôle du vrai : il rend des jetons et une liste
   d'activités, et note ce qu'on lui envoie. Lancer : ./gradlew test */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.datasource.url=jdbc:postgresql://\${PGHOST:localhost}:\${PGPORT:5432}/\${ROI_TEST_DB:roi_test}",
        "roi.strava.client-id=4242",
        "roi.strava.client-secret=secret-strava-de-test",
        "roi.site-url=https://site.exemple",
        "roi.app-url=https://app.exemple",
    ],
)
class StravaTest {

    @LocalServerPort
    private var port: Int = 0

    private val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val json = JsonMapper.builder().build()

    private fun appel(methode: String, chemin: String, corps: Any? = null): HttpResponse<String> {
        val requete = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$chemin"))
            .method(methode, corps?.let { HttpRequest.BodyPublishers.ofString(json.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody())
        if (corps != null) requete.header("Content-Type", "application/json")
        return http.send(requete.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun corps(r: HttpResponse<String>): JsonNode = json.readTree(r.body())

    private fun preinscrit(): String {
        val r = appel(
            "POST", "/api/preinscription",
            mapOf("prenom" to "Camille", "nom" to "Durand", "email" to "strava-${System.nanoTime()}@exemple.fr", "fonction" to "DG", "entreprise" to "Atelier Nord", "objectif" to "pairs", "distance" to "10", "consent" to true),
        )
        assertEquals(201, r.statusCode(), r.body())
        return corps(r).path("jeton").asString()
    }

    private fun params(url: String): Map<String, String> = url.substringAfter('?').split('&').associate {
        URLDecoder.decode(it.substringBefore('='), Charsets.UTF_8) to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8)
    }

    /** L'adresse de la page d'accord, telle que l'app la reçoit. */
    private fun depart(jeton: String, retour: String? = null): Map<String, String> {
        val r = appel("POST", "/api/app/strava/depart", mapOf("jeton" to jeton, "retour" to retour))
        assertEquals(200, r.statusCode(), r.body())
        val url = corps(r).path("url").asString()
        assertTrue(url.startsWith("$strava/oauth/authorize?"), url)
        return params(url)
    }

    private fun relie(jeton: String, retour: String? = null): String {
        val state = depart(jeton, retour).getValue("state")
        val r = appel("GET", "/api/strava/retour?code=code-ok&scope=read,activity:read&state=$state")
        assertEquals(302, r.statusCode())
        return r.headers().firstValue("location").orElse("")
    }

    @Test
    fun `le site annonce Strava, et le membre n'est pas encore relie`() {
        assertEquals(true, corps(appel("GET", "/api/sante")).path("strava").asBoolean())
        val etat = corps(appel("GET", "/api/app/strava?jeton=${preinscrit()}")).path("strava")
        assertEquals(true, etat.path("disponible").asBoolean())
        assertEquals(false, etat.path("connecte").asBoolean())
        assertEquals(400, appel("GET", "/api/app/strava").statusCode())
        assertEquals(404, appel("GET", "/api/app/strava/sorties?jeton=" + "x".repeat(32)).statusCode())
    }

    @Test
    fun `la page d'accord ne demande que la lecture des activites`() {
        val p = depart(preinscrit())
        assertEquals("4242", p["client_id"])
        assertEquals("activity:read", p["scope"])
        assertEquals("code", p["response_type"])
        assertEquals("https://site.exemple/api/strava/retour", p["redirect_uri"])
    }

    @Test
    fun `l'accord relie le membre, et ses courses reviennent`() {
        val jeton = preinscrit()
        assertEquals("https://site.exemple/app/?strava=ok", relie(jeton))
        assertTrue(recus.any { "code=code-ok" in it && "client_secret=secret-strava-de-test" in it && "grant_type=authorization_code" in it })
        assertEquals(true, corps(appel("GET", "/api/app/strava?jeton=$jeton")).path("strava").path("connecte").asBoolean())

        val r = appel("GET", "/api/app/strava/sorties?jeton=$jeton")
        assertEquals(200, r.statusCode(), r.body())
        val sorties = corps(r).path("sorties")
        // Le vélo et la course de 200 m ne comptent pas ; la plus récente d'abord.
        assertEquals(2, sorties.size(), r.body())
        assertEquals("102", sorties[0].path("id").asString())
        assertEquals("2026-12-12", sorties[0].path("date").asString())
        assertEquals("09:30", sorties[0].path("heure").asString())
        assertEquals(12.35, sorties[0].path("km").asDouble())
        assertEquals(4200, sorties[0].path("sec").asInt())
        assertEquals(3, sorties[0].path("avec").asInt())
        assertEquals(0, sorties[1].path("avec").asInt())
        // Aucun jeton Strava ne sort du backend.
        assertFalse("acces-" in r.body() || "rafraichi-" in r.body())
    }

    @Test
    fun `le retour ne ramene que vers l'app`() {
        assertEquals("roi://entrer?strava=ok", relie(preinscrit(), "app"))
        assertEquals("https://app.exemple/?strava=ok", relie(preinscrit(), "https://app.exemple/?x=1#y"))
        assertEquals("http://localhost:5173/?strava=ok", relie(preinscrit(), "http://localhost:5173/"))
        assertEquals("https://site.exemple/app/?strava=ok", relie(preinscrit(), "https://ailleurs.exemple/piege"))
        assertEquals("https://site.exemple/app/?strava=ok", relie(preinscrit(), "https://app.exemple.ailleurs.fr/"))
    }

    @Test
    fun `un refus, un accord partiel ou un etat falsifie ne relient rien`() {
        val jeton = preinscrit()
        val state = depart(jeton).getValue("state")
        fun retour(suite: String) = appel("GET", "/api/strava/retour?$suite").headers().firstValue("location").orElse("")
        assertEquals("https://site.exemple/app/?strava=refus", retour("error=access_denied&state=$state"))
        assertEquals("https://site.exemple/app/?strava=refus", retour("code=code-ok&scope=read&state=$state"))
        assertEquals("https://site.exemple/app/?strava=erreur", retour("code=code-ok&scope=activity:read&state=${state.dropLast(3)}AAA"))
        assertEquals("https://site.exemple/app/?strava=erreur", retour("code=code-ok&scope=activity:read"))
        // Un code que Strava refuse.
        assertEquals("https://site.exemple/app/?strava=erreur", retour("code=code-faux&scope=activity:read&state=$state"))
        assertEquals(false, corps(appel("GET", "/api/app/strava?jeton=$jeton")).path("strava").path("connecte").asBoolean())
        assertEquals(409, appel("GET", "/api/app/strava/sorties?jeton=$jeton").statusCode())
    }

    @Test
    fun `un jeton expire est rafraichi avant de lire`() {
        val jeton = preinscrit()
        val state = depart(jeton).getValue("state")
        appel("GET", "/api/strava/retour?code=code-court&scope=activity:read&state=$state")
        assertEquals(200, appel("GET", "/api/app/strava/sorties?jeton=$jeton").statusCode())
        assertTrue(recus.any { "grant_type=refresh_token" in it && "refresh_token=rafraichi-1" in it })
        assertTrue("Bearer acces-2" in recus)
    }

    @Test
    fun `l'accord retire chez Strava delie le membre`() {
        val jeton = preinscrit()
        val state = depart(jeton).getValue("state")
        appel("GET", "/api/strava/retour?code=code-retire&scope=activity:read&state=$state")
        assertEquals(409, appel("GET", "/api/app/strava/sorties?jeton=$jeton").statusCode())
        assertEquals(false, corps(appel("GET", "/api/app/strava?jeton=$jeton")).path("strava").path("connecte").asBoolean())
    }

    @Test
    fun `la deconnexion retire l'accord et oublie les jetons`() {
        val jeton = preinscrit()
        relie(jeton)
        assertEquals(200, appel("POST", "/api/app/strava/deconnexion", mapOf("jeton" to jeton)).statusCode())
        assertTrue(recus.any { it.startsWith("deauthorize access_token=acces-1") })
        assertEquals(false, corps(appel("GET", "/api/app/strava?jeton=$jeton")).path("strava").path("connecte").asBoolean())
        // Déconnecter deux fois ne casse rien.
        assertEquals(200, appel("POST", "/api/app/strava/deconnexion", mapOf("jeton" to jeton)).statusCode())
    }

    companion object {
        private val faux: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        private val strava get() = "http://127.0.0.1:${faux.address.port}"

        /** Ce que le faux Strava a reçu : corps des POST, en-têtes Authorization des GET. */
        private val recus = CopyOnWriteArrayList<String>()

        private const val ACTIVITES = """[
          {"id":101,"name":"Footing du matin","type":"Run","sport_type":"Run","distance":8012.4,"moving_time":2700,"start_date_local":"2026-12-10T07:05:00Z","athlete_count":1},
          {"id":102,"name":"Sortie du club","type":"Run","sport_type":"TrailRun","distance":12349.0,"moving_time":4200,"start_date_local":"2026-12-12T09:30:00Z","athlete_count":4},
          {"id":103,"name":"Vélo","type":"Ride","sport_type":"Ride","distance":40000,"moving_time":5400,"start_date_local":"2026-12-13T10:00:00Z","athlete_count":2},
          {"id":104,"name":"Montre lancée par erreur","type":"Run","sport_type":"Run","distance":200,"moving_time":90,"start_date_local":"2026-12-14T10:00:00Z","athlete_count":1}
        ]"""

        init {
            fun repond(e: com.sun.net.httpserver.HttpExchange, statut: Int, corps: String) {
                val octets = corps.toByteArray()
                e.responseHeaders.add("Content-Type", "application/json")
                e.sendResponseHeaders(statut, octets.size.toLong())
                e.responseBody.use { it.write(octets) }
            }
            val loin = System.currentTimeMillis() / 1000 + 6 * 3600
            faux.createContext("/oauth/token") { e ->
                val corps = String(e.requestBody.readAllBytes())
                recus += corps
                when {
                    "grant_type=refresh_token" in corps ->
                        repond(e, 200, """{"access_token":"acces-2","refresh_token":"rafraichi-2","expires_at":$loin}""")
                    "code=code-ok" in corps ->
                        repond(e, 200, """{"access_token":"acces-1","refresh_token":"rafraichi-1","expires_at":$loin,"athlete":{"id":77}}""")
                    // Un jeton déjà expiré : la première lecture doit le rafraîchir.
                    "code=code-court" in corps ->
                        repond(e, 200, """{"access_token":"acces-vieux","refresh_token":"rafraichi-1","expires_at":${loin - 7 * 3600},"athlete":{"id":78}}""")
                    "code=code-retire" in corps ->
                        repond(e, 200, """{"access_token":"acces-retire","refresh_token":"rafraichi-3","expires_at":$loin,"athlete":{"id":79}}""")
                    else -> repond(e, 400, """{"message":"Bad Request"}""")
                }
            }
            faux.createContext("/api/v3/athlete/activities") { e ->
                val porteur = e.requestHeaders.getFirst("Authorization") ?: ""
                recus += porteur
                if (porteur == "Bearer acces-1" || porteur == "Bearer acces-2") repond(e, 200, ACTIVITES)
                else repond(e, 401, """{"message":"Authorization Error"}""")
            }
            faux.createContext("/oauth/deauthorize") { e ->
                recus += "deauthorize " + String(e.requestBody.readAllBytes())
                repond(e, 200, "{}")
            }
            faux.start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun proprietes(registre: DynamicPropertyRegistry) {
            registre.add("roi.strava.base") { strava }
        }

        @JvmStatic
        @AfterAll
        fun arrete() = faux.stop(0)
    }
}
