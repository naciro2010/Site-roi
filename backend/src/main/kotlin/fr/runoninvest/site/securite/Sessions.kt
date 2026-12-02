package fr.runoninvest.site.securite

import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.DossierRepository
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseCookie
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.HexFormat
import java.util.UUID

/* La session du site : un cookie HttpOnly / SameSite=Lax (Secure derrière HTTPS),
   30 jours. La base ne garde que l'empreinte SHA-256 du cookie. */
@Component
class Sessions(private val jdbc: JdbcClient, private val dossiers: DossierRepository, private val horloge: Clock) {

    private val hasard = SecureRandom()
    private val hex = HexFormat.of()

    fun ouvre(requete: HttpServletRequest, reponse: HttpServletResponse, dossierId: UUID) {
        val jeton = hex.formatHex(ByteArray(32).also(hasard::nextBytes))
        val maintenant = horloge.instant()
        jdbc.sql("DELETE FROM sessions WHERE expire_le < ?").param(sql(maintenant)).update()
        jdbc.sql("INSERT INTO sessions (jeton, dossier_id, expire_le) VALUES (?, ?, ?)")
            .param(empreinte(jeton)).param(dossierId).param(sql(maintenant.plus(DUREE))).update()
        pose(requete, reponse, jeton, DUREE)
    }

    fun ferme(requete: HttpServletRequest, reponse: HttpServletResponse) {
        jeton(requete)?.let { jdbc.sql("DELETE FROM sessions WHERE jeton = ?").param(empreinte(it)).update() }
        pose(requete, reponse, "", Duration.ZERO)
    }

    /** Le dossier de la session en cours, ou `null`. */
    fun courant(requete: HttpServletRequest): Dossier? {
        val jeton = jeton(requete) ?: return null
        val id = jdbc.sql("SELECT dossier_id FROM sessions WHERE jeton = ? AND expire_le >= ?")
            .param(empreinte(jeton)).param(sql(horloge.instant()))
            .query(UUID::class.java).optional().orElse(null) ?: return null
        return dossiers.parId(id)
    }

    private fun jeton(requete: HttpServletRequest): String? =
        requete.cookies?.firstOrNull { it.name == COOKIE }?.value?.takeIf { it.isNotBlank() }

    private fun pose(requete: HttpServletRequest, reponse: HttpServletResponse, valeur: String, duree: Duration) {
        val https = requete.getHeader("X-Forwarded-Proto")?.substringBefore(',')?.trim() == "https" || requete.isSecure
        val cookie = ResponseCookie.from(COOKIE, valeur).path("/").httpOnly(true).sameSite("Lax").maxAge(duree).secure(https).build()
        reponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString())
    }

    private fun empreinte(jeton: String): String =
        hex.formatHex(MessageDigest.getInstance("SHA-256").digest(jeton.toByteArray(Charsets.UTF_8)))

    private fun sql(t: java.time.Instant): OffsetDateTime = t.atOffset(ZoneOffset.UTC)

    companion object {
        const val COOKIE = "roi_session"
        val DUREE: Duration = Duration.ofDays(30)
    }
}
