package fr.runoninvest.site.api

import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.MultipartException
import org.springframework.web.multipart.support.MissingServletRequestPartException
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.NoHandlerFoundException
import org.springframework.web.servlet.resource.NoResourceFoundException

/* Toutes les erreurs sortent sous la même forme : `{ "erreur": "…" }` pour
   l'API, une page « Hors parcours » pour le site. */
@RestControllerAdvice
class Erreurs {
    private val journal = LoggerFactory.getLogger(Erreurs::class.java)

    @ExceptionHandler(ErreurApi::class)
    fun api(e: ErreurApi): ResponseEntity<Any> =
        json(e.statut, e.corps).let { r -> if (e.entetes.isEmpty()) r else ResponseEntity.status(r.statusCode).headers(r.headers).headers { h -> e.entetes.forEach(h::set) }.body(r.body) }

    @ExceptionHandler(HttpMessageNotReadableException::class, HttpMediaTypeNotSupportedException::class)
    fun illisible(): ResponseEntity<Any> = json(HttpStatus.BAD_REQUEST, mapOf("erreur" to "Requête illisible."))

    @ExceptionHandler(MaxUploadSizeExceededException::class, MultipartException::class)
    fun fichier(): ResponseEntity<Any> = json(
        HttpStatus.UNPROCESSABLE_ENTITY,
        mapOf("erreur" to FICHIER, "champs" to mapOf("fichier" to FICHIER)),
    )

    @ExceptionHandler(MethodArgumentTypeMismatchException::class, MissingServletRequestParameterException::class, MissingServletRequestPartException::class)
    fun parametre(): ResponseEntity<Any> = json(HttpStatus.BAD_REQUEST, mapOf("erreur" to "Requête illisible."))

    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun methode(e: HttpRequestMethodNotSupportedException): ResponseEntity<Any> =
        ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
            .header(HttpHeaders.ALLOW, (e.supportedMethods ?: emptyArray()).joinToString(", "))
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .contentType(MediaType.APPLICATION_JSON)
            .body(mapOf("erreur" to "Méthode non autorisée."))

    @ExceptionHandler(NoResourceFoundException::class, NoHandlerFoundException::class)
    fun introuvable(requete: HttpServletRequest): ResponseEntity<Any> =
        if (requete.requestURI.startsWith("/api/")) json(HttpStatus.NOT_FOUND, mapOf("erreur" to "Route inconnue."))
        else ResponseEntity.status(HttpStatus.NOT_FOUND)
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .contentType(MediaType("text", "html", Charsets.UTF_8))
            .body(PAGE_404)

    @ExceptionHandler(Exception::class)
    fun imprevu(e: Exception, requete: HttpServletRequest): ResponseEntity<Any> {
        journal.error("{} {}", requete.method, requete.requestURI, e)
        return json(HttpStatus.INTERNAL_SERVER_ERROR, mapOf("erreur" to "Erreur côté serveur."))
    }

    private fun json(statut: HttpStatus, corps: Map<String, Any?>): ResponseEntity<Any> =
        ResponseEntity.status(statut).header(HttpHeaders.CACHE_CONTROL, "no-store").contentType(MediaType.APPLICATION_JSON).body(corps)

    private companion object {
        const val FICHIER = "Fichier illisible ou trop lourd : 5 Mo au maximum, en PDF, JPEG ou PNG."
        const val PAGE_404 = "<!doctype html><html lang=\"fr\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>404 · R.O.I.</title><body style=\"margin:0;font-family:system-ui,sans-serif;background:#EFEDE8;color:#111111;padding:10vh 8vw\">" +
            "<p style=\"font:600 12px/1 system-ui,sans-serif;letter-spacing:.18em;color:#B5412B\">404</p>" +
            "<h1 style=\"font-weight:900;text-transform:uppercase;letter-spacing:-.03em\">Hors parcours.</h1>" +
            "<p><a href=\"/\" style=\"color:#B5412B\">← Retour au départ</a></p>"
    }
}
