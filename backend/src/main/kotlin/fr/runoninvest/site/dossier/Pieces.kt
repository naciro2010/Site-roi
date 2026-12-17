package fr.runoninvest.site.dossier

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.security.MessageDigest
import java.sql.ResultSet
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.HexFormat
import java.util.UUID

/** Une pièce justificative, sans son contenu. */
data class Piece(
    val id: UUID,
    val dossierId: UUID,
    val type: String,
    val nom: String,
    val mime: String,
    val taille: Int,
    val sha256: String,
    /** recue → acceptee ou refusee */
    val etat: String,
    val motif: String,
    val deposeeLe: Instant,
    val traiteeLe: Instant?,
    /** Le fichier a été supprimé (dossard émis) : il ne reste que la trace du dépôt. */
    val purgeeLe: Instant?,
)

/** Une ligne du journal d'un dossier. */
data class Evenement(val type: String, val detail: String, val acteur: String, val cree: Instant)

/* Les pièces justificatives et le journal du dossier. Les fichiers sont gardés
   dans PostgreSQL (pas de volume à monter, une seule sauvegarde), le temps de
   l'instruction seulement. */
@Repository
class Pieces(private val jdbc: JdbcClient, private val horloge: Clock) {

    fun du(dossierId: UUID): List<Piece> =
        jdbc.sql("SELECT $COLONNES FROM pieces WHERE dossier_id = ? ORDER BY deposee_le, id").param(dossierId).query(::ligne).list()

    fun parId(id: UUID): Piece? =
        jdbc.sql("SELECT $COLONNES FROM pieces WHERE id = ?").param(id).query(::ligne).optional().orElse(null)

    /** Le fichier lui-même ; `null` s'il a été supprimé. */
    fun contenu(id: UUID): ByteArray? =
        jdbc.sql("SELECT contenu FROM pieces WHERE id = ?").param(id).query { rs, _ -> rs.getBytes(1) }.optional().orElse(null)

    fun depose(dossierId: UUID, type: String, nom: String, mime: String, contenu: ByteArray): Piece {
        val id = UUID.randomUUID()
        jdbc.sql("INSERT INTO pieces (id, dossier_id, type, nom, mime, taille, sha256, contenu, deposee_le) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")
            .param(id).param(dossierId).param(type).param(nom).param(mime).param(contenu.size)
            .param(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenu)))
            .param(contenu).param(sql(horloge.instant())).update()
        return parId(id)!!
    }

    fun supprime(id: UUID) {
        jdbc.sql("DELETE FROM pieces WHERE id = ?").param(id).update()
    }

    fun decide(id: UUID, etat: String, motif: String): Piece {
        jdbc.sql("UPDATE pieces SET etat = ?, motif = ?, traitee_le = ? WHERE id = ?")
            .param(etat).param(motif).param(sql(horloge.instant())).param(id).update()
        return parId(id)!!
    }

    /** Le dossard est émis : les fichiers sont supprimés, il ne reste que la trace du dépôt. */
    fun purge(dossierId: UUID): Int =
        jdbc.sql("UPDATE pieces SET contenu = NULL, purgee_le = ? WHERE dossier_id = ? AND contenu IS NOT NULL")
            .param(sql(horloge.instant())).param(dossierId).update()

    /* ---- Le journal ---- */

    fun note(dossierId: UUID, type: String, detail: String = "", acteur: String = TITULAIRE) {
        jdbc.sql("INSERT INTO evenements (dossier_id, type, detail, acteur, cree) VALUES (?, ?, ?, ?, ?)")
            .param(dossierId).param(type).param(detail.take(500)).param(acteur).param(sql(horloge.instant())).update()
    }

    fun journal(dossierId: UUID): List<Evenement> =
        jdbc.sql("SELECT type, detail, acteur, cree FROM evenements WHERE dossier_id = ? ORDER BY id DESC LIMIT 100").param(dossierId)
            .query { rs, _ ->
                Evenement(rs.getString("type"), rs.getString("detail"), rs.getString("acteur"), rs.getObject("cree", OffsetDateTime::class.java).toInstant())
            }.list()

    private fun sql(t: Instant): OffsetDateTime = t.atOffset(ZoneOffset.UTC)

    private fun instant(rs: ResultSet, colonne: String): Instant? = rs.getObject(colonne, OffsetDateTime::class.java)?.toInstant()

    @Suppress("UNUSED_PARAMETER")
    private fun ligne(rs: ResultSet, n: Int) = Piece(
        id = rs.getObject("id", UUID::class.java), dossierId = rs.getObject("dossier_id", UUID::class.java),
        type = rs.getString("type"), nom = rs.getString("nom"), mime = rs.getString("mime"), taille = rs.getInt("taille"),
        sha256 = rs.getString("sha256"), etat = rs.getString("etat"), motif = rs.getString("motif"),
        deposeeLe = instant(rs, "deposee_le")!!, traiteeLe = instant(rs, "traitee_le"), purgeeLe = instant(rs, "purgee_le"),
    )

    companion object {
        const val TITULAIRE = "titulaire"
        const val ORGANISATION = "organisation"
        const val CONTROLE = "controle"
        const val TAILLE_MAX = 5 * 1024 * 1024
        const val NOMBRE_MAX = 6
        private const val COLONNES = "id, dossier_id, type, nom, mime, taille, sha256, etat, motif, deposee_le, traitee_le, purgee_le"

        /** Le type réel du fichier, lu dans ses premiers octets : l'extension et l'en-tête du navigateur ne font pas foi. */
        fun mime(contenu: ByteArray): String? = when {
            commence(contenu, 0x25, 0x50, 0x44, 0x46, 0x2D) -> "application/pdf"
            commence(contenu, 0xFF, 0xD8, 0xFF) -> "image/jpeg"
            commence(contenu, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> "image/png"
            else -> null
        }

        private fun commence(contenu: ByteArray, vararg octets: Int): Boolean =
            contenu.size >= octets.size && octets.indices.all { contenu[it] == octets[it].toByte() }

        /** Un nom de fichier sans chemin ni caractère de contrôle, pour l'afficher et le rendre en téléchargement. */
        fun nomPropre(nom: String?): String =
            (nom ?: "").substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\p{Cntrl}\"<>|:*?]"), "").trim().take(120).ifEmpty { "piece" }
    }
}
