package fr.runoninvest.site.securite

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.jwk.source.JWKSourceBuilder
import com.nimbusds.jose.proc.JWSVerificationKeySelector
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier
import com.nimbusds.jwt.proc.DefaultJWTProcessor
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64

/* La connexion unique (OpenID Connect) : Keycloak tient les identités, le site
   garde les dossiers. Le lien entre les deux est l'adresse e-mail, vérifiée par
   Keycloak.

   Le parcours est le plus standard qui soit : code d'autorisation + PKCE, client
   confidentiel. Le jeton d'identité arrive par l'échange direct avec Keycloak
   (TLS, secret du client) ; l'identité est lue sur son point `userinfo`.

   Le backend est aussi le serveur de ressources de l'application (OAuth 2.1) :
   elle présente un jeton d'accès (`Authorization: Bearer`), vérifié ici —
   signature par les clés publiques de Keycloak, émetteur, audience, client,
   échéance. Aucun secret n'est partagé avec l'application.

   Tant que SSO_ISSUER n'est pas posé, rien de tout cela n'est actif : le site
   garde ses mots de passe. */
@Component
class Sso(
    @Value("\${roi.sso.issuer:}") issuer: String,
    @Value("\${roi.sso.client-id:roi-site}") val clientId: String,
    @Value("\${roi.sso.client-secret:}") private val secret: String,
    @Value("\${roi.sso.email-verifie:true}") val exigeEmailVerifie: Boolean,
    @Value("\${roi.sso.app-client-id:roi-app}") val clientApp: String,
    @Value("\${roi.sso.audience:roi-api}") private val audience: String,
) {
    val issuer = issuer.trim().trimEnd('/')
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val json = JsonMapper.builder().build()
    private val hasard = SecureRandom()
    private val b64 = Base64.getUrlEncoder().withoutPadding()

    val actif: Boolean get() = issuer.isNotEmpty() && clientId.isNotBlank() && secret.isNotBlank()

    /** Les adresses du fournisseur, lues une fois dans son document de découverte. */
    private val points: Points by lazy {
        val d = lit(HttpRequest.newBuilder(URI("$issuer/.well-known/openid-configuration")).GET())
        Points(
            autorisation = d.path("authorization_endpoint").asString(),
            jeton = d.path("token_endpoint").asString(),
            identite = d.path("userinfo_endpoint").asString(),
            sortie = d.path("end_session_endpoint").asString(""),
            cles = d.path("jwks_uri").asString(),
        )
    }

    private class Points(val autorisation: String, val jeton: String, val identite: String, val sortie: String, val cles: String)

    /* La vérification des jetons d'accès. Les clés publiques de Keycloak sont lues
       à son adresse `jwks_uri`, gardées en mémoire, et relues quand il en change.
       Seules les signatures asymétriques sont admises : jamais « none », jamais HMAC. */
    private val verificateur by lazy {
        DefaultJWTProcessor<SecurityContext>().apply {
            jwsKeySelector = JWSVerificationKeySelector(
                setOf(JWSAlgorithm.RS256, JWSAlgorithm.RS384, JWSAlgorithm.RS512, JWSAlgorithm.PS256, JWSAlgorithm.ES256),
                JWKSourceBuilder.create<SecurityContext>(URI(points.cles).toURL()).retrying(true).build(),
            )
            jwtClaimsSetVerifier = DefaultJWTClaimsVerifier(
                audience,
                JWTClaimsSet.Builder().issuer(this@Sso.issuer).claim("typ", "Bearer").build(),
                setOf("sub", "exp", "iat", "azp", "email"),
            )
        }
    }

    /** Ce que dit un jeton d'accès valide. */
    class Porteur(val sujet: String, val email: String, val emailVerifie: Boolean)

    /** Le porteur d'un jeton d'accès de l'application, ou null si le jeton ne vaut rien ici. */
    fun porteur(jeton: String): Porteur? {
        if (!actif) return null
        val c = try { verificateur.process(jeton, null) } catch (e: Exception) { return null }
        // Émis pour l'application, et pour elle seule.
        if (c.getStringClaim("azp") != clientApp) return null
        return Porteur(
            sujet = c.subject,
            email = (c.getStringClaim("email") ?: "").trim().lowercase(),
            emailVerifie = c.getBooleanClaim("email_verified") ?: false,
        )
    }

    /** Supprime l'accès chez Keycloak (suppression de compte), sous le compte de service du site. */
    fun supprimeAcces(sujet: String) {
        val jetons = lit(
            HttpRequest.newBuilder(URI(points.jeton))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(forme(mapOf("grant_type" to "client_credentials", "client_id" to clientId, "client_secret" to secret, "scope" to "kc-admin-api")))),
        )
        val admin = issuer.replace("/realms/", "/admin/realms/")
        val r = http.send(
            HttpRequest.newBuilder(URI("$admin/users/${URLEncoder.encode(sujet, Charsets.UTF_8)}"))
                .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + jetons.path("access_token").asString("")).DELETE().build(),
            HttpResponse.BodyHandlers.discarding(),
        )
        // Déjà supprimé : c'est fait.
        check(r.statusCode() in 200..299 || r.statusCode() == 404) { "Keycloak a répondu ${r.statusCode()}." }
    }

    /** Ce que le navigateur garde le temps de l'aller-retour, et l'adresse où l'envoyer. */
    class Depart(val url: String, val etat: String, val verificateur: String)

    class Identite(val email: String, val emailVerifie: Boolean, val prenom: String, val nom: String, val jetonId: String)

    fun alea(octets: Int = 32): String = b64.encodeToString(ByteArray(octets).also(hasard::nextBytes))

    /** L'adresse de connexion (ou de création d'accès) chez Keycloak. */
    fun depart(retour: String, email: String, creer: Boolean): Depart {
        val etat = alea()
        val verificateur = alea(48)
        val defi = b64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verificateur.toByteArray(Charsets.US_ASCII)))
        val params = linkedMapOf(
            "response_type" to "code", "client_id" to clientId, "scope" to "openid email profile",
            "redirect_uri" to retour, "state" to etat, "code_challenge" to defi, "code_challenge_method" to "S256",
            "ui_locales" to "fr",
        )
        if (email.isNotEmpty()) params["login_hint"] = email
        // « prompt=create » : la page d'inscription de Keycloak, selon le standard OpenID Connect.
        if (creer) params["prompt"] = "create"
        return Depart(points.autorisation + "?" + forme(params), etat, verificateur)
    }

    /** Le code d'autorisation devient une identité. */
    fun identite(code: String, verificateur: String, retour: String): Identite {
        val jetons = lit(
            HttpRequest.newBuilder(URI(points.jeton))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        forme(
                            mapOf(
                                "grant_type" to "authorization_code", "code" to code, "redirect_uri" to retour,
                                "client_id" to clientId, "client_secret" to secret, "code_verifier" to verificateur,
                            ),
                        ),
                    ),
                ),
        )
        val acces = jetons.path("access_token").asString("")
        check(acces.isNotEmpty()) { "Keycloak n'a pas remis de jeton d'accès." }
        val moi = lit(HttpRequest.newBuilder(URI(points.identite)).header("Authorization", "Bearer $acces").GET())
        return Identite(
            email = moi.path("email").asString("").trim().lowercase(),
            emailVerifie = moi.path("email_verified").asBoolean(false),
            prenom = moi.path("given_name").asString(""),
            nom = moi.path("family_name").asString(""),
            jetonId = jetons.path("id_token").asString(""),
        )
    }

    /** L'adresse qui ferme aussi la session Keycloak, puis ramène au site. */
    fun sortie(jetonId: String, retour: String): String {
        if (!actif || points.sortie.isEmpty()) return retour
        val params = linkedMapOf("post_logout_redirect_uri" to retour, "client_id" to clientId)
        if (jetonId.isNotEmpty()) params["id_token_hint"] = jetonId
        return points.sortie + "?" + forme(params)
    }

    private fun lit(requete: HttpRequest.Builder): JsonNode {
        val r = http.send(requete.timeout(Duration.ofSeconds(10)).header("Accept", "application/json").build(), HttpResponse.BodyHandlers.ofString())
        check(r.statusCode() in 200..299) { "Keycloak a répondu ${r.statusCode()}." }
        return json.readTree(r.body())
    }

    private fun forme(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) -> URLEncoder.encode(k, Charsets.UTF_8) + "=" + URLEncoder.encode(v, Charsets.UTF_8) }
}
