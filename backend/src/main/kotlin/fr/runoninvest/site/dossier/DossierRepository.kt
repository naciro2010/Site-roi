package fr.runoninvest.site.dossier

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.sql.ResultSet
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID

/* Le seul endroit qui parle SQL pour les dossiers. */
@Repository
class DossierRepository(private val jdbc: JdbcClient, private val horloge: Clock) {

    private val hasard = SecureRandom()

    fun parId(id: UUID): Dossier? =
        jdbc.sql("SELECT * FROM dossiers WHERE id = ?").param(id).query(::ligne).optional().orElse(null)

    fun parEmail(email: String): Dossier? =
        jdbc.sql("SELECT * FROM dossiers WHERE email = ?").param(email).query(::ligne).optional().orElse(null)

    fun parJeton(jeton: String): Dossier? =
        jdbc.sql("SELECT * FROM dossiers WHERE jeton = ?").param(jeton).query(::ligne).optional().orElse(null)

    fun parCodeInvitation(code: String): Dossier? =
        jdbc.sql("SELECT * FROM dossiers WHERE code_invitation = ?").param(code).query(::ligne).optional().orElse(null)

    /** Celles et ceux que ce membre a invités, du plus récent au plus ancien. */
    fun invitesPar(parrainId: UUID): List<Dossier> =
        jdbc.sql("SELECT * FROM dossiers WHERE parrain_id = ? ORDER BY cree DESC").param(parrainId).query(::ligne).list()

    fun parReferenceSeule(reference: String): Dossier? =
        jdbc.sql("SELECT * FROM dossiers WHERE reference = ?").param(reference).query(::ligne).optional().orElse(null)

    /** La ligne, verrouillée jusqu'à la fin de la transaction : tout ce qui touche à un billet passe par là. */
    fun verrouille(id: UUID): Dossier? =
        jdbc.sql("SELECT * FROM dossiers WHERE id = ? FOR UPDATE").param(id).query(::ligne).optional().orElse(null)

    fun parReference(reference: String, email: String): Dossier? =
        jdbc.sql("SELECT * FROM dossiers WHERE reference = ? AND email = ?")
            .param(reference).param(email).query(::ligne).optional().orElse(null)

    fun liste(etat: String? = null): List<Dossier> =
        if (etat == null) jdbc.sql("SELECT * FROM dossiers ORDER BY cree, reference").query(::ligne).list()
        else jdbc.sql("SELECT * FROM dossiers WHERE etat = ? ORDER BY cree, reference").param(etat).query(::ligne).list()

    fun parEtat(): Map<String, Long> =
        jdbc.sql("SELECT etat, COUNT(*) AS n FROM dossiers GROUP BY etat ORDER BY etat")
            .query { rs, _ -> rs.getString("etat") to rs.getLong("n") }.list().toMap()

    /** Crée une ligne : attribue l'id, la référence (séquence PostgreSQL) et le jeton d'onboarding.
     *  Une adresse déjà présente lève DuplicateKeyException (contrainte UNIQUE sur email). */
    @Transactional
    fun cree(n: NouveauDossier): Dossier {
        val maintenant = horloge.instant()
        val id = n.id ?: UUID.randomUUID()
        val reference = n.reference
            ?: ("E01-" + jdbc.sql("SELECT nextval('dossier_numero')").query(Long::class.java).single().toString().padStart(6, '0'))
        jdbc.sql(
            """
            INSERT INTO dossiers (id, reference, email, mdp, prenom, nom, fonction, entreprise, profil, voie, siren, objectif,
              distance, sas, formule, vague_code, vague_nom, vague_prix, etat, jeton, source, consenti_le, preinscrit_le,
              inscrit_le, cree, maj, code_invitation, parrain_id)
            VALUES (:id, :reference, :email, :mdp, :prenom, :nom, :fonction, :entreprise, :profil, :voie, :siren, :objectif,
              :distance, :sas, :formule, :vagueCode, :vagueNom, :vaguePrix, :etat, :jeton, :source, :consentiLe, :preinscritLe,
              :inscritLe, :cree, :maj, :codeInvitation, :parrainId)
            """,
        )
            .param("id", id).param("reference", reference).param("email", n.email).param("mdp", n.mdp)
            .param("prenom", n.prenom).param("nom", n.nom).param("fonction", n.fonction).param("entreprise", n.entreprise)
            .param("profil", n.profil).param("voie", n.voie).param("siren", n.siren).param("objectif", n.objectif)
            .param("distance", n.distance).param("sas", n.sas).param("formule", n.formule)
            .param("vagueCode", n.vague.code).param("vagueNom", n.vague.nom).param("vaguePrix", n.vague.prix)
            .param("etat", n.etat).param("jeton", nouveauJeton()).param("source", n.source)
            .param("consentiLe", sql(n.cree ?: maintenant)).param("preinscritLe", sql(n.preinscritLe))
            .param("inscritLe", sql(n.inscritLe)).param("cree", sql(n.cree ?: maintenant)).param("maj", sql(n.maj ?: maintenant))
            .param("codeInvitation", nouveauCode()).param("parrainId", n.parrainId)
            .update()
        return parId(id)!!
    }

    /** Met à jour les colonnes autorisées, et rien d'autre. `maj` suit toujours. */
    @Transactional
    fun maj(id: UUID, champs: Map<String, Any?>): Dossier {
        val cles = champs.keys.filter { it in MODIFIABLES }
        val affectations = (cles.map { "$it = :$it" } + "maj = :maj").joinToString(", ")
        var requete = jdbc.sql("UPDATE dossiers SET $affectations WHERE id = :id")
            .param("id", id).param("maj", sql(horloge.instant()))
        for (cle in cles) {
            val valeur = champs[cle]
            requete = requete.param(cle, if (valeur is Instant) sql(valeur) else valeur)
        }
        requete.update()
        return parId(id)!!
    }

    /** Supprime le dossier. Ses sessions tombent avec lui ; ses invités gardent leur dossier, sans parrain. */
    @Transactional
    fun supprime(id: UUID): Boolean = jdbc.sql("DELETE FROM dossiers WHERE id = ?").param(id).update() > 0

    fun signale(dossier: Dossier?, cible: String, motif: String, detail: String) {
        jdbc.sql("INSERT INTO signalements (dossier_id, reference, cible, motif, detail, cree) VALUES (?, ?, ?, ?, ?, ?)")
            .param(dossier?.id).param(dossier?.reference ?: "").param(cible).param(motif).param(detail).param(sql(horloge.instant()))
            .update()
    }

    fun signalements(): List<Map<String, Any?>> =
        jdbc.sql("SELECT id, reference, cible, motif, detail, traite_le, cree FROM signalements ORDER BY cree DESC")
            .query { rs, _ ->
                mapOf(
                    "id" to rs.getLong("id"), "reference" to rs.getString("reference"), "cible" to rs.getString("cible"),
                    "motif" to rs.getString("motif"), "detail" to rs.getString("detail"),
                    "traite_le" to (instant(rs, "traite_le")?.toString() ?: ""), "cree" to instant(rs, "cree").toString(),
                )
            }.list()

    /** Après une reprise : la séquence repart au-dessus de la plus haute référence présente. */
    fun recaleNumero() {
        jdbc.sql(
            """
            SELECT setval('dossier_numero', GREATEST(
              (SELECT last_value FROM dossier_numero),
              COALESCE((SELECT MAX(substring(reference FROM 'E01-(\d+)')::bigint) FROM dossiers), 1000)))
            """,
        ).query(Long::class.java).single()
    }

    private fun nouveauJeton(): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also(hasard::nextBytes))

    /** Huit caractères faciles à dicter : ni 0/O, ni 1/I/L. */
    private fun nouveauCode(): String = (1..8).map { ALPHABET[hasard.nextInt(ALPHABET.length)] }.joinToString("")

    private fun sql(t: Instant?): OffsetDateTime? = t?.atOffset(ZoneOffset.UTC)

    private fun instant(rs: ResultSet, colonne: String): Instant? =
        rs.getObject(colonne, OffsetDateTime::class.java)?.toInstant()

    @Suppress("UNUSED_PARAMETER")
    private fun ligne(rs: ResultSet, n: Int) = Dossier(
        id = rs.getObject("id", UUID::class.java),
        reference = rs.getString("reference"),
        email = rs.getString("email"),
        mdp = rs.getString("mdp"),
        prenom = rs.getString("prenom"),
        nom = rs.getString("nom"),
        fonction = rs.getString("fonction"),
        entreprise = rs.getString("entreprise"),
        profil = rs.getString("profil"),
        voie = rs.getString("voie"),
        siren = rs.getString("siren"),
        objectif = rs.getString("objectif"),
        distance = rs.getString("distance"),
        sas = rs.getString("sas"),
        formule = rs.getString("formule"),
        vague = Vague(rs.getString("vague_code"), rs.getString("vague_nom"), rs.getInt("vague_prix")),
        etat = rs.getString("etat"),
        jeton = rs.getString("jeton"),
        source = rs.getString("source"),
        consentiLe = instant(rs, "consenti_le")!!,
        preinscritLe = instant(rs, "preinscrit_le"),
        inscritLe = instant(rs, "inscrit_le"),
        appLe = instant(rs, "app_le"),
        cree = instant(rs, "cree")!!,
        maj = instant(rs, "maj")!!,
        codeInvitation = rs.getString("code_invitation"),
        parrainId = rs.getObject("parrain_id", UUID::class.java),
        bio = rs.getString("bio"),
        details = Details(
            telephone = rs.getString("telephone"),
            naissance = rs.getObject("naissance", LocalDate::class.java),
            genre = rs.getString("genre"),
            nationalite = rs.getString("nationalite"),
            adresse = rs.getString("adresse"),
            codePostal = rs.getString("code_postal"),
            ville = rs.getString("ville"),
            pays = rs.getString("pays"),
            secteur = rs.getString("secteur"),
            linkedin = rs.getString("linkedin"),
            regime = rs.getString("regime"),
            urgenceNom = rs.getString("urgence_nom"),
            urgenceTel = rs.getString("urgence_tel"),
            santeType = rs.getString("sante_type"),
            santeNumero = rs.getString("sante_numero"),
            factNom = rs.getString("fact_nom"),
            factAdresse = rs.getString("fact_adresse"),
            factTva = rs.getString("fact_tva"),
        ),
        decisionMotif = rs.getString("decision_motif"),
        valideLe = instant(rs, "valide_le"),
        sirenVerifieLe = instant(rs, "siren_verifie_le"),
        entrepriseOfficiel = rs.getString("entreprise_officiel"),
    )

    private companion object {
        val MODIFIABLES = setOf(
            "mdp", "prenom", "nom", "fonction", "entreprise", "profil", "voie", "siren", "objectif",
            "distance", "sas", "formule", "etat", "inscrit_le", "app_le", "bio",
            "telephone", "naissance", "genre", "nationalite", "adresse", "code_postal", "ville", "pays", "secteur",
            "linkedin", "regime", "urgence_nom", "urgence_tel", "sante_type", "sante_numero",
            "fact_nom", "fact_adresse", "fact_tva", "decision_motif", "valide_le",
            "siren_verifie_le", "entreprise_officiel",
        )
        const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    }
}
