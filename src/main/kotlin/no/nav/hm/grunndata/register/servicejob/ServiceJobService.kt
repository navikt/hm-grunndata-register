package no.nav.hm.grunndata.register.servicejob

import io.micronaut.transaction.annotation.Transactional
import jakarta.inject.Singleton
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import no.nav.hm.grunndata.rapid.dto.DraftStatus
import no.nav.hm.grunndata.rapid.dto.ProductAgreementStatus
import no.nav.hm.grunndata.rapid.dto.ServiceAgreementInfo
import no.nav.hm.grunndata.rapid.dto.ServiceAgreementStatus
import no.nav.hm.grunndata.rapid.event.EventName
import no.nav.hm.grunndata.register.catalog.ServiceAgreementDTO
import no.nav.hm.grunndata.register.productagreement.ProductAgreementRegistrationDTO
import no.nav.hm.grunndata.register.productagreement.toDTO
import java.time.LocalDateTime
import java.util.UUID
import kotlin.collections.map

@Singleton
open class ServiceJobService(
    private val serviceJobRepository: ServiceJobRepository,
    private val serviceJobEventHandler: ServiceJobEventHandler,
    private val serviceAgreementRepository: ServiceAgreementRepository,
    private val serviceJobDTOMapper: ServiceJobDTOMapper
) {


    open suspend fun saveServiceAgreement(
        serviceAgreement: ServiceAgreement,
        isUpdate: Boolean = false
    ) {
        if (isUpdate) update(serviceAgreement) else save(serviceAgreement)
    }

    open suspend fun saveAndCreateEventIfNotDraft(
        serviceJob: ServiceJob,
        isUpdate: Boolean = false
    ): ServiceJob {
        val saved = if (isUpdate) update(serviceJob) else save(serviceJob)
        if (saved.canCreateEvent()) {
            serviceJobEventHandler.queueDTORapidEvent(serviceJobDTOMapper.toDTO(saved), eventName = EventName.registeredServiceJobV1)
        }
        return saved
    }

    open suspend fun queueServiceJobEventIfNotDraft(
        serviceJob: ServiceJob
    ) {
        if (serviceJob.canCreateEvent()) {
            serviceJobEventHandler.queueDTORapidEvent(serviceJobDTOMapper.toDTO(serviceJob), eventName = EventName.registeredServiceJobV1)
        }
    }

    private suspend fun save(serviceJob: ServiceJob): ServiceJob {
        return serviceJobRepository.save(serviceJob)
    }

    private suspend fun update(serviceJob: ServiceJob): ServiceJob {
        return serviceJobRepository.update(serviceJob)
    }

    private suspend fun save(serviceAgreement: ServiceAgreement): ServiceAgreement {
        return serviceAgreementRepository.save(serviceAgreement)
    }

    private suspend fun update(serviceAgreement: ServiceAgreement): ServiceAgreement {
        return serviceAgreementRepository.update(serviceAgreement)
    }

    suspend fun findByAgreementId(agreementId: UUID): List<ServiceJobDTO> {
        val agreements = serviceAgreementRepository.findByAgreementId(agreementId)
        if (agreements.isEmpty()) return emptyList()

        val serviceIds = agreements.map { it.serviceId }.toSet()
        val jobs = serviceJobRepository.findAll().filter { it.id in serviceIds }
        return jobs.map { serviceJobDTOMapper.toDTO(it) }.toList()
    }

    suspend fun findServiceJobEntitiesByAgreementId(agreementId: UUID): List<ServiceJob> {
        val agreements = serviceAgreementRepository.findByAgreementId(agreementId)
        if (agreements.isEmpty()) return emptyList()
        val serviceIds = agreements.map { it.serviceId }.toSet()
        return serviceJobRepository.findAll().filter { it.id in serviceIds }.toList()
    }

    suspend fun findByAgreementIdAndStatusAndPublishedBeforeAndExpiredAfter(
        agreementId: UUID,
        status: ServiceAgreementStatus,
        published: LocalDateTime,
        expired: LocalDateTime,
    ): List<ServiceAgreement> =
        serviceAgreementRepository.findByAgreementIdAndStatusAndPublishedBeforeAndExpiredAfter(
            agreementId,
            status,
            published,
            expired,
        )

    suspend fun updateServiceJobTitleOrHmsArtNr(
        id: UUID,
        title: String?,
        hmsArtNr: String?,
    ): ServiceJobDTO? {
        val existing = serviceJobRepository.findById(id) ?: return null

        val updated = existing.copy(
            title = title ?: existing.title,
            hmsArtNr = hmsArtNr ?: existing.hmsArtNr,
        )

        val saved = update(updated)
        queueServiceJobEventIfNotDraft(saved)
        return serviceJobDTOMapper.toDTO(saved)
    }

    @Transactional
    open suspend fun deleteById(id: UUID): Boolean {
        val existing = serviceJobRepository.findById(id) ?: return false
        serviceAgreementRepository.deleteByServiceId(id)
        serviceJobRepository.delete(existing)
        return true
    }
}