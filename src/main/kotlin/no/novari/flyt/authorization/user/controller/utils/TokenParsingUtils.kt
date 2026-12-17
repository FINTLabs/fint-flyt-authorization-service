package no.novari.flyt.authorization.user.controller.utils

import io.github.oshai.kotlinlogging.KotlinLogging
import no.novari.flyt.authorization.user.AccessControlProperties
import no.novari.flyt.authorization.user.model.User
import org.springframework.http.HttpStatus
import org.springframework.security.access.hierarchicalroles.RoleHierarchy
import org.springframework.security.core.Authentication
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@Service
class TokenParsingUtils(
    private val accessControlProperties: AccessControlProperties,
    private val roleHierarchy: RoleHierarchy,
) {
    private val log = KotlinLogging.logger {}

    fun getObjectIdentifierFromToken(jwtAuthenticationToken: JwtAuthenticationToken): String {
        return requiredTokenAttribute(jwtAuthenticationToken, OBJECT_IDENTIFIER)
    }

    fun getUserFromToken(jwtAuthenticationToken: JwtAuthenticationToken): User {
        return User(
            objectIdentifier =
                requiredTokenAttribute(jwtAuthenticationToken, OBJECT_IDENTIFIER).let { value ->
                    runCatching { UUID.fromString(value) }.getOrElse {
                        throw ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Token claim '$OBJECT_IDENTIFIER' is not a UUID",
                        )
                    }
                },
            name = jwtAuthenticationToken.tokenAttributes["displayname"]?.toString().orEmpty(),
            email = jwtAuthenticationToken.tokenAttributes["email"]?.toString(),
        )
    }

    fun getRolesFromToken(jwtAuthenticationToken: JwtAuthenticationToken): List<String> {
        return (jwtAuthenticationToken.tokenAttributes[ROLES] as? List<*>)
            ?.mapNotNull { role -> role?.toString() }
            .orEmpty()
    }

    fun hasPermittedRole(jwtAuthenticationToken: JwtAuthenticationToken): Boolean {
        val roles = getRolesFromToken(jwtAuthenticationToken)
        if (roles.isEmpty()) {
            log.atWarn { message = "Roles are null or empty in token" }
            return false
        }

        val permittedRoles = accessControlProperties.permittedAppRoles.values
        if (permittedRoles.isEmpty()) {
            log.atWarn { message = "Permitted app roles are not configured or empty" }
            return false
        }

        return roles.any(permittedRoles::contains)
    }

    /** Through the role hierarchy of flyt-security-starter, so a DEVELOPER is also an admin. */
    fun isAdmin(authentication: Authentication?): Boolean {
        val authorities = authentication?.authorities ?: return false
        return roleHierarchy.getReachableGrantedAuthorities(authorities).any { it.authority == "ROLE_ADMIN" }
    }

    private fun requiredTokenAttribute(
        jwtAuthenticationToken: JwtAuthenticationToken,
        claim: String,
    ): String {
        return jwtAuthenticationToken.tokenAttributes[claim]?.toString()
            ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Token is missing claim '$claim'")
    }

    private companion object {
        const val OBJECT_IDENTIFIER = "objectidentifier"
        const val ROLES = "roles"
    }
}
