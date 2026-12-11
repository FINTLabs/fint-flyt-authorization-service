package no.novari.flyt.authorization

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.data.core.PropertyReferenceException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

/** Spring's own exceptions (404, 405, 406, 415, 400, `ResponseStatusException`) are answered by the superclass. */
@RestControllerAdvice
class GlobalExceptionHandler : ResponseEntityExceptionHandler() {
    private val log = KotlinLogging.logger {}

    // The default detail is only "Validation failure". Give the client the constraint messages.
    override fun handleHandlerMethodValidationException(
        ex: HandlerMethodValidationException,
        headers: HttpHeaders,
        status: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val detail = ex.allErrors.mapNotNull { it.defaultMessage }.joinToString()
        return handleExceptionInternal(ex, ProblemDetail.forStatusAndDetail(status, detail), headers, status, request)
    }

    @ExceptionHandler(PropertyReferenceException::class)
    fun handleUnknownSortProperty(exception: PropertyReferenceException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Unknown sort property '${exception.propertyName}'")

    // Let Spring Security's ExceptionTranslationFilter answer, e.g. 403 when @PreAuthorize denies access.
    @ExceptionHandler(AccessDeniedException::class, AuthenticationException::class)
    fun rethrowSecurityException(exception: RuntimeException): Nothing = throw exception

    @ExceptionHandler(Exception::class)
    fun handleUnhandledException(exception: Exception): ProblemDetail {
        log.atError {
            message = "Unhandled exception"
            cause = exception
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred")
    }
}
