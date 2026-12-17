package fr.runoninvest.site.billet

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import fr.runoninvest.site.Proprietes
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/* Le code d'un billet, celui que porte le QR :

     ROI1.<numéro de dossard>.<aléa>.<sceau>

   Le sceau est un HMAC-SHA256 (128 bits gardés) du reste, sous un secret que
   seul le serveur connaît. Un code ne se devine donc pas, ne se fabrique pas à
   partir d'un numéro de dossard, et une copie de la base n'y suffit pas non
   plus. L'aléa change quand le titulaire renouvelle son code : l'ancien QR est
   alors refusé.

   Le secret vient de ROI_BILLET_SECRET. S'il n'est pas posé, le serveur en tire
   un au premier besoin et le garde en base (table reglages) : les billets
   restent valables d'un redémarrage à l'autre, mais le secret voyage alors avec
   les sauvegardes. En production, poser la variable. */
@Component
class Codes(private val proprietes: Proprietes, private val jdbc: JdbcClient) {

    private val hasard = SecureRandom()
    private val b64 = Base64.getUrlEncoder().withoutPadding()

    private val secret: ByteArray by lazy {
        if (proprietes.billetSecret.isNotEmpty()) proprietes.billetSecret.toByteArray(Charsets.UTF_8)
        else {
            // Deux instances qui démarrent ensemble gardent le même : la première écriture gagne.
            jdbc.sql("INSERT INTO reglages (cle, valeur) VALUES ('billet_secret', ?) ON CONFLICT (cle) DO NOTHING")
                .param(b64.encodeToString(ByteArray(32).also(hasard::nextBytes))).update()
            jdbc.sql("SELECT valeur FROM reglages WHERE cle = 'billet_secret'").query(String::class.java).single().toByteArray(Charsets.UTF_8)
        }
    }

    fun alea(): String = b64.encodeToString(ByteArray(9).also(hasard::nextBytes))

    fun code(numero: Int, alea: String): String = "$VERSION.$numero.$alea".let { "$it.${sceau(it)}" }

    /** Le numéro et l'aléa d'un code dont le sceau est juste ; `null` sinon. */
    fun lit(code: String): Pair<Int, String>? {
        val parties = code.trim().split('.')
        if (parties.size != 4 || parties[0] != VERSION) return null
        val numero = parties[1].toIntOrNull() ?: return null
        val attendu = sceau("$VERSION.$numero.${parties[2]}")
        if (!MessageDigest.isEqual(attendu.toByteArray(), parties[3].toByteArray())) return null
        return numero to parties[2]
    }

    private fun sceau(texte: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret, "HmacSHA256")) }
        return b64.encodeToString(mac.doFinal(texte.toByteArray(Charsets.UTF_8)).copyOf(16))
    }

    /** Le QR du code, en SVG : net à toutes les tailles, à l'écran comme imprimé. */
    fun qr(code: String): String {
        val grille = QRCodeWriter().encode(
            code, BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0),
        )
        val marge = 4
        val cote = grille.width + 2 * marge
        val trace = StringBuilder()
        for (y in 0 until grille.height) {
            var x = 0
            while (x < grille.width) {
                if (!grille[x, y]) { x++; continue }
                val debut = x
                while (x < grille.width && grille[x, y]) x++
                trace.append('M').append(debut + marge).append(' ').append(y + marge).append('h').append(x - debut).append("v1h-").append(x - debut).append('z')
            }
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $cote $cote\" shape-rendering=\"crispEdges\" role=\"img\" aria-label=\"Code du billet\">" +
            "<rect width=\"$cote\" height=\"$cote\" fill=\"#fff\"/><path d=\"$trace\" fill=\"#111\"/></svg>"
    }

    private companion object {
        const val VERSION = "ROI1"
    }
}
