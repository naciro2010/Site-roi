package fr.runoninvest.site.securite

import org.bouncycastle.crypto.generators.SCrypt
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat

/* Mots de passe en scrypt, sel par compte, au format `sel:clé` en hexadécimal.
   Mêmes paramètres que l'ancien serveur Node (N = 16384, r = 8, p = 1, 64 octets) :
   un compte repris de comptes.json se connecte avec son mot de passe d'origine. */
@Component
class MotsDePasse {
    private val hasard = SecureRandom()
    private val hex = HexFormat.of()

    fun hache(mdp: String): String {
        val sel = ByteArray(16).also(hasard::nextBytes)
        return hex.formatHex(sel) + ":" + hex.formatHex(cle(mdp, sel, 64))
    }

    fun verifie(mdp: String, stocke: String?): Boolean {
        val parties = stocke?.split(":") ?: return false
        if (parties.size != 2) return false
        return try {
            val attendu = hex.parseHex(parties[1])
            MessageDigest.isEqual(attendu, cle(mdp, hex.parseHex(parties[0]), attendu.size))
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    private fun cle(mdp: String, sel: ByteArray, taille: Int): ByteArray =
        SCrypt.generate(mdp.toByteArray(Charsets.UTF_8), sel, 16384, 8, 1, taille)
}
