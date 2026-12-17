package fr.runoninvest.site

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.PlainJWT
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import tools.jackson.databind.json.JsonMapper
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Date
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/* Le backend en serveur de ressources OAuth 2.1 : les routes de l'application
   n'acceptent qu'un jeton d'accès valide de l'émetteur.

   Un faux émetteur tient ici le rôle de Keycloak : il publie son document de
   découverte et ses clés publiques, et le test signe lui-même les jetons — les
   bons comme les mauvais. Lancer : ./gradlew test */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "roi.entreprises-url=",   // pas de répertoire des entreprises ici : voir EntreprisesTest
        "spring.datasource.url=jdbc:postgresql://\${PGHOST:localhost}:\${PGPORT:5432}/\${ROI_TEST_DB:roi_test}",
        "roi.sso.client-secret=secret-de-test",
    ],
)
class ConnexionUniqueTest {

    @LocalServerPort
    private var port: Int = 0

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    private fun appel(methode: String, chemin: String, corps: Any? = null, jeton: String? = null): HttpResponse<String> {
        val requete = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$chemin"))
            .method(methode, corps?.let { HttpRequest.BodyPublishers.ofString(json.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody())
        if (corps != null) requete.header("Content-Type", "application/json")
        jeton?.let { requete.header("Authorization", "Bearer $it") }
        return http.send(requete.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun preinscrit(email: String): String {
        val r = appel(
            "POST", "/api/preinscription",
            mapOf("prenom" to "Camille", "nom" to "Durand", "email" to email, "fonction" to "DG", "entreprise" to "Atelier Nord", "objectif" to "pairs", "distance" to "10", "consent" to true),
        )
        assertEquals(201, r.statusCode(), r.body())
        return json.readTree(r.body()).path("jeton").asString()
    }

    @Test
    fun `le site annonce la connexion unique, et ferme les mots de passe`() {
        val sante = json.readTree(appel("GET", "/api/sante").body())
        assertEquals(true, sante.path("sso").asBoolean())
        assertEquals(emetteur, sante.path("oidc").path("issuer").asString())
        assertEquals("roi-app", sante.path("oidc").path("client").asString())
        assertEquals(410, appel("POST", "/api/connexion", mapOf("email" to "a@exemple.fr", "mdp" to "motdepasse1")).statusCode())
        assertEquals(410, appel("POST", "/api/app/connexion", mapOf("email" to "a@exemple.fr", "mdp" to "motdepasse1")).statusCode())
        // Constituer un dossier exige une session ouverte par la connexion unique.
        assertEquals(401, appel("POST", "/api/inscription", mapOf("email" to "a@exemple.fr", "mdp" to "motdepasse1")).statusCode())
    }

    @Test
    fun `un jeton valide ouvre le dossier de son adresse`() {
        val email = "valide-${System.nanoTime()}@exemple.fr"
        preinscrit(email)
        val moi = appel("GET", "/api/app/moi", jeton = jeton(email))
        assertEquals(200, moi.statusCode(), moi.body())
        assertEquals(email, json.readTree(moi.body()).path("onboarding").path("email").asString())
        val ecrit = appel("PATCH", "/api/app/profil", mapOf("bio" to "Écrit sous jeton d'accès."), jeton(email))
        assertEquals("Écrit sous jeton d'accès.", json.readTree(ecrit.body()).path("onboarding").path("bio").asString())
        assertEquals(200, appel("GET", "/api/app/invitations", jeton = jeton(email)).statusCode())
        // Un accès sans préinscription n'ouvre rien.
        assertEquals(404, appel("GET", "/api/app/moi", jeton = jeton("inconnu-${System.nanoTime()}@exemple.fr")).statusCode())
    }

    @Test
    fun `sans jeton, ou avec l'ancien jeton d'onboarding - refus`() {
        val ancien = preinscrit("ancien-${System.nanoTime()}@exemple.fr")
        val sans = appel("GET", "/api/app/moi")
        assertEquals(401, sans.statusCode())
        assertTrue(sans.headers().firstValue("www-authenticate").orElse("").startsWith("Bearer"))
        assertEquals(401, appel("GET", "/api/app/invitations?jeton=$ancien").statusCode())
        assertEquals(401, appel("PATCH", "/api/app/profil", mapOf("jeton" to ancien, "bio" to "x")).statusCode())
        assertEquals(401, appel("POST", "/api/app/suppression", mapOf("jeton" to ancien)).statusCode())
        assertEquals(401, appel("POST", "/api/onboarding", mapOf("jeton" to ancien)).statusCode())
        // La lecture de sa propre préinscription reste ouverte à qui en tient le lien.
        assertEquals(200, appel("GET", "/api/onboarding?jeton=$ancien").statusCode())
    }

    @Test
    fun `les jetons faux, anciens ou pour un autre - refus`() {
        val email = "refus-${System.nanoTime()}@exemple.fr"
        preinscrit(email)
        fun refuse(nom: String, jeton: String) {
            val r = appel("GET", "/api/app/moi", jeton = jeton)
            assertEquals(401, r.statusCode(), nom)
            assertTrue("invalid_token" in r.headers().firstValue("www-authenticate").orElse(""), nom)
        }
        refuse("signé par une autre clé", jeton(email, cle = RSAKeyGenerator(2048).keyID(cle.keyID).generate()))
        refuse("périmé", jeton(email) { expirationTime(Date(System.currentTimeMillis() - 120_000)) })
        refuse("autre émetteur", jeton(email) { issuer("https://ailleurs.exemple/realms/roi") })
        refuse("autre audience", jeton(email) { audience("autre-api") })
        refuse("autre client", jeton(email) { claim("azp", "roi-site") })
        refuse("jeton d'identité", jeton(email) { claim("typ", "ID") })
        refuse("jeton de rafraîchissement", jeton(email) { claim("typ", "Refresh") })
        refuse("sans adresse", jeton(email) { claim("email", null) })
        refuse("signature altérée", jeton(email).dropLast(4) + "AAAA")
        refuse("non signé (alg none)", PlainJWT(revendications(email).build()).serialize())
        // Confusion d'algorithme : la clé publique utilisée comme secret HMAC.
        val hmac = SignedJWT(JWSHeader.Builder(JWSAlgorithm.HS256).keyID(cle.keyID).build(), revendications(email).build())
        hmac.sign(MACSigner(cle.toRSAPublicKey().encoded))
        refuse("HMAC avec la clé publique", hmac.serialize())
        refuse("n'importe quoi", "pas-un-jeton")
    }

    @Test
    fun `une adresse non confirmee n'ouvre pas le dossier`() {
        val email = "nonverifie-${System.nanoTime()}@exemple.fr"
        preinscrit(email)
        assertEquals(403, appel("GET", "/api/app/moi", jeton = jeton(email) { claim("email_verified", false) }).statusCode())
    }

    companion object {
        private val cle: RSAKey = RSAKeyGenerator(2048).keyID("cle-de-test").generate()
        private val faux: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        private val emetteur get() = "http://127.0.0.1:${faux.address.port}/realms/roi"

        init {
            fun sert(chemin: String, corps: () -> String) = faux.createContext(chemin) { e ->
                val octets = corps().toByteArray()
                e.responseHeaders.add("Content-Type", "application/json")
                e.sendResponseHeaders(200, octets.size.toLong())
                e.responseBody.use { it.write(octets) }
            }
            sert("/realms/roi/.well-known/openid-configuration") {
                """{"issuer":"$emetteur","authorization_endpoint":"$emetteur/auth","token_endpoint":"$emetteur/token","userinfo_endpoint":"$emetteur/userinfo","end_session_endpoint":"$emetteur/logout","jwks_uri":"$emetteur/certs"}"""
            }
            sert("/realms/roi/certs") { JWKSet(cle.toPublicJWK()).toString() }
            faux.start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun proprietes(registre: DynamicPropertyRegistry) {
            registre.add("roi.sso.issuer") { emetteur }
        }

        @JvmStatic
        @AfterAll
        fun arrete() = faux.stop(0)

        private fun revendications(email: String): JWTClaimsSet.Builder = JWTClaimsSet.Builder()
            .issuer(emetteur).subject("sujet-$email").audience("roi-api")
            .issueTime(Date()).expirationTime(Date(System.currentTimeMillis() + 300_000))
            .claim("typ", "Bearer").claim("azp", "roi-app").claim("email", email).claim("email_verified", true)

        /** Un jeton d'accès tel que Keycloak l'émet pour l'application ; `modifie` le dérègle. */
        private fun jeton(email: String, cle: RSAKey = this.cle, modifie: JWTClaimsSet.Builder.() -> Unit = {}): String {
            val jwt = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(cle.keyID).build(), revendications(email).apply(modifie).build())
            jwt.sign(RSASSASigner(cle))
            return jwt.serialize()
        }
    }
}
