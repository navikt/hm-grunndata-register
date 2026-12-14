package no.nav.hm.grunndata.register.iso.v22

import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.exceptions.HttpClientResponseException
import org.junit.jupiter.api.assertThrows
import java.util.UUID
import io.micronaut.security.authentication.UsernamePasswordCredentials
import io.micronaut.test.annotation.MockBean
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import no.nav.hm.grunndata.register.security.LoginClient
import no.nav.hm.grunndata.register.security.Roles
import no.nav.hm.grunndata.register.user.User
import no.nav.hm.grunndata.register.user.UserRepository
import no.nav.hm.rapids_rivers.micronaut.RapidPushService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MicronautTest
class IsoMapAdminControllerTest(
    private val client: IsoMapAdminApiClient,
    private val userRepository: UserRepository,
    private val loginClient: LoginClient,
    private val isoMapService: IsoMapService,
    private val isoMapRepository: IsoMapRepository,
) {

    private val email = "isomap-admin@test.test"
    private val password = "admin-123"

    @MockBean(RapidPushService::class)
    fun rapidPushService(): RapidPushService = mockk(relaxed = true)

    @BeforeEach
    fun createAdminUser() {
        runBlocking {
            if (userRepository.findByEmailIgnoreCase(email) == null) {
                userRepository.createUser(
                    User(
                        email = email,
                        token = password,
                        name = "IsoMap Admin",
                        roles = listOf(Roles.ROLE_ADMIN)
                    )
                )
            }
            if (userRepository.findByEmailIgnoreCase(userEmail) == null) {
                userRepository.createUser(
                    User(email = userEmail, token = password, name = "IsoMap Supplier", roles = listOf(Roles.ROLE_SUPPLIER))
                )
            }
        }
    }

    private val userEmail = "isomap-supplier@test.test"

    private fun jwt(user: String) = loginClient.login(UsernamePasswordCredentials(user, password)).getCookie("JWT").get().value

    @Test
    fun deleteOnlyUnverifiedMapping() {
        val jwt = jwt(email)
        val unverified = client.createIsoMap(jwt, IsoMapDTO(code16 = "990101", code22 = "990101", mapEnum = listOf(IsoMapEnum.SAME), verified = false)).body.get()
        val other = client.createIsoMap(jwt, IsoMapDTO(code16 = "990102", code22 = "990102", mapEnum = listOf(IsoMapEnum.SAME), verified = false)).body.get()
        val verified = client.createIsoMap(jwt, IsoMapDTO(code16 = "990103", code22 = "990103", mapEnum = listOf(IsoMapEnum.SAME), verified = true)).body.get()

        try {
            assertThrows<HttpClientResponseException> { client.deleteIsoMapWithoutCookie(unverified.id) }.status shouldBe HttpStatus.UNAUTHORIZED
            assertThrows<HttpClientResponseException> { client.deleteIsoMap("invalid", unverified.id) }.status shouldBe HttpStatus.UNAUTHORIZED
            assertThrows<HttpClientResponseException> { client.deleteIsoMap(jwt(userEmail), unverified.id) }.status shouldBe HttpStatus.FORBIDDEN
            runBlocking { isoMapRepository.existsById(unverified.id) } shouldBe true

            client.deleteIsoMap(jwt, unverified.id).status shouldBe HttpStatus.NO_CONTENT
            runBlocking {
                isoMapRepository.existsById(unverified.id) shouldBe false
                isoMapRepository.existsById(other.id) shouldBe true
            }

            assertThrows<HttpClientResponseException> { client.deleteIsoMap(jwt, verified.id) }.status shouldBe HttpStatus.CONFLICT
            runBlocking { isoMapRepository.findById(verified.id)!!.verified } shouldBe true

            assertThrows<HttpClientResponseException> { client.deleteIsoMap(jwt, UUID.randomUUID()) }.status shouldBe HttpStatus.NOT_FOUND
        } finally {
            runBlocking { listOf(unverified.id, other.id, verified.id).forEach { isoMapRepository.deleteById(it) } }
        }
    }

    @Test
    fun crudTest() {
        val jwt = loginClient.login(UsernamePasswordCredentials(email, password))
            .getCookie("JWT").get().value

        val isoMap = IsoMapDTO(
            code16 = "122436",
            code22 = "122436",
            mapEnum = listOf(IsoMapEnum.SAME),
            verified = true
        )

        isoMapService.retrieveAll().none { it.code16 == isoMap.code16 && it.code22 == isoMap.code22 } shouldBe true
        var response = client.createIsoMap(jwt, isoMap)
        response.status shouldBe HttpStatus.CREATED
        response.body.isPresent shouldBe true

        val created = response.body.get()
        created.code16 shouldBe "122436"
        created.code22 shouldBe "122436"
        created.mapEnum shouldBe listOf(IsoMapEnum.SAME)
        created.verified shouldBe true
        isoMapService.retrieveAll().find { it.id == created.id }.shouldNotBeNull()

        val updated = created.copy(
            mapEnum = listOf(IsoMapEnum.CHANGED_CODE_SAME_HEADER, IsoMapEnum.CHANGED_EXPLANATION),
            verified = false
        )

        response = client.updateIsoMap(jwt, updated.id, updated)
        response.status shouldBe HttpStatus.OK
        response.body.isPresent shouldBe true

        val updatedBody = response.body.get()
        updatedBody.id shouldBe created.id
        updatedBody.code16 shouldBe created.code16
        updatedBody.code22 shouldBe created.code22
        updatedBody.mapEnum shouldBe listOf(IsoMapEnum.CHANGED_CODE_SAME_HEADER, IsoMapEnum.CHANGED_EXPLANATION)
        updatedBody.verified shouldBe false
        isoMapService.retrieveAll().none { it.id == created.id } shouldBe true

        val all = client.getAllIsoMaps(jwt)
        all.find { it.id == created.id }.shouldNotBeNull()
    }
}