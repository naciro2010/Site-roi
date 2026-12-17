package fr.runoninvest.site

import fr.runoninvest.site.dossier.DossierRepository
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.simple.JdbcClient
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.DriverManager
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/* Le parcours complet contre le vrai serveur et un vrai PostgreSQL : statique,
   reprise de l'ancien JSON, préinscription, onboarding de l'app, passage de la
   préinscription au dossier, export, compte, session, garde-fous.

   La base de test (roi_test par défaut, ROI_TEST_DB pour la changer) est vidée
   avant le démarrage : Flyway la reconstruit. Lancer : ./gradlew test */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "roi.entreprises-url=",   // pas de répertoire des entreprises ici : voir EntreprisesTest
        "spring.datasource.url=jdbc:postgresql://\${PGHOST:localhost}:\${PGPORT:5432}/\${ROI_TEST_DB:roi_test}",
        "roi.admin-token=jeton-admin-de-test",
        "roi.reprise-json=build/tmp/ancien-comptes.json",
    ],
)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class ParcoursTest {

    @LocalServerPort
    private var port: Int = 0

    @Autowired
    private lateinit var dossiers: DossierRepository

    @Autowired
    private lateinit var jdbc: JdbcClient

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    class Reponse(val statut: Int, val entetes: java.net.http.HttpHeaders, val texte: String, private val json: JsonMapper) {
        val corps: JsonNode get() = json.readTree(texte)
        fun entete(nom: String): String? = entetes.firstValue(nom).orElse(null)
    }

    /** `ip` simule une autre adresse (X-Forwarded-For) : les garde-fous comptent par IP. */
    private fun appel(
        methode: String, chemin: String, corps: Any? = null, cookie: String? = null, ip: String? = null,
        entetes: Map<String, String> = emptyMap(),
    ): Reponse {
        val publication = when (corps) {
            null -> HttpRequest.BodyPublishers.noBody()
            is String -> HttpRequest.BodyPublishers.ofString(corps)
            else -> HttpRequest.BodyPublishers.ofString(json.writeValueAsString(corps))
        }
        val requete = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$chemin")).method(methode, publication)
        if (corps != null) requete.header("Content-Type", "application/json")
        cookie?.let { requete.header("Cookie", it) }
        ip?.let { requete.header("X-Forwarded-For", it) }
        entetes.forEach { (k, v) -> requete.header(k, v) }
        val r = http.send(requete.build(), HttpResponse.BodyHandlers.ofString())
        return Reponse(r.statusCode(), r.headers(), r.body(), json)
    }

    private fun url(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    // ------------------------------------------------------------------ statique

    @Test @Order(1)
    fun `l'accueil et les pages sont servis, les dossiers redirigent`() {
        val accueil = appel("GET", "/")
        assertEquals(200, accueil.statut)
        assertTrue(accueil.entete("content-type")!!.startsWith("text/html"))
        assertTrue("Run On Invest" in accueil.texte)
        assertEquals("no-cache", accueil.entete("cache-control"))
        assertEquals("nosniff", accueil.entete("x-content-type-options"))

        val redirection = appel("GET", "/pour-qui?x=1")
        assertEquals(301, redirection.statut)
        assertEquals("/pour-qui/?x=1", redirection.entete("location"))
        for (p in listOf("/pour-qui/", "/inscription/", "/connexion/", "/espace/", "/admin/", "/controle/", "/cv/", "/v2/")) {
            val r = appel("GET", p)
            assertEquals(200, r.statut, p)
            assertTrue(r.entete("content-type")!!.startsWith("text/html"), p)
        }
    }

    @Test @Order(2)
    fun `rien d'autre que le site n'est servi`() {
        for (p in listOf("/server.js", "/README.md", "/Dockerfile", "/backend/build.gradle.kts", "/application.yml", "/db/migration/V1__dossiers_et_sessions.sql", "/.gitignore", "/../etc/passwd", "/pas-la/")) {
            val r = appel("GET", p)
            assertTrue(r.statut == 404 || r.statut == 400, "$p → ${r.statut}")
        }
        val page = appel("GET", "/pas-la")
        assertEquals(404, page.statut)
        assertTrue("Hors parcours" in page.texte)
    }

    @Test @Order(3)
    fun `fontes, logo, scripts et manifeste ont le bon type et le bon cache`() {
        val fonte = appel("GET", "/fonts/archivo-latin-wdth-normal.woff2")
        assertEquals(200, fonte.statut)
        assertEquals("font/woff2", fonte.entete("content-type"))
        assertEquals("public, max-age=31536000, immutable", fonte.entete("cache-control"))
        val logo = appel("GET", "/assets/logo.svg")
        assertEquals(200, logo.statut)
        assertTrue(logo.entete("content-type")!!.startsWith("image/svg+xml"))
        assertEquals("public, max-age=3600", logo.entete("cache-control"))
        for (p in listOf("/assets/logo-s.svg", "/assets/preinscription.js", "/assets/roi.css", "/og.png", "/robots.txt", "/sitemap.xml")) {
            assertEquals(200, appel("GET", p).statut, p)
        }
        assertTrue(appel("GET", "/assets/roi.js").entete("content-type")!!.contains("javascript"))
        assertTrue(appel("GET", "/site.webmanifest").entete("content-type")!!.startsWith("application/manifest+json"))
    }

    // ------------------------------------------------- reprise de l'ancien JSON

    @Test @Order(10)
    fun `le compte de l'ancien serveur Node est en base et se connecte avec son mot de passe`() {
        val c = assertNotNull(dossiers.parEmail("ancien@runoninvestment.com"))
        assertEquals("E01-001007", c.reference)
        assertEquals("valide", c.etat)
        assertEquals("early", c.vague.code)
        assertEquals(350, c.vague.prix)
        val r = appel("POST", "/api/connexion", mapOf("email" to "ancien@runoninvestment.com", "mdp" to "ancienmotdepasse"), ip = "10.0.0.9")
        assertEquals(200, r.statut)
        assertEquals("Hugo", r.corps["compte"]["prenom"].asString())
    }

    // ------------------------------------------------------------ préinscription

    @Test @Order(20)
    fun `préinscription incomplète - 422 avec les champs, sans mot de passe demandé`() {
        val r = appel("POST", "/api/preinscription", mapOf("email" to "pas-un-mail"))
        assertEquals(422, r.statut)
        val champs = r.corps["champs"]
        for (k in listOf("email", "prenom", "nom", "fonction", "entreprise", "consent")) assertTrue(champs.has(k), k)
        assertFalse(champs.has("mdp"))
        assertEquals("no-store", r.entete("cache-control"))
    }

    @Test @Order(21)
    fun `JSON illisible - 400`() {
        val r = appel("POST", "/api/preinscription", "{pas du json")
        assertEquals(400, r.statut)
        assertEquals("Requête illisible.", r.corps["erreur"].asString())
    }

    @Test @Order(22)
    fun `préinscription - 201, la référence suit l'ancienne numérotation, la vague est gardée`() {
        val r = appel(
            "POST", "/api/preinscription",
            mapOf(
                "prenom" to " Nora ", "nom" to "Haddad", "email" to EMAIL_PRE.uppercase(), "fonction" to "Directrice commerciale",
                "entreprise" to "Fret & Co", "profil" to "commercial", "objectif" to "vendre", "distance" to 5, "source" to "linkedin",
                "consent" to true,
            ),
        )
        assertEquals(201, r.statut)
        assertNull(r.entete("set-cookie"), "pas de session : une préinscription ne se connecte pas")
        val pre = r.corps["preinscription"]
        jeton = r.corps["jeton"].asString()
        assertEquals("E01-001008", pre["reference"].asString())
        assertEquals("Nora", pre["prenom"].asString())
        assertEquals(EMAIL_PRE, pre["email"].asString())
        assertEquals("preinscrit", pre["etat"].asString())
        assertEquals("5", pre["distance"].asString(), "une distance envoyée en nombre est acceptée")
        assertEquals("vendre", pre["objectif"].asString())
        assertFalse(pre["compte"].asBoolean())
        assertTrue(pre["vague"]["prix"].asInt() > 0)
        assertTrue(pre["sas"].isNull)
        assertTrue(Regex("^[A-Za-z0-9_-]{32}$").matches(jeton))
        for (k in listOf("mdp", "id", "siren", "voie", "jeton")) assertFalse(pre.has(k), "$k ne sort jamais")
    }

    @Test @Order(23)
    fun `même e-mail - 409, rien n'est renvoyé ni modifié`() {
        val r = appel(
            "POST", "/api/preinscription",
            mapOf("prenom" to "Autre", "nom" to "Personne", "email" to EMAIL_PRE, "fonction" to "x", "entreprise" to "y", "consent" to true),
        )
        assertEquals(409, r.statut)
        assertFalse(r.corps.has("jeton"))
        assertFalse(r.corps.has("preinscription"))
        assertFalse(r.corps["compte"].asBoolean())
        assertEquals("Nora", dossiers.parEmail(EMAIL_PRE)!!.prenom)
    }

    @Test @Order(24)
    fun `une préinscription ne se connecte pas`() {
        assertEquals(401, appel("POST", "/api/connexion", mapOf("email" to EMAIL_PRE, "mdp" to ""), ip = "10.0.0.9").statut)
    }

    // -------------------------------------------------------- onboarding de l'app

    @Test @Order(30)
    fun `GET onboarding - le profil à reprendre, CORS ouvert`() {
        val r = appel("GET", "/api/onboarding?jeton=$jeton", ip = "10.0.0.2", entetes = mapOf("Origin" to APP))
        assertEquals(200, r.statut)
        assertEquals("*", r.entete("access-control-allow-origin"))
        val o = r.corps["onboarding"]
        assertEquals("E01-001008", o["reference"].asString())
        assertEquals(EMAIL_PRE, o["email"].asString())
        assertEquals("Directrice commerciale", o["fonction"].asString())
        assertEquals("Fret & Co", o["entreprise"].asString())
        assertEquals("commercial", o["profil"].asString())
        assertEquals("preinscrit", o["etat"].asString())
        assertEquals("01", o["edition"].asString())
        assertFalse(o["onboarde"].asBoolean())
    }

    @Test @Order(31)
    fun `jeton absent - 400, jeton inconnu - 404`() {
        assertEquals(400, appel("GET", "/api/onboarding", ip = "10.0.0.2").statut)
        assertEquals(404, appel("GET", "/api/onboarding?jeton=" + "x".repeat(32), ip = "10.0.0.2").statut)
    }

    @Test @Order(32)
    fun `préflight CORS - l'app peut lire et poster l'onboarding, seulement lire le dossier`() {
        val pre = mapOf("Origin" to APP, "Access-Control-Request-Method" to "POST", "Access-Control-Request-Headers" to "content-type")
        val r = appel("OPTIONS", "/api/onboarding", entetes = pre)
        assertEquals(200, r.statut)
        assertEquals("*", r.entete("access-control-allow-origin"))
        assertTrue("POST" in r.entete("access-control-allow-methods")!!)
        assertEquals("86400", r.entete("access-control-max-age"))
        assertEquals(403, appel("OPTIONS", "/api/dossier", entetes = pre).statut, "l'app ne poste pas sur /api/dossier")
        assertEquals(200, appel("OPTIONS", "/api/dossier", entetes = mapOf("Origin" to APP, "Access-Control-Request-Method" to "GET")).statut)
        // Aucune autre route ne s'ouvre à une autre origine.
        assertNull(appel("OPTIONS", "/api/moi", entetes = mapOf("Origin" to APP, "Access-Control-Request-Method" to "GET")).entete("access-control-allow-origin"))
        assertNull(appel("GET", "/api/moi", entetes = mapOf("Origin" to APP)).entete("access-control-allow-origin"))
    }

    @Test @Order(33)
    fun `POST onboarding note la fin de l'onboarding, une seule fois`() {
        val r = appel("POST", "/api/onboarding", mapOf("jeton" to jeton), ip = "10.0.0.2", entetes = mapOf("Origin" to APP))
        assertEquals(200, r.statut)
        assertTrue(r.corps["onboarding"]["onboarde"].asBoolean())
        val date = assertNotNull(dossiers.parEmail(EMAIL_PRE)!!.appLe)
        appel("POST", "/api/onboarding", mapOf("jeton" to jeton), ip = "10.0.0.2")
        assertEquals(date, dossiers.parEmail(EMAIL_PRE)!!.appLe, "la date ne bouge plus")
    }

    @Test @Order(34)
    fun `GET dossier relit aussi une préinscription, sans e-mail en réponse`() {
        val r = appel("GET", "/api/dossier?reference=E01-001008&email=${url(EMAIL_PRE)}", ip = "10.0.0.2")
        assertEquals(200, r.statut)
        assertEquals("preinscrit", r.corps["dossier"]["etat"].asString())
        assertFalse(r.corps["dossier"].has("email"))
    }

    // ------------------------------------------- de la préinscription au dossier

    @Test @Order(40)
    fun `créer le compte avec le même e-mail garde la ligne, la référence et la vague`() {
        val avant = dossiers.parEmail(EMAIL_PRE)!!
        val r = appel(
            "POST", "/api/inscription",
            mapOf(
                "prenom" to "Nora", "nom" to "Haddad", "email" to EMAIL_PRE, "mdp" to "motdepasse2", "fonction" to "Directrice commerciale",
                "entreprise" to "Fret & Co", "profil" to "commercial", "voie" to "cooptation", "objectif" to "vendre", "distance" to "5",
                "sas" to "C2", "consent" to true,
            ),
        )
        assertEquals(201, r.statut)
        val c = r.corps["compte"]
        assertEquals("E01-001008", c["reference"].asString())
        assertEquals("demande", c["etat"].asString())
        assertTrue(c["sas"].isNull, "départ commun : plus de sas")
        assertEquals(avant.vague.code, c["vague"]["code"].asString())
        val apres = dossiers.parEmail(EMAIL_PRE)!!
        assertEquals(avant.id, apres.id)
        assertEquals(avant.preinscritLe, apres.preinscritLe)
        assertNotNull(apres.inscritLe)
        assertEquals(2, dossiers.liste().size, "toujours deux lignes : l'ancien compte et Nora")
    }

    @Test @Order(41)
    fun `le compte existe - une nouvelle préinscription renvoie vers la connexion`() {
        val r = appel(
            "POST", "/api/preinscription",
            mapOf("prenom" to "Nora", "nom" to "Haddad", "email" to EMAIL_PRE, "fonction" to "x", "entreprise" to "y", "consent" to true),
        )
        assertEquals(409, r.statut)
        assertTrue(r.corps["compte"].asBoolean())
    }

    // ---------------------------------------------------- export d'administration

    @Test @Order(50)
    fun `export - fermé sans le bon jeton`() {
        assertEquals(404, appel("GET", "/api/admin/dossiers").statut)
        assertEquals(404, appel("GET", "/api/admin/dossiers", entetes = mapOf("Authorization" to "Bearer faux")).statut)
    }

    @Test @Order(51)
    fun `export - JSON sans hachage, avec le lien d'onboarding, et CSV filtrable`() {
        val r = appel("GET", "/api/admin/dossiers", entetes = ADMIN)
        assertEquals(200, r.statut)
        assertEquals(2, r.corps["total"].asInt())
        assertEquals(1, r.corps["parEtat"]["valide"].asInt())
        assertEquals(1, r.corps["parEtat"]["demande"].asInt())
        val l = r.corps["dossiers"].first { it["email"].asString() == EMAIL_PRE }
        assertEquals("linkedin", l["source"].asString())
        assertFalse(l.has("mdp"))
        val lien = l["lien_app"].asString()
        assertTrue("?dossier=E01-001008&email=" in lien && "&jeton=$jeton" in lien, lien)

        val csv = appel("GET", "/api/admin/dossiers?format=csv&etat=valide", entetes = ADMIN)
        assertEquals(200, csv.statut)
        assertTrue(csv.entete("content-type")!!.startsWith("text/csv"))
        assertTrue("attachment" in csv.entete("content-disposition")!!)
        val lignes = csv.texte.trim().split("\r\n")
        assertEquals(2, lignes.size)
        assertTrue("reference;etat;prenom" in lignes[0])
        assertTrue("\"E01-001007\";\"valide\";\"Hugo\"" in lignes[1])
    }

    // -------------------------------------------------------------------- compte

    @Test @Order(60)
    fun `inscription incomplète - 422 avec les champs`() {
        val r = appel("POST", "/api/inscription", mapOf("email" to "pas-un-mail", "mdp" to "court"))
        assertEquals(422, r.statut)
        for (k in listOf("email", "mdp", "prenom", "consent")) assertTrue(r.corps["champs"].has(k), k)
    }

    @Test @Order(61)
    fun `inscription complète - 201 et cookie de session`() {
        val r = appel(
            "POST", "/api/inscription",
            mapOf(
                "prenom" to "Léa", "nom" to "Martin", "email" to EMAIL, "mdp" to "motdepasse1", "fonction" to "Fondatrice",
                "entreprise" to "Nordwind", "profil" to "entrepreneur", "voie" to "kbis", "objectif" to "financer", "distance" to "10",
                "sas" to "D2", "formule" to "premium", "consent" to true,
            ),
        )
        assertEquals(201, r.statut)
        val c = r.corps["compte"]
        assertEquals(EMAIL, c["email"].asString())
        assertEquals("financer", c["objectif"].asString())
        assertTrue(c["sas"].isNull, "départ commun : plus de sas")
        assertEquals("premium", c["formule"].asString())
        assertEquals("E01-001009", c["reference"].asString())
        assertEquals("demande", c["etat"].asString())
        assertFalse(c.has("mdp"), "le hachage ne sort jamais")
        assertFalse(c.has("jeton"))
        val pose = r.entete("set-cookie")!!
        assertTrue("HttpOnly" in pose && "SameSite=Lax" in pose && "Path=/" in pose, pose)
        assertFalse("Secure" in pose, "pas de Secure en HTTP")
        cookie = pose.substringBefore(';')
        assertTrue(Regex("^roi_session=[0-9a-f]{64}$").matches(cookie), cookie)
    }

    @Test @Order(62)
    fun `derrière HTTPS le cookie est Secure, et le même e-mail donne 409`() {
        val r = appel("POST", "/api/connexion", mapOf("email" to EMAIL, "mdp" to "motdepasse1"), ip = "10.0.0.7", entetes = mapOf("X-Forwarded-Proto" to "https"))
        assertTrue("Secure" in r.entete("set-cookie")!!)
        val doublon = appel(
            "POST", "/api/inscription",
            mapOf("prenom" to "A", "nom" to "B", "email" to EMAIL.uppercase(), "mdp" to "motdepasse1", "fonction" to "x", "entreprise" to "y", "consent" to true),
        )
        assertEquals(409, doublon.statut)
    }

    // ----------------------------------------------------------- le pont vers l'app

    @Test @Order(70)
    fun `GET dossier - le dossard sans rien de privé`() {
        // Référence en minuscules et e-mail en majuscules avec des espaces : le serveur normalise.
        val r = appel("GET", "/api/dossier?reference=${url(" e01-001009")}&email=${url(EMAIL.uppercase() + " ")}", entetes = mapOf("Origin" to APP))
        assertEquals(200, r.statut)
        assertEquals("*", r.entete("access-control-allow-origin"))
        val d = r.corps["dossier"]
        assertEquals("E01-001009", d["reference"].asString())
        assertEquals("Léa", d["prenom"].asString())
        assertEquals("Nordwind", d["entreprise"].asString())
        assertTrue(d["sas"].isNull)
        assertEquals("premium", d["formule"].asString())
        assertEquals("01", d["edition"].asString())
        assertTrue(d["vague"].has("code"))
        for (k in listOf("email", "mdp", "id", "siren", "voie", "cree", "maj", "jeton")) assertFalse(d.has(k), "$k ne sort jamais")
    }

    @Test @Order(71)
    fun `GET dossier - HEAD, 404 au même message, 400 sans paramètres, 405 en écriture`() {
        val tete = appel("HEAD", "/api/dossier?reference=E01-001009&email=${url(EMAIL)}")
        assertEquals(200, tete.statut)
        assertEquals("", tete.texte)
        val message = "Aucun dossier avec cette référence et cet e-mail."
        assertEquals(message, appel("GET", "/api/dossier?reference=E01-001009&email=autre%40runoninvestment.com").corps["erreur"].asString())
        val inconnu = appel("GET", "/api/dossier?reference=E01-999999&email=${url(EMAIL)}")
        assertEquals(404, inconnu.statut)
        assertEquals(message, inconnu.corps["erreur"].asString())
        for (q in listOf("", "?reference=E01-001009", "?email=${url(EMAIL)}")) {
            val r = appel("GET", "/api/dossier$q")
            assertEquals(400, r.statut, q)
            assertEquals("Référence et e-mail requis.", r.corps["erreur"].asString())
        }
        val ecriture = appel("POST", "/api/dossier", mapOf("reference" to "E01-001009"))
        assertEquals(405, ecriture.statut, "l'app lit, elle n'écrit pas")
        assertEquals("Méthode non autorisée.", ecriture.corps["erreur"].asString())
    }

    // ------------------------------------------------------------------- session

    @Test @Order(80)
    fun `GET moi avec et sans cookie`() {
        val r = appel("GET", "/api/moi", cookie = cookie)
        assertEquals(200, r.statut)
        assertEquals("Léa", r.corps["compte"]["prenom"].asString())
        assertEquals(401, appel("GET", "/api/moi").statut)
        assertEquals(401, appel("GET", "/api/moi", cookie = "roi_session=" + "0".repeat(64)).statut)
    }

    @Test @Order(81)
    fun `PATCH moi change formule et distance, ignore les valeurs hors liste`() {
        val c = appel("PATCH", "/api/moi", mapOf("formule" to "cercle", "distance" to "42", "fonction" to "CEO"), cookie).corps["compte"]
        assertEquals("cercle", c["formule"].asString())
        assertEquals("10", c["distance"].asString())
        assertEquals("CEO", c["fonction"].asString())
    }

    @Test @Order(82)
    fun `PATCH moi - le semi-marathon et les sas sont retirés, un objectif hors liste est ignoré`() {
        var c = appel("PATCH", "/api/moi", mapOf("distance" to "21", "objectif" to "spéculer"), cookie).corps["compte"]
        assertEquals("10", c["distance"].asString(), "le 21 km n'existe plus : la distance ne change pas")
        assertEquals("financer", c["objectif"].asString())
        c = appel("PATCH", "/api/moi", mapOf("distance" to "5", "sas" to "C2", "objectif" to "recruter"), cookie).corps["compte"]
        assertEquals("5", c["distance"].asString())
        assertTrue(c["sas"].isNull, "départ commun : un sas envoyé est ignoré")
        assertEquals("recruter", c["objectif"].asString())
        c = appel("PATCH", "/api/moi", mapOf("distance" to "10"), cookie).corps["compte"]
        assertEquals("10", c["distance"].asString())
        assertEquals(422, appel("PATCH", "/api/moi", mapOf("mdp" to "court"), cookie).statut)
        assertEquals(401, appel("PATCH", "/api/moi", mapOf("formule" to "dossard")).statut)
    }

    @Test @Order(83)
    fun `déconnexion, mauvais mot de passe, reconnexion`() {
        assertEquals(200, appel("POST", "/api/deconnexion", cookie = cookie).statut)
        assertEquals(401, appel("GET", "/api/moi", cookie = cookie).statut)
        assertEquals(401, appel("POST", "/api/connexion", mapOf("email" to EMAIL, "mdp" to "faux"), ip = "10.0.0.7").statut)
        val r = appel("POST", "/api/connexion", mapOf("email" to EMAIL, "mdp" to "motdepasse1"), ip = "10.0.0.7")
        assertEquals(200, r.statut)
        cookie = r.entete("set-cookie")!!.substringBefore(';')
        assertEquals("cercle", appel("GET", "/api/moi", cookie = cookie).corps["compte"]["formule"].asString())
    }

    @Test @Order(84)
    fun `en base - mot de passe haché, session par empreinte`() {
        assertTrue(Regex("^[0-9a-f]{32}:[0-9a-f]{128}$").matches(dossiers.parEmail(EMAIL)!!.mdp!!))
        val jetons = jdbc.sql("SELECT jeton FROM sessions").query(String::class.java).list()
        assertTrue(jetons.isNotEmpty())
        assertFalse(cookie.substringAfter('=') in jetons, "le cookie de session n'est pas en clair dans la base")
    }

    // ------------------------------------------- l'app sur la même base : invitations

    @Test @Order(85)
    fun `chaque membre a un code d'invitation, lisible par l'app`() {
        val o = appel("GET", "/api/onboarding?jeton=$jeton", ip = "10.0.1.1").corps["onboarding"]
        codeNora = o["invitation"].asString()
        assertTrue(Regex("^[A-Z0-9]{8}$").matches(codeNora), codeNora)
        assertTrue(o["parrain"].isNull)
        val r = appel("GET", "/api/invitation?code=${codeNora.lowercase()}", ip = "10.0.1.1", entetes = mapOf("Origin" to APP))
        assertEquals(200, r.statut)
        assertEquals("*", r.entete("access-control-allow-origin"))
        assertEquals("Nora", r.corps["invitation"]["parrain"]["prenom"].asString())
        assertFalse(r.corps["invitation"]["parrain"].has("email"))
        assertEquals(404, appel("GET", "/api/invitation?code=INCONNU9", ip = "10.0.1.1").statut)
        assertEquals(400, appel("GET", "/api/invitation", ip = "10.0.1.1").statut)
    }

    @Test @Order(86)
    fun `préinscription sur invitation depuis l'app - même table, parrain gardé, cooptation`() {
        val saisie = mapOf(
            "prenom" to "Idriss", "nom" to "Benali", "email" to "idriss@runoninvestment.com", "fonction" to "CTO", "entreprise" to "Orbe",
            "objectif" to "recruter", "distance" to "10", "consent" to true,
        )
        val faux = appel("POST", "/api/preinscription", saisie + ("invitation" to "FAUXCODE"), ip = "10.0.1.2")
        assertEquals(422, faux.statut)
        assertTrue(faux.corps["champs"].has("invitation"))
        assertNull(dossiers.parEmail("idriss@runoninvestment.com"), "un code inconnu ne crée rien")

        val r = appel("POST", "/api/preinscription", saisie + ("invitation" to " ${codeNora.lowercase()} "), ip = "10.0.1.2", entetes = mapOf("Origin" to APP))
        assertEquals(201, r.statut)
        assertEquals("*", r.entete("access-control-allow-origin"))
        jetonIdriss = r.corps["jeton"].asString()
        assertEquals("Nora", r.corps["preinscription"]["parrain"]["prenom"].asString())
        val d = dossiers.parEmail("idriss@runoninvestment.com")!!
        assertEquals(dossiers.parEmail(EMAIL_PRE)!!.id, d.parrainId)
        assertEquals("cooptation", d.voie)
        assertEquals("invitation", d.source)
        assertEquals("preinscrit", d.etat)
    }

    @Test @Order(87)
    fun `le membre voit qui il a invité, et seulement lui`() {
        val r = appel("GET", "/api/app/invitations?jeton=$jeton", ip = "10.0.1.3")
        assertEquals(200, r.statut)
        assertEquals(codeNora, r.corps["code"].asString())
        assertEquals(1, r.corps["invites"].size())
        assertEquals("Idriss", r.corps["invites"][0]["prenom"].asString())
        assertFalse(r.corps["invites"][0].has("email"))
        assertEquals(0, appel("GET", "/api/app/invitations?jeton=$jetonIdriss", ip = "10.0.1.3").corps["invites"].size())
        assertEquals(404, appel("GET", "/api/app/invitations?jeton=" + "x".repeat(32), ip = "10.0.1.3").statut)
    }

    @Test @Order(88)
    fun `le profil modifié dans l'app s'écrit dans la base du site`() {
        val r = appel(
            "PATCH", "/api/app/profil",
            mapOf("jeton" to jetonIdriss, "fonction" to "Directeur technique", "bio" to "Je recrute deux ingénieurs.", "objectif" to "n'importe quoi", "nom" to ""),
            ip = "10.0.1.4", entetes = mapOf("Origin" to APP),
        )
        assertEquals(200, r.statut)
        val o = r.corps["onboarding"]
        assertEquals("Directeur technique", o["fonction"].asString())
        assertEquals("Je recrute deux ingénieurs.", o["bio"].asString())
        assertEquals("recruter", o["objectif"].asString(), "une valeur hors liste est ignorée")
        assertEquals("Benali", o["nom"].asString(), "un champ vidé garde sa valeur")
        assertEquals("Directeur technique", dossiers.parEmail("idriss@runoninvestment.com")!!.fonction)
        // Le site lit la même ligne.
        assertEquals("Directeur technique", appel("GET", "/api/dossier?reference=${o["reference"].asString()}&email=idriss%40runoninvestment.com", ip = "10.0.1.4").corps["dossier"]["fonction"].asString())
        assertEquals(400, appel("PATCH", "/api/app/profil", mapOf("fonction" to "x"), ip = "10.0.1.4").statut)
        assertEquals(404, appel("PATCH", "/api/app/profil", mapOf("jeton" to "y".repeat(32), "fonction" to "x"), ip = "10.0.1.4").statut)
    }

    @Test @Order(89)
    fun `entrer dans l'app avec l'e-mail et le mot de passe du compte`() {
        val r = appel("POST", "/api/app/connexion", mapOf("email" to EMAIL_PRE.uppercase(), "mdp" to "motdepasse2"), ip = "10.0.1.5", entetes = mapOf("Origin" to APP))
        assertEquals(200, r.statut)
        assertEquals(jeton, r.corps["jeton"].asString())
        assertNull(r.entete("set-cookie"), "l'app n'a pas de session de site")
        assertEquals(401, appel("POST", "/api/app/connexion", mapOf("email" to EMAIL_PRE, "mdp" to "faux"), ip = "10.0.1.5").statut)
        assertEquals(401, appel("POST", "/api/app/connexion", mapOf("email" to "idriss@runoninvestment.com", "mdp" to ""), ip = "10.0.1.5").statut, "une préinscription n'a pas de mot de passe")
    }

    // ------------------------------------------------- ce que les stores exigent

    @Test @Order(92)
    fun `signaler un membre depuis l'app, puis le lire dans l'administration`() {
        assertEquals(422, appel("POST", "/api/app/signalement", mapOf("jeton" to jetonIdriss, "name" to "", "motif" to ""), ip = "10.0.2.1").statut)
        val r = appel("POST", "/api/app/signalement", mapOf("jeton" to jetonIdriss, "name" to "Karim Haddad", "motif" to "Démarchage", "detail" to "Trois messages en une heure."), ip = "10.0.2.1", entetes = mapOf("Origin" to APP))
        assertEquals(200, r.statut)
        assertEquals("*", r.entete("access-control-allow-origin"))
        // Sans jeton (la démo) : accepté aussi.
        assertEquals(200, appel("POST", "/api/app/signalement", mapOf("name" to "Karim Haddad", "motif" to "Autre"), ip = "10.0.2.1").statut)
        assertEquals(404, appel("GET", "/api/admin/signalements").statut)
        val liste = appel("GET", "/api/admin/signalements", entetes = ADMIN).corps
        assertEquals(2, liste["total"].asInt())
        val s = liste["signalements"].first { it["motif"].asString() == "Démarchage" }
        assertEquals("Karim Haddad", s["cible"].asString())
        assertTrue(s["reference"].asString().startsWith("E01-"))
    }

    @Test @Order(93)
    fun `supprimer son compte depuis l'app - la ligne disparaît, les invités restent`() {
        val idNora = dossiers.parEmail(EMAIL_PRE)!!.id
        assertEquals(400, appel("POST", "/api/app/suppression", mapOf<String, String>(), ip = "10.0.2.2").statut)
        assertEquals(404, appel("POST", "/api/app/suppression", mapOf("jeton" to "z".repeat(32)), ip = "10.0.2.2").statut)
        val r = appel("POST", "/api/app/suppression", mapOf("jeton" to jeton), ip = "10.0.2.2", entetes = mapOf("Origin" to APP))
        assertEquals(200, r.statut)
        assertTrue(r.corps["ok"].asBoolean())
        assertNull(dossiers.parId(idNora))
        assertNull(dossiers.parEmail(EMAIL_PRE))
        assertEquals(404, appel("GET", "/api/onboarding?jeton=$jeton", ip = "10.0.2.2").statut, "le jeton ne vaut plus rien")
        assertEquals(401, appel("POST", "/api/connexion", mapOf("email" to EMAIL_PRE, "mdp" to "motdepasse2"), ip = "10.0.2.2").statut)
        // Idriss, invité par Nora, garde son dossier ; il n'a simplement plus de parrain.
        val idriss = assertNotNull(dossiers.parEmail("idriss@runoninvestment.com"))
        assertNull(idriss.parrainId)
        // Son signalement reste lisible, avec sa référence.
        assertEquals(2, appel("GET", "/api/admin/signalements", entetes = ADMIN).corps["total"].asInt())
    }

    // ---------------------------------------------------------------- garde-fous

    @Test @Order(90)
    fun `au-delà de dix lectures par minute - 429`() {
        var dernier = 0
        for (i in 1..12) {
            dernier = appel("GET", "/api/dossier?reference=E01-001009&email=${url(EMAIL)}", ip = "10.0.0.50").statut
            if (dernier == 429) break
        }
        assertEquals(429, dernier)
    }

    @Test @Order(91)
    fun `route inconnue - 404 JSON, corps trop gros - 400`() {
        val r = appel("GET", "/api/rien")
        assertEquals(404, r.statut)
        assertTrue("json" in r.entete("content-type")!!)
        assertEquals("Route inconnue.", r.corps["erreur"].asString())
        val gros = appel("POST", "/api/preinscription", mapOf("prenom" to "x".repeat(70_000)), ip = "10.0.0.60")
        assertEquals(400, gros.statut)
    }

    // ------------------------------------------------------- connexion unique

    @Test @Order(90)
    fun `sans SSO_ISSUER, la connexion unique est fermée et le site garde ses mots de passe`() {
        assertEquals(false, appel("GET", "/api/sante").corps.path("sso").asBoolean(true))
        assertEquals(404, appel("GET", "/api/sso/connexion").statut)
        assertEquals(404, appel("GET", "/api/sso/retour?code=x&state=y").statut)
        assertEquals(false, appel("POST", "/api/deconnexion").corps.path("sso").asBoolean(true))
    }

    companion object {
        private const val APP = "https://roi-mvp.up.railway.app"
        private const val EMAIL_PRE = "pre@runoninvestment.com"
        private const val EMAIL = "lea@runoninvestment.com"
        private val ADMIN = mapOf("Authorization" to "Bearer jeton-admin-de-test")
        private var jeton = ""
        private var jetonIdriss = ""
        private var codeNora = ""
        private var cookie = ""

        /* Avant le démarrage du serveur : une base vide (Flyway la reconstruit) et un
           compte de l'ancien stockage, dont le hachage a été produit par Node
           (crypto.scryptSync('ancienmotdepasse', sel, 64)) : la reprise doit le reprendre tel quel. */
        @JvmStatic
        @BeforeAll
        fun prepare() {
            fun env(nom: String, defaut: String) = System.getenv(nom) ?: defaut
            val url = "jdbc:postgresql://${env("PGHOST", "localhost")}:${env("PGPORT", "5432")}/${env("ROI_TEST_DB", "roi_test")}"
            DriverManager.getConnection(url, env("PGUSER", "roi"), env("PGPASSWORD", "roi")).use { c ->
                c.createStatement().use { it.execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public;") }
            }
            File("build/tmp").mkdirs()
            File("build/tmp/ancien-comptes.json").writeText(
                """
                {"suite": 1008, "sessions": {}, "comptes": [{
                  "id": "3f0e4a52-6c1b-4f0e-9d53-2b7a1c8e9f10", "reference": "E01-001007", "email": "ancien@runoninvestment.com",
                  "mdp": "000102030405060708090a0b0c0d0e0f:23247571a98a71960089a8f20a74704b6479fc27411a52e3a87b5018c771de76d6a08304827458145323d2f299d5ecf6aa2486ca8272565013bf71118ecb448a",
                  "prenom": "Hugo", "nom": "Petit", "fonction": "DG", "entreprise": "Atelier Sud", "profil": "dirigeant", "voie": "kbis",
                  "siren": "", "distance": "21", "formule": "dossard", "vague": {"code": "early", "nom": "Early Bird", "prix": 350},
                  "etat": "valide", "cree": "2026-10-02T08:00:00.000Z", "maj": "2026-10-02T08:00:00.000Z"}]}
                """.trimIndent(),
            )
        }
    }
}
