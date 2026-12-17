package fr.runoninvest.site.strava

import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/* Strava, vu du backend. Le membre donne son accord chez Strava (OAuth 2,
   lecture des activités seulement) ; le backend garde ses jetons et relit ses
   sorties quand l'app les demande. Le secret du client ne quitte jamais le
   serveur, et l'app ne voit jamais un jeton Strava.

   Les montres passent par là : Garmin, Apple Watch, Coros, Polar et Suunto
   envoient leurs sorties à Strava, qui les rend ici.

   Sans STRAVA_CLIENT_ID et STRAVA_CLIENT_SECRET, rien n'est proposé. */
@Component
class Strava(
    @Value("\${roi.strava.client-id:}") private val clientId: String,
    @Value("\${roi.strava.client-secret:}") private val secret: String,
    @Value("\${roi.strava.base:https://www.strava.com}") base: String,
    private val jdbc: JdbcClient,
    private val horloge: Clock,
) {
    private val base = base.trim().trimEnd('/')
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val json = JsonMapper.builder().build()
    private val b64 = Base64.getUrlEncoder().withoutPadding()

    val actif: Boolean get() = clientId.isNotBlank() && secret.isNotBlank()

    /** Le membre a-t-il relié Strava ? */
    fun relie(dossier: UUID): Boolean =
        jdbc.sql("SELECT 1 FROM strava WHERE dossier_id = ?").param(dossier).query { rs, _ -> rs.getInt(1) }.optional().isPresent

    /* ---- L'aller : la page d'accord de Strava ----
       L'état porte le dossier, l'adresse de retour et une échéance de dix
       minutes, signés par le secret du client : rien à garder entre les deux. */
    fun pageAccord(dossier: UUID, rappel: String, retour: String): String {
        val charge = b64.encodeToString("$dossier|${horloge.instant().plusSeconds(600).epochSecond}|$retour".toByteArray())
        return "$base/oauth/authorize?" + forme(
            mapOf(
                "client_id" to clientId, "redirect_uri" to rappel, "response_type" to "code",
                "approval_prompt" to "auto", "scope" to "activity:read", "state" to "$charge.${signe(charge)}",
            ),
        )
    }

    class Etat(val dossier: UUID, val retour: String)

    /** L'état rendu par Strava, s'il est le nôtre et encore valable. */
    fun etat(state: String?): Etat? {
        val (charge, signature) = (state ?: "").split('.').takeIf { it.size == 2 } ?: return null
        if (!MessageDigest.isEqual(signe(charge).toByteArray(), signature.toByteArray())) return null
        return try {
            val (id, fin, retour) = String(Base64.getUrlDecoder().decode(charge)).split('|', limit = 3)
            if (fin.toLong() < horloge.instant().epochSecond) null else Etat(UUID.fromString(id), retour)
        } catch (e: Exception) {
            null
        }
    }

    /* ---- Le retour : le code contre les jetons ---- */
    fun relie(dossier: UUID, code: String) {
        val r = poste("/oauth/token", mapOf("client_id" to clientId, "client_secret" to secret, "code" to code, "grant_type" to "authorization_code"))
        garde(dossier, r.path("athlete").path("id").asLong(), r)
    }

    /* ---- Les sorties ----
       Les courses à pied des `jours` derniers jours, de la plus récente à la
       plus ancienne. `null` : le membre a retiré son accord chez Strava (le
       lien est alors effacé ici aussi). */
    fun sorties(dossier: UUID, jours: Long = 70): List<Map<String, Any>>? {
        val acces = acces(dossier) ?: return null
        val depuis = horloge.instant().minus(Duration.ofDays(jours)).epochSecond
        val r = http.send(
            HttpRequest.newBuilder(URI("$base/api/v3/athlete/activities?after=$depuis&per_page=100"))
                .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer $acces").header("Accept", "application/json").GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        if (r.statusCode() == 401) { oublie(dossier); return null }
        check(r.statusCode() in 200..299) { "Strava a répondu ${r.statusCode()}." }
        return json.readTree(r.body())
            .filter { (it.path("sport_type").asString("").ifEmpty { it.path("type").asString("") }) in COURSES }
            .filter { it.path("distance").asDouble(0.0) >= 500 }
            .map {
                mapOf(
                    "id" to it.path("id").asLong().toString(),
                    "nom" to it.path("name").asString("").take(80),
                    // L'heure locale de la sortie : c'est le jour où elle a été courue qui compte.
                    "date" to it.path("start_date_local").asString("").take(10),
                    "heure" to it.path("start_date_local").asString("").drop(11).take(5),
                    "km" to Math.round(it.path("distance").asDouble() / 10.0) / 100.0,
                    "sec" to it.path("moving_time").asLong(),
                    // Combien d'autres ont couru avec lui : ce que R.O.I compte.
                    "avec" to maxOf(0, it.path("athlete_count").asInt(1) - 1),
                )
            }
            .sortedByDescending { "${it["date"]} ${it["heure"]}" }
    }

    /** Retire l'accord chez Strava, puis oublie les jetons. */
    fun delie(dossier: UUID) {
        val acces = try { acces(dossier) } catch (e: Exception) { null }
        if (acces != null) try { poste("/oauth/deauthorize", mapOf("access_token" to acces)) } catch (e: Exception) { /* le lien est effacé ici quoi qu'il arrive */ }
        oublie(dossier)
    }

    /* Le jeton d'accès du membre, rafraîchi s'il expire dans la minute. */
    private fun acces(dossier: UUID): String? {
        val l = jdbc.sql("SELECT athlete, acces, rafraichi, expire FROM strava WHERE dossier_id = ?").param(dossier)
            .query { rs, _ -> Lien(rs.getLong("athlete"), rs.getString("acces"), rs.getString("rafraichi"), rs.getObject("expire", java.time.OffsetDateTime::class.java).toInstant()) }
            .optional().orElse(null) ?: return null
        if (l.expire.isAfter(horloge.instant().plusSeconds(60))) return l.acces
        val r = try {
            poste("/oauth/token", mapOf("client_id" to clientId, "client_secret" to secret, "refresh_token" to l.rafraichi, "grant_type" to "refresh_token"))
        } catch (e: Refus) {
            oublie(dossier); return null
        }
        garde(dossier, l.athlete, r)
        return r.path("access_token").asString()
    }

    private class Lien(val athlete: Long, val acces: String, val rafraichi: String, val expire: Instant)
    private class Refus(message: String) : RuntimeException(message)

    private fun garde(dossier: UUID, athlete: Long, r: JsonNode) {
        val acces = r.path("access_token").asString("")
        val rafraichi = r.path("refresh_token").asString("")
        check(acces.isNotEmpty() && rafraichi.isNotEmpty()) { "Strava n'a pas rendu de jetons." }
        jdbc.sql(
            """INSERT INTO strava (dossier_id, athlete, acces, rafraichi, expire, cree) VALUES (?, ?, ?, ?, ?, ?)
               ON CONFLICT (dossier_id) DO UPDATE SET athlete = EXCLUDED.athlete, acces = EXCLUDED.acces, rafraichi = EXCLUDED.rafraichi, expire = EXCLUDED.expire""",
        ).param(dossier).param(athlete).param(acces).param(rafraichi)
            .param(Instant.ofEpochSecond(r.path("expires_at").asLong()).atOffset(ZoneOffset.UTC))
            .param(horloge.instant().atOffset(ZoneOffset.UTC))
            .update()
    }

    private fun oublie(dossier: UUID) {
        jdbc.sql("DELETE FROM strava WHERE dossier_id = ?").param(dossier).update()
    }

    private fun poste(chemin: String, params: Map<String, String>): JsonNode {
        val r = http.send(
            HttpRequest.newBuilder(URI(base + chemin)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded").header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(forme(params))).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        // 400 ou 401 : le code ou le jeton ne vaut plus rien. Le reste est une panne.
        if (r.statusCode() == 400 || r.statusCode() == 401) throw Refus("Strava a refusé (${r.statusCode()}).")
        check(r.statusCode() in 200..299) { "Strava a répondu ${r.statusCode()}." }
        return json.readTree(r.body())
    }

    private fun signe(texte: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }
        return b64.encodeToString(mac.doFinal(texte.toByteArray()))
    }

    private fun forme(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) -> URLEncoder.encode(k, Charsets.UTF_8) + "=" + URLEncoder.encode(v, Charsets.UTF_8) }

    private companion object {
        /** Ce que Strava appelle une course à pied. */
        val COURSES = setOf("Run", "TrailRun", "VirtualRun")
    }
}
