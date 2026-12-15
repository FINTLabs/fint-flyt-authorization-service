package no.novari.flyt.authorization

import no.novari.flyt.authorization.support.SecurityHttpTest
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders.ACCEPT
import org.springframework.http.HttpHeaders.ALLOW
import org.springframework.http.HttpHeaders.AUTHORIZATION
import org.springframework.http.HttpHeaders.CONTENT_TYPE
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** The error matrix of authorization-service, through the real filter chains and advice. */
class ErrorStatusHttpTest : SecurityHttpTest() {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @ParameterizedTest(name = "{0} {1} gives {4}")
    @CsvSource(
        delimiter = ';',
        quoteCharacter = '"',
        nullValues = ["-"],
        value = [
            "GET;  /api/intern/authorization/unknown;                       -;                -;                404; -",
            "DELETE; /api/intern/authorization/users;                       -;                -;                405; -",
            "POST; /api/intern/authorization/users/actions/userPermissionBatchPut; text/plain; -;                415; -",
            "POST; /api/intern/authorization/users/actions/userPermissionBatchPut; application/json; -;          400; -",
            "GET;  /api/intern/authorization/users;                         -;                application/xml;  406; -",
            "GET;  /api/intern/authorization/users?page=-1;                 -;                -;                400; page must not be less than 0",
            "GET;  /api/intern/authorization/users?size=0;                  -;                -;                400; size must not be less than 1",
            "GET;  /api/intern/authorization/users?page=x;                  -;                -;                400; -",
            "GET;  /api/intern/authorization/users?sort=unknown;            -;                -;                400; sort must be one of name|email",
            "GET;  /api/intern/authorization/users?sort=name.value;         -;                -;                400; sort must be one of name|email",
            "GET;  /api/intern/authorization/users?sort=createdBy;          -;                -;                400; sort must be one of name|email",
            "GET;  /api/intern/authorization/users?sort=%20;                -;                -;                400; sort must be one of name|email",
            "GET;  /api/intern/authorization/users?page=214748365&size=10;  -;                -;                400; page * size must not exceed",
        ],
    )
    fun `framework and validation errors get the right status`(
        method: String,
        url: String,
        contentType: String?,
        accept: String?,
        expectedStatus: Int,
        expectedDetail: String?,
    ) {
        val result =
            mockMvc
                .perform(
                    request(HttpMethod.valueOf(method), url)
                        .header(AUTHORIZATION, "Bearer ${developerToken()}")
                        .apply { contentType?.let { header(CONTENT_TYPE, it).content("not json") } }
                        .apply { accept?.let { header(ACCEPT, it) } },
                ).andExpect(status().`is`(expectedStatus))

        if (expectedStatus == 405) result.andExpect(header().exists(ALLOW))
        if (expectedStatus != 406) {
            result.andExpect(header().string(CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON_VALUE))
        }
        expectedDetail?.let { result.andExpect(jsonPath("$.detail").value(containsString(it))) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["name", "email", "objectIdentifier", "createdAt", "lastModifiedAt"])
    fun `every allowed sort property works`(sort: String) {
        mockMvc
            .perform(
                get("/api/intern/authorization/users")
                    .param("sort", sort)
                    .header(AUTHORIZATION, "Bearer ${developerToken()}"),
            ).andExpect(status().isOk)
    }

    @Test
    fun `blank sort gives 400`() {
        mockMvc
            .perform(
                get("/api/intern/authorization/users")
                    .param("sort", " ")
                    .header(AUTHORIZATION, "Bearer ${developerToken()}"),
            ).andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail").value(containsString("sort must be one of name|email")))
    }

    @Test
    fun `null user in batch gives 400`() {
        mockMvc
            .perform(
                post("/api/intern/authorization/users/actions/userPermissionBatchPut")
                    .header(AUTHORIZATION, "Bearer ${developerToken()}")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("[null]"),
            ).andExpect(status().isBadRequest)
            .andExpect(header().string(CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON_VALUE))
            .andExpect(jsonPath("$.detail").value("users must not contain null"))
    }

    // Only admins may see what is wrong with a request to the user administration.
    @ParameterizedTest(name = "{0} {1} gives 403 for a non-admin")
    @CsvSource(
        delimiter = ';',
        nullValues = ["-"],
        value = [
            "GET;  /api/intern/authorization/users?page=-1;                         -",
            "GET;  /api/intern/authorization/users?size=0;                          -",
            "GET;  /api/intern/authorization/users?sort=name.value;                 -",
            "GET;  /api/intern/authorization/users?page=214748365&size=10;          -",
            "POST; /api/intern/authorization/users/actions/userPermissionBatchPut; [null]",
        ],
    )
    fun `invalid request from a non-admin gives 403`(
        method: String,
        url: String,
        body: String?,
    ) {
        mockMvc
            .perform(
                request(HttpMethod.valueOf(method), url)
                    .header(AUTHORIZATION, "Bearer ${userToken()}")
                    .apply { body?.let { contentType(MediaType.APPLICATION_JSON).content(it) } },
            ).andExpect(status().isForbidden)
    }
}
