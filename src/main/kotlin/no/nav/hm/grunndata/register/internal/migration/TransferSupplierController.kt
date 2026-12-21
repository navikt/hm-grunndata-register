package no.nav.hm.grunndata.register.internal.migration

import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Put
import io.micronaut.http.annotation.QueryValue
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import io.micronaut.transaction.annotation.Transactional
import io.swagger.v3.oas.annotations.Hidden
import no.nav.hm.grunndata.rapid.event.EventName
import no.nav.hm.grunndata.register.product.ProductDTOMapper
import no.nav.hm.grunndata.register.product.ProductRegistrationEventHandler
import no.nav.hm.grunndata.register.product.ProductRegistrationRepository
import no.nav.hm.grunndata.register.product.canCreateEvent
import no.nav.hm.grunndata.register.productagreement.ProductAgreementRegistrationRepository
import no.nav.hm.grunndata.register.series.SeriesRegistrationEventHandler
import no.nav.hm.grunndata.register.series.SeriesRegistrationRepository
import no.nav.hm.grunndata.register.series.canCreateEvent
import no.nav.hm.grunndata.register.series.toDTO
import no.nav.hm.grunndata.register.servicejob.*
import no.nav.hm.grunndata.register.supplier.SupplierRegistration
import no.nav.hm.grunndata.register.supplier.SupplierRepository
import org.slf4j.LoggerFactory
import java.time.LocalDateTime
import java.util.*

@Hidden
@Secured(SecurityRule.IS_ANONYMOUS)
@Controller("/internal/supplier")
open class TransferSupplierController(private val supplierRepository: SupplierRepository,
                             private val seriesRegistrationRepository: SeriesRegistrationRepository,
                             private val productRegistrationRepository: ProductRegistrationRepository,
                             private val productAgreementRegistrationRepository: ProductAgreementRegistrationRepository,
                             private val serviceJobRepository: ServiceJobRepository,
                             private val serviceAgreementRepository: ServiceAgreementRepository,
                             private val seriesRegistrationEventHandler: SeriesRegistrationEventHandler,
                             private val productRegistrationEventHandler: ProductRegistrationEventHandler,
                             private val serviceJobEventHandler: ServiceJobEventHandler,
                             private val serviceJobDTOMapper: ServiceJobDTOMapper,
                             private val productDTOMapper: ProductDTOMapper) {

    @Put("/transfer")
    suspend fun transfer(@QueryValue sourceSupplierId: UUID, @QueryValue targetSupplierId: UUID, @QueryValue dryRun: Boolean): SupplierTransferResult {
        val source = supplierRepository.findById(sourceSupplierId) ?: throw IllegalArgumentException("Source supplier $sourceSupplierId does not exist")
        val target = supplierRepository.findById(targetSupplierId) ?: throw IllegalArgumentException("Target $targetSupplierId does not exist")
        LOG.info("Transferring records from supplier {} to supplier {} with dryRun {}", source.name, target.name, dryRun)
        return transferSupplierRecords(source, target, dryRun)
    }

    @Transactional
    open suspend fun transferSupplierRecords(
        source: SupplierRegistration,
        target: SupplierRegistration,
        dryRun: Boolean
    ): SupplierTransferResult {
        val now = LocalDateTime.now()
        val sourceSupplierId = source.id
        val targetSupplierId = target.id
        val series = seriesRegistrationRepository.findBySupplierId(sourceSupplierId)
        LOG.info("Found {} series to transfer", series.size)
        val updatedSeries = if (!dryRun) {
            series.map {
                seriesRegistrationRepository.update(it.copy(supplierId = targetSupplierId, updated = now))
            }
        } else emptyList()

        val products = productRegistrationRepository.findBySupplierId(sourceSupplierId)
        LOG.info("Found {} products to transfer", products.size)
        val updatedProducts = if (!dryRun) {
            products.map {
                productRegistrationRepository.update(it.copy(supplierId = targetSupplierId, updated = now))
            }
        } else emptyList()

        val productAgreements = productAgreementRegistrationRepository.findBySupplierId(sourceSupplierId)
        LOG.info("Found {} product agreements to transfer", productAgreements.size)
        val updatedProductAgreements = if (!dryRun) {
            productAgreements.map {
                productAgreementRegistrationRepository.update(it.copy(supplierId = targetSupplierId, updated = now))
            }
        } else emptyList()

        val serviceJobs = serviceJobRepository.findBySupplierId(sourceSupplierId)
        LOG.info("Found {} service jobs to transfer", serviceJobs.size)
        val updatedServiceJobs = if (!dryRun) {
            serviceJobs.map {
                serviceJobRepository.update(it.copy(supplierId = targetSupplierId, updated = now))
            }
        } else emptyList()

        val serviceAgreements = serviceAgreementRepository.findBySupplierId(sourceSupplierId)
        LOG.info("Found {} service agreements to transfer", serviceAgreements.size)
        val updatedServiceAgreements = if (!dryRun) {
            serviceAgreements.map {
                serviceAgreementRepository.update(it.copy(supplierId = targetSupplierId, updated = now))
            }
        } else emptyList()

        for (s in updatedSeries.filter { it.canCreateEvent() }) {
            seriesRegistrationEventHandler.queueDTORapidEvent(s.toDTO(), EventName.registeredSeriesV1)
        }
        for (p in updatedProducts.filter { it.canCreateEvent() }) {
            productRegistrationEventHandler.queueDTORapidEvent(
                productDTOMapper.toDTO(p),
                EventName.registeredProductV1,
            )
        }
        for (job in updatedServiceJobs.filter { it.canCreateEvent() }) {
            serviceJobEventHandler.queueDTORapidEvent(serviceJobDTOMapper.toDTO(job), EventName.registeredServiceJobV1)
        }

        return SupplierTransferResult(
            dryRun = dryRun,
            source = source.name,
            target = target.name,
            series = series.size,
            products = products.size,
            serviceJobs = serviceJobs.size,
            productAgreements = productAgreements.size,
            serviceAgreements = serviceAgreements.size,
            productList = updatedProducts.map { it.id },
            seriesList = updatedSeries.map { it.id },
            serviceJobList = updatedServiceJobs.map { it.id }
        )
    }

    companion object {
        private val LOG = LoggerFactory.getLogger(TransferSupplierController::class.java)
    }
}

data class SupplierTransferResult(
    val dryRun: Boolean,
    val source: String,
    val target: String,
    val series: Int,
    val products: Int,
    val serviceJobs: Int,
    val productAgreements: Int,
    val serviceAgreements: Int,
    val productList: List<UUID> = emptyList(),
    val seriesList: List<UUID> = emptyList(),
    val serviceJobList: List<UUID> = emptyList()
)