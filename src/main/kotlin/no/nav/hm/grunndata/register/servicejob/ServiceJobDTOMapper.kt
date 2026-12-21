package no.nav.hm.grunndata.register.servicejob

import jakarta.inject.Singleton
import no.nav.hm.grunndata.rapid.dto.ServiceAgreementInfo

@Singleton
class ServiceJobDTOMapper(
    private val serviceAgreementRepository: ServiceAgreementRepository
) {

    suspend fun toDTO(serviceJob: ServiceJob): ServiceJobDTO {
        val agreements = serviceAgreementRepository.findByServiceId(serviceJob.id).map { agree ->
            ServiceAgreementInfo(
                agreementId = agree.agreementId,
                status = agree.status,
                published = agree.published,
                expired = agree.expired
            )
        }
        return ServiceJobDTO(
            id = serviceJob.id,
            title = serviceJob.title,
            supplierId = serviceJob.supplierId,
            supplierRef = serviceJob.supplierRef,
            hmsNr = serviceJob.hmsArtNr,
            isoCategory = serviceJob.isoCategory,
            published = serviceJob.published,
            expired = serviceJob.expired,
            updated = serviceJob.updated,
            draftStatus = serviceJob.draftStatus,
            status = serviceJob.status,
            created = serviceJob.created,
            updatedBy = serviceJob.updatedBy,
            createdBy = serviceJob.createdBy,
            createdByUser = serviceJob.createdByUser,
            updatedByUser = serviceJob.updatedByUser,
            attributes = serviceJob.attributes,
            agreements = agreements,
            version = serviceJob.version
        )
    }
}