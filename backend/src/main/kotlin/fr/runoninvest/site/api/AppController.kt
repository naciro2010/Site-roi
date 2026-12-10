package fr.runoninvest.site.api

import fr.runoninvest.site.billet.Billetterie
import fr.runoninvest.site.dossier.Dossier
import fr.runoninvest.site.dossier.DossierRepository
import fr.runoninvest.site.dossier.Referentiel
import fr.runoninvest.site.securite.GardeFou
import fr.runoninvest.site.securite.MotsDePasse
import fr.runoninvest.site.securite.Sso
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Clock

/* Le pont vers l'app R.O.I (annuaire, rencontres, sorties — toute l'année), qui
   vit sur une autre origine. Deux lectures publiques, CORS ouvert, sans cookie :

     GET /api/onboarding?jeton=…            le profil à reprendre à l'onboarding
     GET /api/dossier?reference=…&email=…   l'état du dossard, sans coordonnées
     GET /api/invitation?code=…             qui invite

   et ce que l'app écrit, toujours au nom du membre : la fin de son onboarding
   (POST /api/onboarding), son profil (PATCH /api/app/profil).

   Qui est le membre ? Avec la connexion unique (SSO_ISSUER), l'app présente un
   jeton d'accès OAuth 2.1 émis par Keycloak (`Authorization: Bearer`) : il est
   vérifié, et son adresse e-mail vérifiée désigne le dossier. Le jeton
   d'onboarding ne donne alors plus accès à rien d'autre qu'à la lecture de sa
   propre préinscription. Sans connexion unique, le jeton d'onboarding reste la
   clé, comme avant.
   Le CORS de ces routes est réglé dans web/SiteConfig.kt. */
@RestController
class AppController(
    private val dossiers: DossierRepository,
    private val gardeFou: GardeFou,
    private val motsDePasse: MotsDePasse,
    private val horloge: Clock,
    private val sso: Sso,
    private val billetterie: Billetterie,
) {
    @GetMapping("/api/onboarding")
    fun onboarding(@RequestParam(required = false) jeton: String?, requete: HttpServletRequest): Map<String, Any> =
        mapOf("onboarding" to public(parJeton(jeton, requete)))

    @PostMapping("/api/onboarding")
    fun onboardingTermine(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        var d = membre(corps?.jeton, requete)
        // Seule la première fois compte : la date ne bouge plus ensuite.
        if (d.appLe == null) d = dossiers.maj(d.id, mapOf("app_le" to horloge.instant()))
        return mapOf("onboarding" to public(d))
    }

    /* ---- L'app partage la base du site ----
       Le jeton d'onboarding est la clé de l'app : il identifie le membre pour
       tout ce qu'elle lit et écrit ici. Il s'obtient par la préinscription (sur
       le site ou sur invitation), ou par l'e-mail et le mot de passe du compte. */

    /** Le membre connecté : ce que l'app lit en entrant, puis à chaque ouverture. */
    @GetMapping("/api/app/moi")
    fun moi(requete: HttpServletRequest): Map<String, Any> = mapOf("onboarding" to public(membre(null, requete)))

    @PostMapping("/api/app/connexion")
    fun connexion(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        limite(requete)
        // Avec la connexion unique, il n'y a qu'une porte : Keycloak.
        if (sso.actif) throw ErreurApi(HttpStatus.GONE, "La connexion passe désormais par ton accès R.O.I.")
        val d = dossiers.parEmail(texte(corps?.email, 160).lowercase())
        if (d == null || !motsDePasse.verifie(corps?.mdp ?: "", d.mdp)) throw ErreurApi(HttpStatus.UNAUTHORIZED, "Adresse ou mot de passe inconnu.")
        return mapOf("onboarding" to public(d), "jeton" to d.jeton)
    }

    /** Qui invite ? Ce que l'app affiche avant le formulaire d'invitation. */
    @GetMapping("/api/invitation")
    fun invitation(@RequestParam(required = false) code: String?, requete: HttpServletRequest): Map<String, Any> {
        limite(requete)
        val c = codeInvitation(code)
        if (c.isEmpty()) throw ErreurApi(HttpStatus.BAD_REQUEST, "Code requis.")
        val parrain = dossiers.parCodeInvitation(c) ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Ce code d'invitation n'existe pas.")
        return mapOf("invitation" to mapOf("code" to parrain.codeInvitation, "parrain" to Parrain(parrain)))
    }

    /** Le code du membre et celles et ceux qu'il a invités. */
    @GetMapping("/api/app/invitations")
    fun invitations(@RequestParam(required = false) jeton: String?, requete: HttpServletRequest): Map<String, Any> {
        val d = membre(jeton, requete)
        val invites = dossiers.invitesPar(d.id).map {
            mapOf("prenom" to it.prenom, "nom" to it.nom, "fonction" to it.fonction, "entreprise" to it.entreprise, "etat" to it.etat, "le" to it.cree.toString())
        }
        return mapOf("code" to d.codeInvitation, "invites" to invites)
    }

    /** Le profil modifié dans l'app s'écrit dans la même ligne que celle du site. */
    @PatchMapping("/api/app/profil")
    fun profil(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        val d = membre(corps?.jeton, requete)
        val s = corps ?: Saisie()
        val m = linkedMapOf<String, Any?>()
        // Un champ vidé garde sa valeur ; une valeur hors liste est ignorée.
        s.prenom?.let { m["prenom"] = texte(it, 60).ifEmpty { d.prenom } }
        s.nom?.let { m["nom"] = texte(it, 60).ifEmpty { d.nom } }
        s.fonction?.let { m["fonction"] = texte(it, 80).ifEmpty { d.fonction } }
        s.entreprise?.let { m["entreprise"] = texte(it, 80).ifEmpty { d.entreprise } }
        s.profil?.let { m["profil"] = Referentiel.dansListe(it, Referentiel.PROFILS, d.profil) }
        s.objectif?.let { m["objectif"] = Referentiel.dansListe(it, Referentiel.OBJECTIFS, d.objectif) }
        s.bio?.let { m["bio"] = texte(it, 600) }
        return mapOf("onboarding" to public(dossiers.maj(d.id, m)))
    }

    /* ---- Ce que les stores exigent ----
       Supprimer son compte depuis l'app (Apple 5.1.1(v), Google Play), et
       signaler un membre ou un contenu (Apple 1.2, contenu généré par les
       utilisateurs). Les deux passent par le jeton du membre. */

    /** Supprime le dossier du membre, tout de suite et pour de bon. */
    @PostMapping("/api/app/suppression")
    fun suppression(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        val porteur = porteur(requete)
        val d = membre(corps?.jeton, requete)
        // L'accès chez Keycloak d'abord : si sa suppression échoue, rien n'est supprimé et l'app le dit.
        if (porteur != null) {
            try { sso.supprimeAcces(porteur.sujet) } catch (e: Exception) {
                journal.warn("Suppression de compte : Keycloak n'a pas supprimé l'accès ({}).", e.message)
                throw ErreurApi(HttpStatus.BAD_GATEWAY, "La suppression n'a pas pu être confirmée. Réessaie dans un instant.")
            }
        }
        // Son billet est clos d'abord : le numéro de dossard n'est pas réattribué, le règlement reste en comptabilité.
        billetterie.libere(d.id)
        dossiers.supprime(d.id)
        return mapOf("ok" to true)
    }

    /** Enregistre un signalement. Le jeton est facultatif : la démo peut signaler aussi. */
    @PostMapping("/api/app/signalement")
    fun signalement(@RequestBody(required = false) corps: Saisie?, requete: HttpServletRequest): Map<String, Any> {
        if (gardeFou.tropDEssais(requete, "ecriture", 20)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop d'envois. Réessaie dans une minute.")
        val cible = texte(corps?.name, 120)
        val motif = texte(corps?.motif, 120)
        if (cible.isEmpty() || motif.isEmpty()) throw ErreurApi(HttpStatus.UNPROCESSABLE_ENTITY, "Qui signales-tu, et pourquoi ?")
        val auteur = if (sso.actif) porteur(requete)?.let { dossiers.parEmail(it.email) }
        else texte(corps?.jeton, 80).takeIf { it.isNotEmpty() }?.let(dossiers::parJeton)
        dossiers.signale(auteur, cible, motif, texte(corps?.detail, 1000))
        return mapOf("ok" to true)
    }

    private fun public(d: Dossier) = OnboardingPublic(d, d.parrainId?.let(dossiers::parId))

    @GetMapping("/api/dossier")
    fun dossier(
        @RequestParam(required = false) reference: String?,
        @RequestParam(required = false) email: String?,
        requete: HttpServletRequest,
    ): Map<String, Any> {
        limite(requete)
        val ref = texte(reference, 20).uppercase()
        val mail = texte(email, 160).lowercase()
        if (ref.isEmpty() || mail.isEmpty()) throw ErreurApi(HttpStatus.BAD_REQUEST, "Référence et e-mail requis.")
        // Même message que la référence ou l'e-mail soit faux : on n'énumère pas.
        val d = dossiers.parReference(ref, mail)
            ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Aucun dossier avec cette référence et cet e-mail.")
        return mapOf("dossier" to DossierPublic(d, billetterie.enCours(d.id)?.numero))
    }

    private val journal = LoggerFactory.getLogger(javaClass)

    /** Le jeton d'accès présenté, vérifié ; null s'il n'y en a pas. Un jeton présenté mais faux est refusé. */
    private fun porteur(requete: HttpServletRequest): Sso.Porteur? {
        val entete = requete.getHeader(HttpHeaders.AUTHORIZATION) ?: return null
        if (!entete.startsWith("Bearer ", ignoreCase = true)) return null
        return sso.porteur(entete.substring(7).trim()) ?: throw nonAutorise("invalid_token", "Ta session a expiré. Reconnecte-toi.")
    }

    /* Le membre qui appelle. Avec la connexion unique : le porteur d'un jeton
       d'accès valide, dont l'adresse vérifiée désigne le dossier. Sans elle :
       le jeton d'onboarding. */
    private fun membre(jeton: String?, requete: HttpServletRequest): Dossier {
        if (!sso.actif) return parJeton(jeton, requete)
        if (gardeFou.tropDEssais(requete, "app", 120)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop d'essais. Réessaie dans une minute.")
        val p = porteur(requete) ?: throw nonAutorise(null, "Connexion requise.")
        if (sso.exigeEmailVerifie && !p.emailVerifie) throw ErreurApi(HttpStatus.FORBIDDEN, "Confirme d'abord ton adresse e-mail : le lien est dans ta boîte.")
        return dossiers.parEmail(p.email) ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Aucune préinscription à cette adresse.")
    }

    /** 401, avec l'en-tête que le standard attend d'un serveur de ressources (RFC 6750). */
    private fun nonAutorise(erreur: String?, message: String) = ErreurApi(
        HttpStatus.UNAUTHORIZED, mapOf("erreur" to message),
        mapOf(HttpHeaders.WWW_AUTHENTICATE to ("Bearer realm=\"roi\"" + (erreur?.let { ", error=\"$it\"" } ?: ""))),
    )

    /* Le jeton fait 192 bits : il ne se devine pas. Les appels qu'il signe ont donc leur
       propre compteur, plus large que celui des lectures qui se tentent (connexion, référence). */
    private fun parJeton(jeton: String?, requete: HttpServletRequest): Dossier {
        if (gardeFou.tropDEssais(requete, "app", 120)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop d'essais. Réessaie dans une minute.")
        val j = texte(jeton, 80)
        if (j.isEmpty()) throw ErreurApi(HttpStatus.BAD_REQUEST, "Jeton requis.")
        return dossiers.parJeton(j) ?: throw ErreurApi(HttpStatus.NOT_FOUND, "Aucune préinscription avec ce jeton.")
    }

    private fun limite(requete: HttpServletRequest) {
        if (gardeFou.tropDEssais(requete)) throw ErreurApi(HttpStatus.TOO_MANY_REQUESTS, "Trop d'essais. Réessaie dans une minute.")
    }
}
