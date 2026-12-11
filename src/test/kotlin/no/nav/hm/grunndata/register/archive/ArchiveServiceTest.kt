package no.nav.hm.grunndata.register.archive

import io.kotest.matchers.shouldBe
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import kotlinx.coroutines.runBlocking
import no.nav.hm.grunndata.rapid.dto.ProductAgreementStatus
import no.nav.hm.grunndata.rapid.dto.RegistrationStatus
import no.nav.hm.grunndata.register.agreement.DelkontraktData
import no.nav.hm.grunndata.register.agreement.DelkontraktRegistration
import no.nav.hm.grunndata.register.agreement.DelkontraktRegistrationRepository
import no.nav.hm.grunndata.register.product.ProductRegistrationRepository
import no.nav.hm.grunndata.register.product.ProductRegistrationTestFactory
import no.nav.hm.grunndata.register.productagreement.ProductAgreementRegistration
import no.nav.hm.grunndata.register.productagreement.ProductAgreementRegistrationRepository
import no.nav.hm.grunndata.register.series.SeriesRegistrationRepository
import no.nav.hm.grunndata.register.series.SeriesRegistrationService
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.util.*

@MicronautTest
class ArchiveServiceTest(
    private val archiveService: ArchiveService,
    private val productRegistrationRepository: ProductRegistrationRepository,
    private val productRegistrationTestFactory: ProductRegistrationTestFactory,
    private val productAgreementRegistrationRepository: ProductAgreementRegistrationRepository,
    private val delkontraktRegistrationRepository: DelkontraktRegistrationRepository,
    private val archiveRepository: ArchiveRepository,
    private val seriesRegistrationRepository: SeriesRegistrationRepository,
    private val seriesRegistrationService: SeriesRegistrationService,
) {

    val seriesId3 = UUID.randomUUID()
    val productId1 = UUID.randomUUID()
    val productId2 = UUID.randomUUID()
    val productId3 = UUID.randomUUID()

    init {
        runBlocking {
            val supplierId = UUID.randomUUID()
            val hmsArtNr1 = "1111"
            val hmsArtNr2 = "2222"
            val supplierRef1 = "supplierRef-1"
            val supplierRef2 = "supplierRef-2"
            val agreementId = UUID.randomUUID()

            val product1 = productRegistrationTestFactory.createTestProduct(productId = productId1)
            val product2 = productRegistrationTestFactory.createTestProduct(productId = productId2)
            val product3 = productRegistrationTestFactory.createTestProduct(seriesUUID = seriesId3, productId = productId3)
            val delKontrakt = DelkontraktRegistration(
                agreementId = agreementId,
                delkontraktData = DelkontraktData()
            )

            val productAgreement = ProductAgreementRegistration(
                title = "Test Agreement",
                articleName = "Test Agreement Product",
                supplierId = supplierId,
                supplierRef = supplierRef1,
                productId = productId1,
                hmsArtNr = hmsArtNr1,
                agreementId = agreementId,
                reference = "agreement-ref-1",
                post = 1,
                rank = 1,
                postId = delKontrakt.id,
                createdBy = "testUser",
            )

            val productAgreement2 = ProductAgreementRegistration(
                title = "Test Agreement 2",
                articleName = "Test Agreement Product 2",
                status = ProductAgreementStatus.DELETED,
                supplierId = supplierId,
                supplierRef = supplierRef2,
                productId = productId2,
                hmsArtNr = hmsArtNr2,
                agreementId = agreementId,
                reference = "agreement-ref-1",
                post = 1,
                rank = 1,
                postId = delKontrakt.id,
                createdBy = "testUser",
            )
            productRegistrationRepository.update(product2.copy(registrationStatus = RegistrationStatus.DELETED))
            productRegistrationRepository.deleteById(productId3)
            delkontraktRegistrationRepository.save(delKontrakt)
            productAgreementRegistrationRepository.save(productAgreement)
            productAgreementRegistrationRepository.save(productAgreement2)
            val series = seriesRegistrationRepository.findById(seriesId3)
            seriesRegistrationRepository.update(series!!.copy(updated = LocalDateTime.now().minusDays(31)))
            seriesRegistrationService.markSeriesForDeletion()
        }
    }

    @Test
    fun archiveServiceTest() {
        runBlocking{
            archiveService.archiveAll()
            archiveService.getAllHandlers().size shouldBe 3
            archiveRepository.findByOid(productId1).size shouldBe 0
            val archived = archiveRepository.findByOid(productId2)
            archived.size shouldBe 1
            archiveRepository.update(archived[0].copy(status = ArchiveStatus.UNARCHIVE))
            archiveService.unarchiveAll()
            archiveRepository.findByOid(productId2).size shouldBe 1
            archiveService.archiveAll()
            seriesRegistrationRepository.findById(seriesId3) shouldBe null
        }
    }
}