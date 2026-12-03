package no.nav.hm.grunndata.register.agreement

import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.micronaut.data.repository.jpa.criteria.PredicateSpecification
import jakarta.inject.Singleton
import jakarta.transaction.Transactional
import java.time.LocalDateTime
import java.util.UUID
import no.nav.hm.grunndata.rapid.dto.AgreementStatus
import no.nav.hm.grunndata.rapid.dto.DraftStatus
import no.nav.hm.grunndata.rapid.event.EventName
import no.nav.hm.grunndata.register.productagreement.ProductAgreementRegistrationService

@Singleton
open class AgreementRegistrationService(
    private val agreementRegistrationRepository: AgreementRegistrationRepository,
    private val agreementRegistrationEventHandler: AgreementRegistrationEventHandler,
    private val delkontraktRegistrationRepository: DelkontraktRegistrationRepository,
    private val productAgreementRegistrationService: ProductAgreementRegistrationService,
) {


    open suspend fun findById(id: UUID): AgreementRegistrationDTO? =
        agreementRegistrationRepository.findById(id)?.toDTO()

    open suspend fun save(dto: AgreementRegistrationDTO): AgreementRegistrationDTO =
        agreementRegistrationRepository.save(dto.toEntity()).toDTO()

    open suspend fun update(dto: AgreementRegistrationDTO): AgreementRegistrationDTO =
        agreementRegistrationRepository.update(dto.toEntity()).toDTO()


    @Transactional
    open suspend fun saveAndCreateEventIfNotDraft(
        dto: AgreementRegistrationDTO,
        isUpdate: Boolean
    ): AgreementRegistrationDTO {
        // When updating, check if expired has changed compared to the current persisted agreement
        val existing = if (isUpdate) agreementRegistrationRepository.findById(dto.id) else null
        val expiredChanged = existing?.expired != null && existing.expired != dto.expired

        val saved = if (isUpdate) update(dto) else save(dto)

        if (isUpdate && expiredChanged) {
            // Cascade new expiry date to all product agreements linked to this agreement
            productAgreementRegistrationService.updateExpiredForAgreement(saved.id, saved.expired)
        }

        if (saved.draftStatus == DraftStatus.DONE) {
            agreementRegistrationEventHandler.queueDTORapidEvent(saved, eventName = EventName.registeredAgreementV1)
        }
        return saved
    }

    open suspend fun findAll(
        spec: PredicateSpecification<AgreementRegistration>?,
        pageable: Pageable
    ): Page<AgreementBasicInformationDto> =
        agreementRegistrationRepository.findAll(spec, pageable).map { it.toBasicInformationDto() }

    open suspend fun findAllAdmin(
        spec: PredicateSpecification<AgreementRegistration>?,
        pageable: Pageable
    ): Page<AgreementAdminBasicInformationDto> =
        agreementRegistrationRepository.findAll(spec, pageable).map { it.toAdminBasicInformationDto() }

    open suspend fun findByReference(reference: String): AgreementRegistrationDTO? =
        agreementRegistrationRepository.findByReference(reference)?.toDTO()

    open suspend fun findByReferenceLike(reference: String): AgreementRegistrationDTO? =
        agreementRegistrationRepository.findByReferenceLike(reference)?.toDTO()

    open suspend fun findAgreementsToBePublish(): List<AgreementRegistrationDTO> = agreementRegistrationRepository
        .findByDraftStatusAndAgreementStatusAndPublishedBeforeAndExpiredAfter(
            draftStatus = DraftStatus.DONE,
            status = AgreementStatus.INACTIVE,
            published = LocalDateTime.now(),
            expired = LocalDateTime.now())
        .map { it.toDTO() }

    open suspend fun findExpiringAgreements() = agreementRegistrationRepository.findByDraftStatusAndAgreementStatusAndExpiredBefore(
            draftStatus = DraftStatus.DONE,
            status = AgreementStatus.ACTIVE,
            expired = LocalDateTime.now()
        ).map { it.toDTO() }


    suspend fun AgreementRegistration.toDTO(): AgreementRegistrationDTO = AgreementRegistrationDTO(
        id = id, draftStatus = draftStatus, agreementStatus = agreementStatus,
        title = title, reference = reference, created = created,
        updated = updated, published = published, expired = expired, createdByUser = createdByUser,
        updatedByUser = updatedByUser, createdBy = createdBy, updatedBy = updatedBy,
        agreementData = agreementData, version = version, previousAgreement = previousAgreement,
        delkontraktList = delkontraktRegistrationRepository.findByAgreementId(id).map { it.toDTO() }
    )
}
