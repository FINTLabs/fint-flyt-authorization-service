package no.novari.flyt.authorization.user

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import no.novari.flyt.audit.actor.ActorDisplayResolver
import no.novari.flyt.authorization.user.model.User
import no.novari.flyt.authorization.user.model.UserEntity
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.validation.annotation.Validated
import java.util.UUID

// Constraints are checked here, after @PreAuthorize on the controller, so a non-admin gets 403 for any request.
@Service
@Validated
class UserService(
    private val userRepository: UserRepository,
    private val actorDisplayResolver: ActorDisplayResolver,
) {
    private val log = KotlinLogging.logger {}

    fun findOrCreate(user: User): User {
        userRepository.findByObjectIdentifier(user.objectIdentifier)?.let {
            return mapFromEntity(syncNameAndEmail(it, user))
        }

        return try {
            val savedEntity = userRepository.saveAndFlush(mapFromUser(user))
            mapFromEntity(savedEntity)
        } catch (exception: DataIntegrityViolationException) {
            val existing = userRepository.findByObjectIdentifier(user.objectIdentifier) ?: throw exception
            log.atInfo {
                message = "Lost race when creating user with objectIdentifier={}; returning existing user"
                arguments = arrayOf(user.objectIdentifier)
            }
            mapFromEntity(existing)
        }
    }

    fun find(objectIdentifier: UUID): User? {
        return userRepository.findByObjectIdentifier(objectIdentifier)?.let(::mapFromEntity)
    }

    /** The user's source applications, or none for an unknown user. One query, without loading the user. */
    fun findSourceApplicationIds(objectIdentifier: UUID): Set<Long> =
        userRepository.findSourceApplicationIds(objectIdentifier)

    fun findAuthorizedSourceApplicationIds(
        objectIdentifier: UUID,
        sourceApplicationIds: Set<Long>,
    ): Set<Long> {
        if (sourceApplicationIds.isEmpty()) {
            return emptySet()
        }

        return userRepository.findAuthorizedSourceApplicationIds(objectIdentifier, sourceApplicationIds)
    }

    fun findAllByObjectIdentifiers(objectIdentifiers: Collection<UUID>): List<User> {
        return mapAllFromEntities(userRepository.findAllByObjectIdentifierIn(objectIdentifiers))
    }

    fun getAll(
        @Min(0, message = "page must not be less than 0") page: Int,
        @Min(1, message = "size must not be less than 1") size: Int,
        // Only plain columns that the API also returns. Other paths, such as name.value, fail in Hibernate with 500.
        @Pattern(regexp = SORT_PROPERTIES, message = "sort must be one of $SORT_PROPERTIES") sort: String,
    ): Page<User> {
        val pageable = PageRequest.of(page, size, Sort.by(sort))
        val result = userRepository.findAll(pageable)
        return PageImpl(mapAllFromEntities(result.content), pageable, result.totalElements)
    }

    fun putAll(
        users: List<
            @NotNull(message = "users must not contain null")
            User,
        >,
    ) {
        val sourceApplicationIdsPerObjectIdentifier =
            users.associate { user ->
                user.objectIdentifier to user.sourceApplicationIds
            }

        val entities = userRepository.findAllByObjectIdentifierIn(users.map(User::objectIdentifier))

        entities.forEach { entity ->
            entity.sourceApplicationIds =
                sourceApplicationIdsPerObjectIdentifier[checkNotNull(entity.objectIdentifier)]
                    ?.toMutableList()
                    ?: mutableListOf()
        }

        userRepository.saveAll(entities)
    }

    private fun syncNameAndEmail(
        entity: UserEntity,
        user: User,
    ): UserEntity {
        var changed = false
        if (!user.name.isNullOrBlank() && user.name != entity.name) {
            entity.name = user.name
            changed = true
        }
        if (!user.email.isNullOrBlank() && user.email != entity.email) {
            entity.email = user.email
            changed = true
        }
        return if (changed) userRepository.save(entity) else entity
    }

    private fun mapFromUser(user: User): UserEntity {
        return UserEntity(
            objectIdentifier = user.objectIdentifier,
            name = user.name,
            email = user.email,
            sourceApplicationIds = user.sourceApplicationIds.toMutableList(),
        )
    }

    private fun mapFromEntity(userEntity: UserEntity): User =
        toUser(
            userEntity = userEntity,
            createdByDisplay = actorDisplayResolver.resolve(userEntity.createdBy),
            lastModifiedByDisplay = actorDisplayResolver.resolve(userEntity.lastModifiedBy),
        )

    private fun mapAllFromEntities(userEntities: List<UserEntity>): List<User> {
        val createdByDisplay = actorDisplayResolver.resolveAll(userEntities.map { it.createdBy })
        val lastModifiedByDisplay = actorDisplayResolver.resolveAll(userEntities.map { it.lastModifiedBy })
        return userEntities.map { userEntity ->
            toUser(
                userEntity = userEntity,
                createdByDisplay = userEntity.createdBy?.let(createdByDisplay::get),
                lastModifiedByDisplay = userEntity.lastModifiedBy?.let(lastModifiedByDisplay::get),
            )
        }
    }

    private fun toUser(
        userEntity: UserEntity,
        createdByDisplay: String?,
        lastModifiedByDisplay: String?,
    ): User =
        User(
            objectIdentifier = checkNotNull(userEntity.objectIdentifier),
            name = userEntity.name,
            email = userEntity.email,
            sourceApplicationIds = userEntity.sourceApplicationIds.toList(),
            createdAt = userEntity.createdAt,
            createdBy = createdByDisplay,
            createdByActor = userEntity.createdBy,
            lastModifiedAt = userEntity.lastModifiedAt,
            lastModifiedBy = lastModifiedByDisplay,
            lastModifiedByActor = userEntity.lastModifiedBy,
        )

    private companion object {
        const val SORT_PROPERTIES = "name|email|objectIdentifier|createdAt|lastModifiedAt"
    }
}
