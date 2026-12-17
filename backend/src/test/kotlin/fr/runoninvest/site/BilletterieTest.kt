package fr.runoninvest.site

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
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/* Le dossier complet et la billetterie des dossards, contre le vrai serveur et
   un vrai PostgreSQL : détails du dossier, dépôt et instruction des pièces,
   règlement → billet, code scellé, retrait une seule fois (même lu à huit
   postes en même temps), changement de distance, cession, jauge, suppression.

   La jauge est réglée à trois dossards pour la toucher. Les adresses de ce
   test portent une marque qui lui est propre : il ne compte que ses lignes,
   et peut tourner avant ou après les autres. Lancer : ./gradlew test */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "roi.entreprises-url=",   // pas de répertoire des entreprises ici : voir EntreprisesTest
        "spring.datasource.url=jdbc:postgresql://\${PGHOST:localhost}:\${PGPORT:5432}/\${ROI_TEST_DB:roi_test}",
        "roi.admin-token=jeton-admin-de-test",
        "roi.controle-token=jeton-des-postes",
        "roi.billet-secret=secret-des-billets-de-test",
        "roi.jauge=3",
    ],
)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BilletterieTest {

    @LocalServerPort
    private var port: Int = 0

    @Autowired
    private lateinit var jdbc: JdbcClient

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    class Reponse(val statut: Int, val entetes: java.net.http.HttpHeaders, val octets: ByteArray, private val json: JsonMapper) {
        val texte: String get() = String(octets, Charsets.UTF_8)
        val corps: JsonNode get() = json.readTree(texte)
        fun entete(nom: String): String? = entetes.firstValue(nom).orElse(null)
    }

    private fun appel(methode: String, chemin: String, corps: Any? = null, cookie: String? = null, jeton: String? = null, ip: String = "10.9.0.1"): Reponse {
        val requete = HttpRequest.newBuilder(URI("http://127.0.0.1:$port$chemin"))
            .method(methode, corps?.let { HttpRequest.BodyPublishers.ofString(json.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody())
            .header("X-Forwarded-For", ip)
        if (corps != null) requete.header("Content-Type", "application/json")
        cookie?.let { requete.header("Cookie", it) }
        jeton?.let { requete.header("Authorization", "Bearer $it") }
        val r = http.send(requete.build(), HttpResponse.BodyHandlers.ofByteArray())
        return Reponse(r.statusCode(), r.headers(), r.body(), json)
    }

    private fun admin(methode: String, chemin: String, corps: Any? = null) = appel(methode, chemin, corps, jeton = ADMIN, ip = "10.9.9.9")

    private fun poste(corps: Any) = appel("POST", "/api/controle", corps, jeton = POSTES, ip = "10.9.8.8")

    /** Dépose un fichier, comme le fait le formulaire de l'espace (multipart/form-data). */
    private fun depose(cookie: String, nom: String, contenu: ByteArray, type: String? = null, ip: String = "10.9.0.1"): Reponse {
        val borne = "----roi" + System.nanoTime()
        val corps = java.io.ByteArrayOutputStream()
        type?.let { corps.write("--$borne\r\nContent-Disposition: form-data; name=\"type\"\r\n\r\n$it\r\n".toByteArray()) }
        corps.write("--$borne\r\nContent-Disposition: form-data; name=\"fichier\"; filename=\"$nom\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
        corps.write(contenu)
        corps.write("\r\n--$borne--\r\n".toByteArray())
        val requete = HttpRequest.newBuilder(URI("http://127.0.0.1:$port/api/moi/pieces"))
            .POST(HttpRequest.BodyPublishers.ofByteArray(corps.toByteArray()))
            .header("Content-Type", "multipart/form-data; boundary=$borne").header("Cookie", cookie).header("X-Forwarded-For", ip).build()
        val r = http.send(requete, HttpResponse.BodyHandlers.ofByteArray())
        return Reponse(r.statusCode(), r.headers(), r.body(), json)
    }

    /** Crée un dossier (compte + session) et rend son cookie et sa référence. */
    private fun inscrit(prenom: String, distance: String, ip: String): Pair<String, String> {
        val r = appel(
            "POST", "/api/inscription",
            mapOf(
                "prenom" to prenom, "nom" to "Billet", "email" to mail(prenom), "mdp" to "motdepasse1", "fonction" to "Fondatrice",
                "entreprise" to "Nordwind", "profil" to "entrepreneur", "voie" to "kbis", "distance" to distance, "consent" to true,
            ),
            ip = ip,
        )
        assertEquals(201, r.statut, r.texte)
        return r.entete("set-cookie")!!.substringBefore(';') to r.corps["compte"]["reference"].asString()
    }

    private fun valide(reference: String) =
        assertEquals(200, admin("POST", "/api/admin/dossiers/$reference/decision", mapOf("decision" to "valide")).statut)

    private fun regle(reference: String, cle: String) = admin("POST", "/api/admin/dossiers/$reference/paiement", mapOf("cle" to cle, "moyen" to "virement"))

    private fun moi(cookie: String) = appel("GET", "/api/moi", cookie = cookie)

    // ------------------------------------------------------------ le dossier complet

    @Test @Order(1)
    fun `le dossier ouvert dit ce qui lui manque`() {
        // Ce qu'un lancement précédent aurait laissé : la jauge et les clés de règlement repartent de zéro.
        jdbc.sql("DELETE FROM controles; DELETE FROM cessions; UPDATE billets SET remplace_par = NULL; DELETE FROM billets; DELETE FROM paiements").update()
        jdbc.sql("DELETE FROM dossiers WHERE email LIKE '%@billets.test'").update()
        inscrit("Alice", "10", "10.9.0.1").let { cookieAlice = it.first; refAlice = it.second }
        val r = moi(cookieAlice)
        assertEquals(200, r.statut)
        val d = r.corps["dossier"]
        assertTrue(d["depotOuvert"].asBoolean())
        assertTrue(d["billet"].isNull)
        assertEquals(16, d["completude"]["pourcent"].asInt(), "fonction et entreprise seulement : 2 sur 12")
        assertFalse(d["completude"]["rubriques"].first { it["cle"].asString() == "justificatif" }["faite"].asBoolean())
        assertEquals("dossier_ouvert", d["historique"][0]["type"].asString())
        assertEquals("", r.corps["compte"]["details"]["telephone"].asString())
    }

    @Test @Order(2)
    fun `les détails sont contrôlés champ par champ, puis enregistrés et normalisés`() {
        val faux = appel(
            "PATCH", "/api/moi",
            mapOf("telephone" to "abc", "naissance" to "2015-01-01", "linkedin" to "monsite.fr/moi", "factTva" to "12", "siren" to "123456789", "santeType" to "pps", "santeNumero" to ""),
            cookieAlice,
        )
        assertEquals(422, faux.statut)
        for (k in listOf("telephone", "naissance", "linkedin", "factTva", "siren", "santeNumero")) assertTrue(faux.corps["champs"].has(k), k)
        assertEquals("", moi(cookieAlice).corps["compte"]["details"]["telephone"].asString(), "rien n'est écrit quand un champ est faux")

        val bon = appel(
            "PATCH", "/api/moi",
            mapOf(
                "telephone" to "06 12 34 56 78", "naissance" to "1988-04-12", "genre" to "f", "nationalite" to "Française",
                "ville" to "Paris", "pays" to "France", "secteur" to "tech", "linkedin" to "www.linkedin.com/in/alice-billet",
                "urgenceNom" to "Marc Billet", "urgenceTel" to "0033 6 98 76 54 32", "santeType" to "pps", "santeNumero" to "p1a 2b3 c4d",
                "factNom" to "Nordwind SAS", "factTva" to "fr 12 345678901", "siren" to "732 829 320", "regime" to "vegetarien",
            ),
            cookieAlice,
        )
        assertEquals(200, bon.statut, bon.texte)
        val x = bon.corps["compte"]["details"]
        assertEquals("0612345678", x["telephone"].asString())
        assertEquals("+33698765432", x["urgenceTel"].asString())
        assertEquals("1988-04-12", x["naissance"].asString())
        assertEquals("https://linkedin.com/in/alice-billet", x["linkedin"].asString())
        assertEquals("P1A2B3C4D", x["santeNumero"].asString())
        assertEquals("FR12345678901", x["factTva"].asString())
        assertEquals("732829320", bon.corps["compte"]["siren"].asString())
        // Tout est complet, sauf le justificatif professionnel : 11 sur 12.
        assertEquals(91, bon.corps["dossier"]["completude"]["pourcent"].asInt())
    }

    // ---------------------------------------------------------------- les pièces

    @Test @Order(10)
    fun `seuls un PDF ou une image passent, et le premier dépôt fait avancer le dossier`() {
        assertEquals(401, depose("roi_session=" + "0".repeat(64), "kbis.pdf", PDF).statut)
        val texte = depose(cookieAlice, "kbis.pdf", "ceci n'est pas un PDF".toByteArray())
        assertEquals(422, texte.statut)
        assertTrue(texte.corps["champs"].has("fichier"))
        // Un exécutable renommé en .pdf : c'est le contenu qui fait foi, pas le nom.
        assertEquals(422, depose(cookieAlice, "kbis.pdf", byteArrayOf(0x4D, 0x5A, 0x00, 0x01)).statut)

        val r = depose(cookieAlice, "../../Kbis Nordwind.pdf", PDF, "kbis")
        assertEquals(201, r.statut, r.texte)
        assertEquals("Kbis Nordwind.pdf", r.corps["piece"]["nom"].asString(), "le chemin est retiré du nom")
        assertEquals("application/pdf", r.corps["piece"]["mime"].asString())
        assertEquals("justificatif", r.corps["compte"]["etat"].asString())
        assertEquals(100, r.corps["dossier"]["completude"]["pourcent"].asInt())
        pieceAlice = r.corps["piece"]["id"].asString()

        assertEquals(422, depose(cookieAlice, "copie.pdf", PDF).statut, "la même pièce ne se dépose pas deux fois")
    }

    @Test @Order(11)
    fun `une pièce ne se relit que par son titulaire et par l'administration`() {
        val r = appel("GET", "/api/moi/pieces/$pieceAlice", cookie = cookieAlice)
        assertEquals(200, r.statut)
        assertContentEquals(PDF, r.octets)
        assertEquals("application/pdf", r.entete("content-type"))
        assertTrue("sandbox" in r.entete("content-security-policy")!!)

        inscrit("Bob", "5", "10.9.0.2").let { cookieBob = it.first; refBob = it.second }
        assertEquals(404, appel("GET", "/api/moi/pieces/$pieceAlice", cookie = cookieBob, ip = "10.9.0.2").statut)
        assertEquals(404, appel("DELETE", "/api/moi/pieces/$pieceAlice", cookie = cookieBob, ip = "10.9.0.2").statut)
        assertEquals(401, appel("GET", "/api/moi/pieces/$pieceAlice").statut)

        assertEquals(404, appel("GET", "/api/admin/pieces/$pieceAlice").statut)
        assertEquals(404, appel("GET", "/api/admin/pieces/$pieceAlice", jeton = POSTES).statut, "le jeton des postes n'ouvre pas les dossiers")
        assertContentEquals(PDF, admin("GET", "/api/admin/pieces/$pieceAlice").octets)
    }

    @Test @Order(12)
    fun `l'organisation demande un complément, puis valide - le titulaire le lit dans son espace`() {
        assertEquals(404, appel("POST", "/api/admin/dossiers/$refAlice/decision", mapOf("decision" to "valide")).statut)
        assertEquals(422, admin("POST", "/api/admin/pieces/$pieceAlice", mapOf("decision" to "refusee")).statut, "un refus se motive")
        assertEquals(200, admin("POST", "/api/admin/pieces/$pieceAlice", mapOf("decision" to "refusee", "motif" to "Kbis de plus de trois mois")).statut)
        val complement = admin("POST", "/api/admin/dossiers/$refAlice/decision", mapOf("decision" to "complement", "motif" to "Merci de déposer un Kbis récent."))
        assertEquals(200, complement.statut, complement.texte)
        assertEquals("demande", complement.corps["compte"]["etat"].asString())

        var m = moi(cookieAlice).corps
        assertEquals("Merci de déposer un Kbis récent.", m["dossier"]["decisionMotif"].asString())
        assertEquals("refusee", m["dossier"]["pieces"][0]["etat"].asString())
        assertEquals("Kbis de plus de trois mois", m["dossier"]["pieces"][0]["motif"].asString())
        assertFalse(m["dossier"]["completude"]["rubriques"].first { it["cle"].asString() == "justificatif" }["faite"].asBoolean(), "une pièce refusée ne compte pas")

        val r = depose(cookieAlice, "kbis-recent.png", PNG, "kbis")
        assertEquals(201, r.statut, r.texte)
        assertEquals("justificatif", r.corps["compte"]["etat"].asString())
        assertEquals("", r.corps["dossier"]["decisionMotif"].asString(), "le complément est fourni : la demande s'efface")

        assertEquals(409, regle(refAlice, "VIR-TROP-TOT").statut, "pas de règlement avant la validation")
        valide(refAlice)
        m = moi(cookieAlice).corps
        assertEquals("valide", m["compte"]["etat"].asString())
        assertFalse(m["dossier"]["depotOuvert"].asBoolean())
        assertEquals(409, depose(cookieAlice, "autre.png", PNG + 1.toByte()).statut, "un dossier validé n'attend plus de pièce")
    }

    @Test @Order(13)
    fun `une fois le dossier validé, l'identité ne se change plus seule`() {
        val r = appel("PATCH", "/api/moi", mapOf("prenom" to "Zoé", "nom" to "Autre", "naissance" to "1990-01-01", "fonction" to "CEO"), cookieAlice)
        assertEquals(422, r.statut)
        for (k in listOf("prenom", "nom", "naissance")) assertTrue(r.corps["champs"].has(k), k)
        // Le reste se modifie toujours, et renvoyer la même identité ne gêne pas.
        val c = appel("PATCH", "/api/moi", mapOf("prenom" to "Alice", "nom" to "Billet", "fonction" to "CEO"), cookieAlice)
        assertEquals(200, c.statut)
        assertEquals("CEO", c.corps["compte"]["fonction"].asString())
    }

    // -------------------------------------------------------------- la billetterie

    @Test @Order(20)
    fun `un règlement émet un billet, une seule fois, et les justificatifs sont supprimés`() {
        assertEquals(404, appel("POST", "/api/admin/dossiers/$refAlice/paiement", mapOf("cle" to "X"), jeton = POSTES).statut, "un poste de retrait n'émet pas de billet")
        assertEquals(422, admin("POST", "/api/admin/dossiers/$refAlice/paiement", mapOf("moyen" to "virement")).statut, "sans référence de règlement, pas de billet")

        val r = regle(refAlice, "VIR-2027-0001")
        assertEquals(200, r.statut, r.texte)
        assertEquals("paye", r.corps["compte"]["etat"].asString())
        val billet = r.corps["billets"][0]
        numeroAlice = billet["numero"].asInt()
        assertTrue(numeroAlice in 10001..49999, "un dossard du 10 km commence par 1")
        assertEquals("emis", billet["etat"].asString())
        assertTrue(billet["code"].isNull, "le code n'appartient qu'au titulaire")
        assertEquals(r.corps["compte"]["vague"]["prix"].asInt() * 100, r.corps["dossier"]["paiements"][0]["montant"].asInt(), "à défaut de montant : le tarif garanti, en centimes")

        // Le même règlement rejoué : le même billet. Un autre règlement sur le même dossier : refusé.
        assertEquals(numeroAlice, regle(refAlice, "VIR-2027-0001").corps["billets"][0]["numero"].asInt())
        assertEquals(409, regle(refAlice, "VIR-2027-0002").statut)
        assertEquals(1, jdbc.sql("SELECT COUNT(*) FROM billets WHERE reference = ?").param(refAlice).query(Int::class.java).single())
        assertEquals(1, jdbc.sql("SELECT COUNT(*) FROM paiements WHERE reference = ?").param(refAlice).query(Int::class.java).single())

        // Le dossard est confirmé : les fichiers sont supprimés, la trace du dépôt reste.
        assertEquals(410, appel("GET", "/api/moi/pieces/$pieceAlice", cookie = cookieAlice).statut)
        assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM pieces p JOIN dossiers d ON d.id = p.dossier_id WHERE d.reference = ? AND p.contenu IS NOT NULL").param(refAlice).query(Int::class.java).single())
        assertTrue(moi(cookieAlice).corps["dossier"]["pieces"].all { it["supprimee"].asBoolean() })
    }

    @Test @Order(21)
    fun `le titulaire lit son billet et son QR, l'application lit le numéro de dossard`() {
        val b = moi(cookieAlice).corps["dossier"]["billet"]
        assertEquals(numeroAlice, b["numero"].asInt())
        codeAlice = b["code"].asString()
        assertTrue(Regex("^ROI1\\.$numeroAlice\\.[A-Za-z0-9_-]{12}\\.[A-Za-z0-9_-]{22}$").matches(codeAlice), codeAlice)
        assertEquals(0, b["alertes"].size(), "PPS, contact d'urgence et date de naissance sont renseignés")

        val qr = appel("GET", "/api/moi/billet/qr.svg", cookie = cookieAlice)
        assertEquals(200, qr.statut)
        assertTrue(qr.entete("content-type")!!.startsWith("image/svg+xml"))
        assertTrue(qr.texte.startsWith("<svg") && "<path" in qr.texte)
        assertEquals("no-store", qr.entete("cache-control"))
        assertEquals(401, appel("GET", "/api/moi/billet/qr.svg").statut)
        assertEquals(404, appel("GET", "/api/moi/billet/qr.svg", cookie = cookieBob, ip = "10.9.0.2").statut, "pas de billet, pas de QR")

        val app = appel("GET", "/api/dossier?reference=$refAlice&email=${mail("Alice")}", ip = "10.9.0.30")
        assertEquals(numeroAlice, app.corps["dossier"]["dossard"].asInt())
        assertFalse(app.texte.contains("ROI1."), "le code ne sort jamais par l'application")
    }

    @Test @Order(22)
    fun `le contrôle refuse ce qui n'est pas un billet, et un code renouvelé périme l'ancien`() {
        assertEquals(404, appel("POST", "/api/controle", mapOf("code" to codeAlice)).statut, "pas de contrôle sans jeton")
        assertEquals(404, appel("GET", "/api/controle", jeton = "faux").statut)
        assertEquals(200, appel("GET", "/api/controle", jeton = POSTES).statut)

        // Un code fabriqué à partir du numéro de dossard, sans le secret : refusé.
        val faux = poste(mapOf("code" to "ROI1.$numeroAlice.AAAAAAAAAAAA.AAAAAAAAAAAAAAAAAAAAAA", "retrait" to true))
        assertEquals(200, faux.statut)
        assertEquals("invalide", faux.corps["resultat"].asString())
        assertFalse(faux.corps["ok"].asBoolean())
        // Le sceau d'un billet ne vaut pas pour un autre numéro.
        assertEquals("invalide", poste(mapOf("code" to codeAlice.replace(".$numeroAlice.", ".${numeroAlice + 1}."), "retrait" to true)).corps["resultat"].asString())
        assertEquals("inconnu", poste(mapOf("numero" to 49_999)).corps["resultat"].asString())

        // Lecture seule : le billet est valable, rien n'est retiré.
        val vu = poste(mapOf("code" to codeAlice))
        assertEquals("valable", vu.corps["resultat"].asString())
        assertEquals("Alice", vu.corps["titulaire"]["prenom"].asString())
        assertFalse(vu.corps["titulaire"].has("email"))

        val neuf = appel("POST", "/api/moi/billet/code", cookie = cookieAlice).corps["dossier"]["billet"]["code"].asString()
        assertNotEquals(codeAlice, neuf)
        assertEquals("perime", poste(mapOf("code" to codeAlice, "retrait" to true)).corps["resultat"].asString())
        assertEquals("valable", poste(mapOf("code" to neuf)).corps["resultat"].asString())
        codeAlice = neuf
    }

    @Test @Order(23)
    fun `sans PPS ni licence au dossier, le dossard reste au poste`() {
        val sans = appel("PATCH", "/api/moi", mapOf("santeType" to "", "santeNumero" to ""), cookieAlice)
        assertEquals(200, sans.statut, sans.texte)
        assertTrue(sans.corps["dossier"]["billet"]["alertes"].any { "PPS" in it.asString() })
        assertFalse(sans.corps["dossier"]["completude"]["rubriques"].first { it["cle"].asString() == "course" }["faite"].asBoolean())
        // Le billet est bon, et le poste le voit ; mais il ne remet rien.
        val vu = poste(mapOf("code" to codeAlice))
        assertEquals("valable", vu.corps["resultat"].asString())
        assertTrue(vu.corps["alertes"].any { "PPS" in it.asString() })
        val refus = poste(mapOf("code" to codeAlice, "retrait" to true))
        assertEquals("incomplet", refus.corps["resultat"].asString())
        assertFalse(refus.corps["ok"].asBoolean())
        assertTrue("PPS" in refus.corps["message"].asString())
        assertEquals("emis", moi(cookieAlice).corps["dossier"]["billet"]["etat"].asString(), "rien n'a été retiré")
        // Le titulaire le renseigne depuis son téléphone : le billet se relit, et passe (test suivant).
        assertEquals(200, appel("PATCH", "/api/moi", mapOf("santeType" to "pps", "santeNumero" to "P1A2B3C4D"), cookieAlice).statut)
        assertTrue(moi(cookieAlice).corps["dossier"]["billet"]["alertes"].none { "PPS" in it.asString() })
    }

    @Test @Order(24)
    fun `huit postes lisent le même billet au même instant - un seul remet le dossard`() {
        val depart = CountDownLatch(1)
        val postes = Executors.newFixedThreadPool(8)
        val resultats = (1..8).map { i ->
            postes.submit(Callable {
                depart.await()
                appel("POST", "/api/controle", mapOf("code" to codeAlice, "retrait" to true, "poste" to "P$i"), jeton = POSTES, ip = "10.9.8.$i").corps["resultat"].asString()
            })
        }
        depart.countDown()
        val lus = resultats.map { it.get() }
        postes.shutdown()
        assertEquals(1, lus.count { it == "retire" }, lus.toString())
        assertEquals(7, lus.count { it == "deja_retire" }, lus.toString())

        val encore = poste(mapOf("code" to codeAlice, "retrait" to true))
        assertEquals("deja_retire", encore.corps["resultat"].asString())
        assertTrue("déjà retiré" in encore.corps["message"].asString())
        // Tout est consigné, et le retrait figure au journal du titulaire.
        assertEquals(1, jdbc.sql("SELECT COUNT(*) FROM controles WHERE numero = ? AND resultat = 'retire'").param(numeroAlice).query(Int::class.java).single())
        val m = moi(cookieAlice).corps["dossier"]
        assertEquals("retire", m["billet"]["etat"].asString())
        assertTrue(m["billet"]["code"].isNull, "un dossard retiré n'a plus de code à présenter")
        assertEquals("dossard_retire", m["historique"][0]["type"].asString())
        assertEquals(404, appel("GET", "/api/moi/billet/qr.svg", cookie = cookieAlice).statut)
        // Un dossard remis ne s'annule plus et ne se cède plus.
        assertEquals(409, admin("POST", "/api/admin/billets/$numeroAlice/annulation", mapOf("motif" to "erreur")).statut)
        assertEquals(409, appel("POST", "/api/moi/billet/cession", mapOf("email" to "x@billets.test"), cookieAlice).statut)
    }

    @Test @Order(31)
    fun `la distance d'un billet émis ne se change qu'avec l'organisation - nouveau numéro, ancien code refusé`() {
        valide(refBob)
        val r = regle(refBob, "VIR-2027-0003")
        assertEquals(200, r.statut, r.texte)
        val ancien = r.corps["billets"][0]["numero"].asInt()
        assertTrue(ancien in 50001..89999, "un dossard du 5 km commence par 5")
        val ancienCode = moi(cookieBob).corps["dossier"]["billet"]["code"].asString()

        val seul = appel("PATCH", "/api/moi", mapOf("distance" to "10"), cookieBob, ip = "10.9.0.2")
        assertEquals(422, seul.statut)
        assertTrue(seul.corps["champs"].has("distance"))

        val change = admin("POST", "/api/admin/billets/$ancien/distance", mapOf("distance" to "10"))
        assertEquals(200, change.statut, change.texte)
        numeroBob = change.corps["billet"]["numero"].asInt()
        assertTrue(numeroBob in 10001..49999 && numeroBob != numeroAlice)
        assertEquals("10", moi(cookieBob).corps["compte"]["distance"].asString())
        assertEquals("remplace", poste(mapOf("code" to ancienCode, "retrait" to true)).corps["resultat"].asString())
        assertEquals(409, admin("POST", "/api/admin/billets/$ancien/distance", mapOf("distance" to "5")).statut, "un billet clos ne bouge plus")
    }

    @Test @Order(41)
    fun `le dossard ne se cède qu'à une personne dont le dossier est validé, et qui l'accepte`() {
        // Carla se préinscrit (elle a donc un jeton pour l'application), puis constitue son dossier.
        val pre = appel(
            "POST", "/api/preinscription",
            mapOf("prenom" to "Carla", "nom" to "Billet", "email" to mail("Carla"), "fonction" to "DG", "entreprise" to "Sud", "distance" to "5", "consent" to true),
            ip = "10.9.0.3",
        )
        assertEquals(201, pre.statut, pre.texte)
        jetonCarla = pre.corps["jeton"].asString()
        inscrit("Carla", "5", "10.9.0.3").let { cookieCarla = it.first; refCarla = it.second }

        assertEquals(422, appel("POST", "/api/moi/billet/cession", mapOf("email" to mail("Bob")), cookieBob, ip = "10.9.0.2").statut, "pas à soi-même")
        assertEquals(409, appel("POST", "/api/moi/billet/cession", mapOf("email" to mail("Bob")), cookieCarla, ip = "10.9.0.3").statut, "sans dossard, rien à céder")
        val propose = appel("POST", "/api/moi/billet/cession", mapOf("email" to mail("Carla").uppercase()), cookieBob, ip = "10.9.0.2")
        assertEquals(200, propose.statut, propose.texte)
        assertEquals(mail("Carla"), propose.corps["dossier"]["cession"]["email"].asString())

        // Carla voit la proposition, mais son dossier n'est pas encore validé.
        val recue = moi(cookieCarla).corps["dossier"]["cessionsRecues"]
        assertEquals(1, recue.size())
        assertEquals("Bob B.", recue[0]["de"].asString())
        assertFalse(recue[0]["possible"].asBoolean())
        val cession = recue[0]["id"].asString()
        assertEquals(409, appel("POST", "/api/moi/cessions/$cession/acceptation", cookie = cookieCarla, ip = "10.9.0.3").statut)
        // Personne d'autre ne peut l'accepter, et la réponse ne dit pas qu'elle existe.
        assertEquals(404, appel("POST", "/api/moi/cessions/$cession/acceptation", cookie = cookieAlice).statut)

        valide(refCarla)
        val codeBob = moi(cookieBob).corps["dossier"]["billet"]["code"].asString()
        val accepte = appel("POST", "/api/moi/cessions/$cession/acceptation", cookie = cookieCarla, ip = "10.9.0.3")
        assertEquals(200, accepte.statut, accepte.texte)
        assertEquals("paye", accepte.corps["compte"]["etat"].asString())
        numeroCarla = accepte.corps["dossier"]["billet"]["numero"].asInt()
        assertTrue(numeroCarla in 50001..89999, "Carla court le 5 km : elle reçoit son propre numéro")
        assertEquals("Carla", accepte.corps["dossier"]["billet"]["prenom"].asString())

        // Bob n'a plus de dossard ; son dossier reste validé. Son ancien code ne passe plus.
        val bob = moi(cookieBob).corps
        assertEquals("valide", bob["compte"]["etat"].asString())
        assertTrue(bob["dossier"]["billet"].isNull)
        assertEquals("cede", poste(mapOf("code" to codeBob, "retrait" to true)).corps["resultat"].asString())
        assertEquals(404, appel("POST", "/api/moi/cessions/$cession/acceptation", cookie = cookieCarla, ip = "10.9.0.3").statut, "une cession ne se rejoue pas")
        assertEquals(0, jdbc.sql("SELECT montant FROM paiements WHERE cle = ?").param("cession:$cession").query(Int::class.java).single())
    }

    @Test @Order(51)
    fun `la jauge n'est jamais dépassée, même quand deux règlements arrivent ensemble`() {
        // Trois dossards à l'édition (réglage du test). Alice et Carla ont le leur : il en reste un.
        val (_, refDan) = inscrit("Dan", "10", "10.9.0.4")
        valide(refDan)
        val etat = appel("GET", "/api/controle", jeton = POSTES).corps
        assertEquals(3, etat["jauge"].asInt())
        assertEquals(2, etat["enCours"].asInt())
        assertEquals(1, etat["restants"].asInt())
        assertEquals(1, etat["retires"].asInt())

        val depart = CountDownLatch(1)
        val guichets = Executors.newFixedThreadPool(2)
        val envois = listOf(refBob to "VIR-2027-0010", refDan to "VIR-2027-0011").map { (ref, cle) ->
            guichets.submit(Callable { depart.await(); regle(ref, cle).statut })
        }
        depart.countDown()
        val statuts = envois.map { it.get() }.sorted()
        guichets.shutdown()
        assertEquals(listOf(200, 409), statuts)
        assertEquals(3, jdbc.sql("SELECT COUNT(*) FROM billets WHERE etat IN ('emis', 'retire') AND reference IN (?, ?, ?, ?)").param(refAlice).param(refBob).param(refCarla).param(refDan).query(Int::class.java).single())
        val complet = regle(if (moi(cookieBob).corps["compte"]["etat"].asString() == "paye") refDan else refBob, "VIR-2027-0012")
        assertEquals(409, complet.statut)
        assertTrue("Complet" in complet.corps["erreur"].asString())
    }

    @Test @Order(61)
    fun `supprimer son compte clôt le billet - le numéro n'est pas réattribué, le règlement reste`() {
        val r = appel("POST", "/api/app/suppression", mapOf("jeton" to jetonCarla), ip = "10.9.0.3")
        assertEquals(200, r.statut, r.texte)
        assertEquals("annule", jdbc.sql("SELECT etat FROM billets WHERE numero = ?").param(numeroCarla).query(String::class.java).single())
        assertEquals(1, jdbc.sql("SELECT COUNT(*) FROM paiements WHERE reference = ? AND dossier_id IS NULL").param(refCarla).query(Int::class.java).single())
        assertEquals("annule", poste(mapOf("numero" to numeroCarla, "retrait" to true)).corps["resultat"].asString())

        // La place rendue se revend, sous un autre numéro ; l'annulation rend aussi la sienne.
        val libre = jdbc.sql("SELECT reference FROM dossiers WHERE etat = 'valide' AND email LIKE '%@billets.test'").query(String::class.java).single()
        val emis = regle(libre, "VIR-2027-0020")
        assertEquals(200, emis.statut, emis.texte)
        val numero = emis.corps["billets"].first { it["etat"].asString() == "emis" }["numero"].asInt()
        assertNotEquals(numeroCarla, numero)
        assertEquals(422, admin("POST", "/api/admin/billets/$numero/annulation", mapOf("rembourse" to true)).statut, "une annulation se motive")
        val annule = admin("POST", "/api/admin/billets/$numero/annulation", mapOf("motif" to "Désistement", "rembourse" to true))
        assertEquals(200, annule.statut, annule.texte)
        assertEquals("valide", annule.corps["dossier"]["compte"]["etat"].asString())
        assertEquals("rembourse", jdbc.sql("SELECT etat FROM paiements WHERE cle = 'VIR-2027-0020'").query(String::class.java).single())

        // La liste de secours des postes : tous les billets, clos compris, sans aucun code.
        val csv = admin("GET", "/api/admin/billets?format=csv")
        assertEquals(200, csv.statut)
        assertTrue("numero;etat;distance" in csv.texte && "\"$numeroAlice\";\"retire\"" in csv.texte, csv.texte)
        assertFalse("ROI1." in csv.texte)
        assertEquals(404, appel("GET", "/api/admin/billets", jeton = POSTES).statut)
    }

    companion object {
        private const val ADMIN = "jeton-admin-de-test"
        private const val POSTES = "jeton-des-postes"
        private val PDF = "%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF\n".toByteArray()
        private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52)

        private fun mail(prenom: String) = "${prenom.lowercase()}@billets.test"

        private var cookieAlice = ""; private var refAlice = ""; private var pieceAlice = ""; private var numeroAlice = 0; private var codeAlice = ""
        private var cookieBob = ""; private var refBob = ""; private var numeroBob = 0
        private var cookieCarla = ""; private var refCarla = ""; private var jetonCarla = ""; private var numeroCarla = 0
    }
}
