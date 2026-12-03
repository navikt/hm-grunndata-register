package no.nav.hm.grunndata.register.agreement

import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.assertions.throwables.shouldThrow
import com.fasterxml.jackson.databind.ObjectMapper
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.security.authentication.UsernamePasswordCredentials
import io.micronaut.test.annotation.MockBean
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import no.nav.hm.grunndata.rapid.dto.AgreementPost
import no.nav.hm.grunndata.rapid.dto.AgreementStatus
import no.nav.hm.grunndata.rapid.dto.DraftStatus
import no.nav.hm.grunndata.register.security.LoginClient
import no.nav.hm.grunndata.register.security.Roles
import no.nav.hm.grunndata.register.supplier.SupplierData
import no.nav.hm.grunndata.register.supplier.SupplierRegistration
import no.nav.hm.grunndata.register.supplier.SupplierRepository
import no.nav.hm.grunndata.register.user.User
import no.nav.hm.grunndata.register.user.UserAttribute
import no.nav.hm.grunndata.register.user.UserRepository
import no.nav.hm.rapids_rivers.micronaut.RapidPushService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.*

@MicronautTest
class AgreementRegistrationAdminApiTest(private val apiClient: AgreementRegistrationAdminApiClient,
                                        private val vendorApiClient: AgreementRegistrationApiClient,
                                        private val loginClient: LoginClient,
                                        private val userRepository: UserRepository,
                                        private val supplierRepository: SupplierRepository) {

    val email = "admin-${UUID.randomUUID()}@test.test"
    val supplierEmail = "supplier-${UUID.randomUUID()}@test.test"
    val password = "admin-123"

    @MockBean(RapidPushService::class)
    fun rapidPushService(): RapidPushService = mockk(relaxed = true)

    @BeforeEach
    fun createUserSupplier() {
        runBlocking {
            val supplier = supplierRepository.save(
                SupplierRegistration(
                    id = UUID.randomUUID(),
                    supplierData = SupplierData(
                        address = "test address",
                        homepage = "https://example.test",
                        phone = "+47 12345678",
                        email = supplierEmail,
                    ),
                    identifier = UUID.randomUUID().toString(),
                    name = "Supplier tester ${UUID.randomUUID()}",
                ),
            )
            userRepository.createUser(
                User(
                    email = email, token = password, name = "User tester", roles = listOf(Roles.ROLE_ADMIN)
                )
            )
            userRepository.createUser(
                User(
                    email = supplierEmail,
                    token = password,
                    name = "Supplier tester",
                    roles = listOf(Roles.ROLE_SUPPLIER),
                    attributes = mapOf(UserAttribute.SUPPLIER_ID to supplier.id.toString()),
                ),
            )
        }
    }

    @Test
    fun apiTest() {
        val resp = loginClient.login(UsernamePasswordCredentials(email, password))
        val jwt = resp.getCookie("JWT").get().value
        val agreementId = UUID.randomUUID()


        val data = AgreementData(
            text = "some text",
            resume = "resume",
            identifier = UUID.randomUUID().toString(),
            posts = listOf(
                AgreementPost(identifier = "unik-post1", title = "Post title",
                    description = "post description", nr = 1), AgreementPost(identifier = "unik-post2", title = "Post title 2",
                    description = "post description 2", nr = 2)
            )
        )

        val agreementRegistration = AgreementRegistrationDTO (
            id = agreementId, published = LocalDateTime.now(), expired = LocalDateTime.now().plusYears(2),
            title = "Rammeavtale 1", reference = "unik-ref4", updatedByUser = email, createdByUser = email, agreementData =data
        )

        val agreementId2 = UUID.randomUUID()

        val data2 = AgreementData(
            text = "some text",
            resume = "resume",
            identifier = UUID.randomUUID().toString(),
            posts = listOf(
                AgreementPost(identifier = "unik-post1", title = "Post title",
                    description = "post description", nr = 1), AgreementPost(identifier = "unik-post2", title = "Post title 2",
                    description = "post description 2", nr = 2)
            )
        )

        val agreementRegistration2  = AgreementRegistrationDTO (
            id = agreementId2, published = LocalDateTime.now(), expired = LocalDateTime.now().plusYears(2),
            title = "Rammeavtale 2", reference = "unik-ref5", updatedByUser = email, createdByUser = email, agreementData =data2
        )

        val created1 = apiClient.createAgreement(jwt, agreementRegistration).body()
        created1.shouldNotBeNull()

        val created2 = apiClient.createAgreement(jwt, agreementRegistration2).body()
        created2.shouldNotBeNull()

        val read = apiClient.getAgreementById(jwt, created1.id).body()
        read.shouldNotBeNull()
        read.title shouldBe created1.title
        read.createdByUser shouldBe email
        read.reference shouldBe "unik-ref4"

        val find = apiClient.findAgreements(jwt = jwt, reference = "unik-ref4")
        find.totalSize shouldBe 1

        val updated = apiClient.updateAgreement(jwt, read.id, read.copy(title="new title", draftStatus = DraftStatus.DONE)).body()
        updated.shouldNotBeNull()
        updated.title shouldBe "new title"

        val draftStatusChanged = apiClient.updateAgreement(jwt, updated.id, updated.copy(draftStatus = DraftStatus.DRAFT)).body()
        draftStatusChanged.shouldNotBeNull()
        draftStatusChanged.draftStatus shouldBe DraftStatus.DONE


        val page = apiClient.findAgreements(jwt = jwt,
            createdByUser = email, size = 20, page = 0, sort = listOf("created,asc"))
        page.totalSize shouldBe 2

        val page2 = apiClient.findAgreements(
            jwt,
            createdByUser = email,
            size = 20,
            page = 0,
            sort = listOf("created,asc"),
            title = "Rammeavtale",
        )
        page2.totalSize shouldBe 1

        val updatedVersion = apiClient.getAgreementById(jwt, updated.id).body()
        updatedVersion!!.version!! shouldBeGreaterThan 0
        updatedVersion.updatedByUser shouldBe email
    }

    @Test
    fun `expiring filter selects active agreements in the Oslo date window and pages by expiration`() {
        val jwt = loginClient.login(UsernamePasswordCredentials(email, password)).getCookie("JWT").get().value
        val oslo = ZoneId.of("Europe/Oslo")
        val today = LocalDate.now(oslo)
        val sameExpiration = today.plusDays(2).atTime(12, 0)
        val tieLaterId = UUID.fromString("00000000-0000-0000-0000-000000000002")
        val tieEarlierId = UUID.fromString("00000000-0000-0000-0000-000000000001")
        val matching = listOf(
            expiringAgreement(today.atStartOfDay()),
            expiringAgreement(today.atTime(8, 0)),
            expiringAgreement(sameExpiration, id = tieEarlierId),
            expiringAgreement(sameExpiration, id = tieLaterId),
            expiringAgreement(today.plusDays(7).atStartOfDay()),
            expiringAgreement(today.plusDays(14).atStartOfDay()),
            expiringAgreement(today.plusDays(14).atTime(23, 59, 59, 999_999_000)),
        )
        val excluded = listOf(
            expiringAgreement(today.minusDays(1).atTime(23, 59, 59)),
            expiringAgreement(today.plusDays(15).atStartOfDay()),
            expiringAgreement(today.atStartOfDay(), status = AgreementStatus.INACTIVE),
            expiringAgreement(today.atStartOfDay(), status = AgreementStatus.DELETED),
        )
        (matching + excluded).forEach { apiClient.createAgreement(jwt, it).body().shouldNotBeNull() }

        val page0 = apiClient.findAgreements(
            jwt = jwt,
            size = 5,
            page = 0,
            createdByUser = email,
            sort = listOf("expired,asc", "id,asc"),
            filter = "EXPIRING",
        )
        page0.content.size shouldBe 5
        page0.content.map { it.id } shouldBe listOf(
            matching[0].id,
            matching[1].id,
            tieEarlierId,
            tieLaterId,
            matching[4].id,
        )

        val page0Json = apiClient.findAgreementsJson(
            jwt = jwt,
            size = 5,
            page = 0,
            sort = listOf("expired,asc", "id,asc"),
            filter = "EXPIRING",
        )
        ObjectMapper().readTree(page0Json)["content"][0].has("expired") shouldBe true

        val page1 = apiClient.findAgreements(
            jwt = jwt,
            size = 5,
            page = 1,
            createdByUser = email,
            sort = listOf("expired,asc", "id,asc"),
            filter = "EXPIRING",
        )
        page1.content.size shouldBe 2
        page1.content.map { it.id } shouldBe listOf(matching[5].id, matching[6].id)

        (page0.content + page1.content).forEach { adminAgreement ->
            val source = matching.single { it.id == adminAgreement.id }
            adminAgreement.expired shouldBe source.expired
            adminAgreement.title shouldBe source.title
            adminAgreement.reference shouldBe source.reference
            adminAgreement.agreementStatus shouldBe AgreementStatus.ACTIVE
        }

        val inactivePageJson = apiClient.findAgreementsJson(
            jwt = jwt,
            agreementStatus = AgreementStatus.INACTIVE,
            filter = "EXPIRING",
        )
        ObjectMapper().readTree(inactivePageJson)["content"].size() shouldBe 0
        val activeExcludedPageJson = apiClient.findAgreementsJson(
            jwt = jwt,
            excludedAgreementStatus = AgreementStatus.ACTIVE,
            filter = "EXPIRING",
        )
        ObjectMapper().readTree(activeExcludedPageJson)["content"].size() shouldBe 0

        apiClient.findAgreements(
            jwt = jwt,
            reference = matching[0].reference,
            createdByUser = email,
            filter = "ACTIVE",
        ).totalSize shouldBe 1
        apiClient.findAgreements(
            jwt = jwt,
            reference = excluded[2].reference,
            createdByUser = email,
            filter = "ACTIVE",
        ).totalSize shouldBe 0

        val supplierJwt = loginClient.login(UsernamePasswordCredentials(supplierEmail, password))
            .getCookie("JWT").get().value
        val vendorPage = vendorApiClient.findAgreements(supplierJwt, matching[0].reference)
        vendorPage.totalSize shouldBe 1
        vendorPage.content.single().title shouldBe matching[0].title
        vendorPage.content.single().reference shouldBe matching[0].reference
        vendorPage.content.single().agreementStatus shouldBe AgreementStatus.ACTIVE
        val vendorJson = vendorApiClient.findAgreementsJson(supplierJwt, matching[0].reference)
        val vendorContentFields = ObjectMapper().readTree(vendorJson)["content"][0].fieldNames().asSequence().toSet()
        vendorContentFields shouldBe setOf("id", "title", "reference", "agreementStatus")

        shouldThrow<HttpClientResponseException> {
            apiClient.findAgreements(jwt = supplierJwt)
        }.status.code shouldBe 403
        shouldThrow<HttpClientResponseException> {
            apiClient.findAgreements(jwt = "")
        }.status.code shouldBe 401
    }

    private fun expiringAgreement(
        expired: LocalDateTime,
        status: AgreementStatus = AgreementStatus.ACTIVE,
        id: UUID = UUID.randomUUID(),
    ) = AgreementRegistrationDTO(
        id = id,
        draftStatus = DraftStatus.DONE,
        agreementStatus = status,
        title = "Expiring agreement $id",
        reference = "expiring-$id",
        expired = expired,
        published = expired.minusYears(1),
        createdByUser = email,
        updatedByUser = email,
        agreementData = AgreementData(resume = null, text = null, identifier = id.toString()),
    )

}
