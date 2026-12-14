package no.novari.flyt.authorization.user.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import no.novari.flyt.authorization.user.UserService
import no.novari.flyt.authorization.user.model.User
import no.novari.flyt.authorization.user.model.UserPageResponse
import no.novari.flyt.security.UrlPaths.INTERNAL_API
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
@RequestMapping("$INTERNAL_API/authorization/users")
@Tag(name = "Users", description = "Administration of Flyt user permissions.")
@PreAuthorize("hasRole('ADMIN')")
class UserController(
    private val userService: UserService,
) {
    @GetMapping
    @Operation(summary = "List users")
    fun getUsers(
        @RequestParam(defaultValue = "0") @Min(0, message = "page must not be less than 0") page: Int,
        @RequestParam(defaultValue = "10") @Min(1, message = "size must not be less than 1") size: Int,
        // Only plain columns that the API also returns. Other paths, such as name.value, fail in Hibernate with 500.
        @RequestParam(defaultValue = "name")
        @Pattern(regexp = SORT_PROPERTIES, message = "sort must be one of $SORT_PROPERTIES")
        sort: String,
    ): UserPageResponse {
        // The database offset is an Int, so a larger offset would fail there with 500.
        if (page.toLong() * size > Int.MAX_VALUE) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "page * size must not exceed ${Int.MAX_VALUE}")
        }
        val users = userService.getAll(PageRequest.of(page, size, Sort.by(sort)))

        return UserPageResponse(
            content = users.content,
            totalPages = users.totalPages,
        )
    }

    @PostMapping("actions/userPermissionBatchPut")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Create or update user permissions in a batch")
    fun postUserPermissionBatchPutAction(
        @RequestBody users: List<
            @NotNull(message = "users must not contain null")
            User,
        >,
    ) {
        userService.putAll(users)
    }

    private companion object {
        const val SORT_PROPERTIES = "name|email|objectIdentifier|createdAt|lastModifiedAt"
    }
}
