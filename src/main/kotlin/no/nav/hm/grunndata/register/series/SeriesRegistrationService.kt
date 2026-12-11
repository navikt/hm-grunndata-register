package no.nav.hm.grunndata.register.series

import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.micronaut.data.model.jpa.criteria.impl.expression.LiteralExpression
import io.micronaut.data.repository.jpa.criteria.PredicateSpecification
import io.micronaut.data.runtime.criteria.get
import io.micronaut.data.runtime.criteria.where
import io.micronaut.http.multipart.CompletedFileUpload
import io.micronaut.security.authentication.Authentication
import jakarta.inject.Singleton
import jakarta.persistence.criteria.Predicate
import jakarta.transaction.Transactional
import java.time.LocalDateTime
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toSet
import kotlinx.coroutines.reactive.asFlow
import no.nav.hm.grunndata.rapid.dto.AdminStatus
import no.nav.hm.grunndata.rapid.dto.DocumentUrl
import no.nav.hm.grunndata.rapid.dto.DraftStatus
import no.nav.hm.grunndata.rapid.dto.MediaSourceType
import no.nav.hm.grunndata.rapid.dto.MediaType
import no.nav.hm.grunndata.rapid.dto.RegistrationStatus
import no.nav.hm.grunndata.rapid.dto.SeriesStatus
import no.nav.hm.grunndata.rapid.dto.TechData
import no.nav.hm.grunndata.rapid.event.EventName
import no.nav.hm.grunndata.register.REGISTER
import no.nav.hm.grunndata.register.error.BadRequestException
import no.nav.hm.grunndata.register.error.ErrorType
import no.nav.hm.grunndata.register.iso.v22.Iso22Service
import no.nav.hm.grunndata.register.iso.IsoVersion
import no.nav.hm.grunndata.register.iso.SeriesIsoMapper
import no.nav.hm.grunndata.register.media.MediaUploadService
import no.nav.hm.grunndata.register.media.ObjectType
import no.nav.hm.grunndata.register.product.MediaInfoDTO
import no.nav.hm.grunndata.register.product.ProductRegistration
import no.nav.hm.grunndata.register.product.ProductRegistrationService
import no.nav.hm.grunndata.register.product.isAdmin
import no.nav.hm.grunndata.register.product.isHms
import no.nav.hm.grunndata.register.product.isSupplier
import no.nav.hm.grunndata.register.product.mapSuspend
import no.nav.hm.grunndata.register.security.supplierId
import no.nav.hm.grunndata.register.supplier.SupplierRegistrationService
import no.nav.hm.grunndata.register.techlabel.TechLabelService
import org.reactivestreams.Publisher
import org.slf4j.LoggerFactory

@Singleton
open class SeriesRegistrationService(
    private val seriesRegistrationRepository: SeriesRegistrationRepository,
    private val productRegistrationService: ProductRegistrationService,
    private val seriesRegistrationEventHandler: SeriesRegistrationEventHandler,
    private val supplierService: SupplierRegistrationService,
    private val mediaUploadService: MediaUploadService,
    private val techLabelService: TechLabelService,
    private val iso22Service: Iso22Service,
    private val seriesIsoMapper: SeriesIsoMapper,
) {
    companion object {
        private val LOG = LoggerFactory.getLogger(SeriesRegistrationService::class.java)
    }

    sealed class ChangeToPartResult {
        object Ok : ChangeToPartResult()
        object AlreadyPart : ChangeToPartResult()
        object NotFound : ChangeToPartResult()
    }

    @Transactional
    open suspend fun changeMainProductToPart(
        seriesUUID: UUID,
        accessory: Boolean,
        newIsoCode: String,
        resetTechnicalData: Boolean,
        isoVersion: IsoVersion = IsoVersion.v16,
    ): ChangeToPartResult {
        val series = findById(seriesUUID) ?: return ChangeToPartResult.NotFound
        if (!series.mainProduct) return ChangeToPartResult.AlreadyPart

        val updatedSeries = seriesIsoMapper.update(series, newIsoCode, isoVersion).copy(mainProduct = false)
        val products = productRegistrationService.findAllBySeriesUuid(seriesUUID)
        products.forEach { product ->
            val updatedProduct = product.copy(
                mainProduct = false,
                accessory = accessory,
                sparePart = !accessory,
                productData = if (resetTechnicalData)
                    product.productData.copy(techData = createTechDataDraft(newIsoCode, isoVersion))
                else
                    product.productData
            )
            productRegistrationService.saveAndCreateEventIfNotDraftAndApproved(updatedProduct, isUpdate = true)
        }
        saveAndCreateEventIfNotDraftAndApproved(updatedSeries, isUpdate = true)
        return ChangeToPartResult.Ok
    }

    @Transactional
    open suspend fun moveVariantsToSeries(
        seriesId: UUID,
        productIds: List<UUID>,
        authentication: Authentication,
    ) {
        val seriesTo =
            findById(seriesId)
                ?: throw BadRequestException("Series with id $seriesId does not exist")
        productIds.forEach { productId ->
            productRegistrationService.findById(productId)?.let {
                productRegistrationService.update(
                    it.copy(
                        seriesUUID = seriesId,
                        adminStatus = AdminStatus.PENDING,
                        updatedByUser = authentication.name,
                        updated = LocalDateTime.now(),
                    ),
                )
            }
        }
        update(
            seriesTo.copy(
                adminStatus = AdminStatus.PENDING,
                updated = LocalDateTime.now(),
                updatedByUser = authentication.name,
            ),
        )
    }

    suspend fun findById(id: UUID): SeriesRegistration? = seriesRegistrationRepository.findById(id)


    suspend fun findToApproveById(id: UUID): SeriesToApproveDTO? =
        seriesRegistrationRepository.findById(id)?.toSeriesToApproveDTO()

    suspend fun findById(id: UUID, authentication: Authentication): SeriesRegistration? =
        if (authentication.isSupplier()) {
            seriesRegistrationRepository.findByIdAndSupplierIdAndStatusIn(
                id,
                authentication.supplierId(),
                listOf(SeriesStatus.ACTIVE, SeriesStatus.INACTIVE),
            )
        } else {
            seriesRegistrationRepository.findByIdAndStatusIn(
                id,
                listOf(SeriesStatus.ACTIVE, SeriesStatus.INACTIVE),
            )
        }

    open suspend fun findByIdIn(ids: List<UUID>) = seriesRegistrationRepository.findByIdIn(ids)

    suspend fun update(
        dto: SeriesRegistration,
    ) = seriesRegistrationRepository.update(dto)

    suspend fun save(
        dto: SeriesRegistration,
    ) = seriesRegistrationRepository.save(dto)

    @Transactional
    open suspend fun saveAndCreateEventIfNotDraftAndApproved(
        dto: SeriesRegistration,
        isUpdate: Boolean,
        eventName: String = EventName.registeredSeriesV1,
    ): SeriesRegistration {
        val saved = if (isUpdate) update(dto) else save(dto)
        if (saved.canCreateEvent()) {
            seriesRegistrationEventHandler.queueDTORapidEvent(saved.toDTO(), eventName = eventName)
        }
        return saved
    }

    suspend fun findAll(
        spec: PredicateSpecification<SeriesRegistration>?,
        pageable: Pageable,
    ): Page<SeriesRegistration> = seriesRegistrationRepository.findAll(spec, pageable)

    suspend fun findSeriesIdsOnAgreement(): List<UUID> =
        seriesRegistrationRepository.findSeriesIdsOnAgreement()

    suspend fun findSeriesIdsWithMissingMediaType(mediaType: String): List<UUID> =
        seriesRegistrationRepository.findIdsWithMissingMediaType(mediaType)

    suspend fun findByIdAndSupplierId(
        id: UUID,
        supplierId: UUID,
    ): SeriesRegistration? = seriesRegistrationRepository.findByIdAndSupplierId(id, supplierId)

    suspend fun findBySupplierId(supplierId: UUID): List<SeriesRegistration> =
        seriesRegistrationRepository.findBySupplierId(supplierId)

    @Transactional
    open suspend fun moveOwnerForSeries(series: SeriesRegistration, toSupplierId: UUID): SeriesRegistration {
        productRegistrationService.findAllBySeriesUuid(series.id).forEach { product ->
            productRegistrationService.update(product.copy(supplierId = toSupplierId, updated = LocalDateTime.now()))
        }
        return saveAndCreateEventIfNotDraftAndApproved(series.copy(supplierId = toSupplierId), true)
    }

    suspend fun createDraftWith(
        supplierId: UUID,
        authentication: Authentication,
        draftWithDTO: SeriesDraftWithDTO,
    ): SeriesRegistration {
        val id = UUID.randomUUID()
        val series =
            SeriesRegistration(
                id = id,
                supplierId = supplierId,
                isoCategory = draftWithDTO.isoCategory,
                isoCategory22 = draftWithDTO.isoCategory22,
                title = draftWithDTO.title,
                text = "",
                identifier = id.toString(),
                draftStatus = DraftStatus.DRAFT,
                adminStatus = AdminStatus.PENDING,
                status = SeriesStatus.ACTIVE,
                createdBy = REGISTER,
                updatedBy = REGISTER,
                createdByUser = authentication.name,
                updatedByUser = authentication.name,
                created = LocalDateTime.now(),
                updated = LocalDateTime.now(),
                seriesData = SeriesDataDTO(media = emptySet()),
                version = 0,
            )
        val draft = save(series)
        LOG.info("Created draft series with id {} for supplier {}", id, supplierId)
        return draft
    }

    private fun buildCriteriaSpecPendingProducts(
        params: java.util.HashMap<String, String>?
    ): PredicateSpecification<SeriesRegistration> =
        PredicateSpecification<SeriesRegistration> { root, criteriaBuilder ->
            val predicates = mutableListOf<Predicate>()
            predicates.add(
                criteriaBuilder.equal(
                    root[SeriesRegistration::adminStatus],
                    AdminStatus.PENDING
                )

            )
            predicates.add(
                criteriaBuilder.equal(
                    root[SeriesRegistration::draftStatus],
                    DraftStatus.DONE
                )
            )
            predicates.add(
                criteriaBuilder.notEqual(
                    root[SeriesRegistration::status],
                    SeriesStatus.DELETED
                )
            )
            params?.let {

                if (it.containsKey("supplierFilter")) {
                    predicates.add(
                        criteriaBuilder.equal(
                            root[SeriesRegistration::supplierId],
                            UUID.fromString(it["supplierFilter"])
                        )
                    )
                }

                if (it.containsKey("mainProduct")) {
                    predicates.add(
                        criteriaBuilder.equal(
                            root[SeriesRegistration::mainProduct],
                            it["mainProduct"].toBoolean()
                        ),
                    )
                }

                if (it.containsKey("isPublished")) {
                    if (it["isPublished"].toBoolean()) {
                        predicates.add(
                            criteriaBuilder.isNotNull(
                                root[SeriesRegistration::published]
                            )
                        )
                    } else {
                        predicates.add(
                            criteriaBuilder.isNull(
                                root[SeriesRegistration::published]
                            )
                        )
                    }
                }

                if (it.containsKey("createdByAdmin")) {
                    predicates.add(
                        criteriaBuilder.equal(
                            root[SeriesRegistration::createdByAdmin],
                            it["createdByAdmin"].toBoolean()
                        )
                    )
                }

                if (it.containsKey("title")) {
                    val term = it["title"]?.lowercase(Locale.getDefault())
                    predicates.add(
                        criteriaBuilder.like(
                            criteriaBuilder.lower(root[SeriesRegistration::title]),
                            LiteralExpression("%$term%"),
                        ),
                    )
                }
                // Return the combined predicates
                if (predicates.isNotEmpty()) {
                    criteriaBuilder.and(*predicates.toTypedArray())
                } else {
                    null
                }
            }
        }

    private suspend fun SeriesRegistration.toSeriesToApproveDTO(): SeriesToApproveDTO {
        val status = published?.let { "CHANGE" } ?: "NEW"
        val supplier = supplierService.findById(supplierId)
        val imageUri = seriesData.media.sortedBy { it.priority }.firstOrNull { it.type == MediaType.IMAGE }?.uri

        return SeriesToApproveDTO(
            title = title,
            supplierName = supplier?.name ?: "",
            seriesUUID = id,
            status = status,
            firstImgUri = imageUri,
            isExpired = expired <= LocalDateTime.now(),
            updated = updated,
            mainProduct = mainProduct
        )
    }

    @Transactional
    open suspend fun requestApprovalForSeriesAndVariants(seriesToUpdate: SeriesRegistration): SeriesRegistration {
        val updatedSeries =
            seriesToUpdate.copy(
                draftStatus = DraftStatus.DONE,
                adminStatus = AdminStatus.PENDING,
                updatedBy = REGISTER,
            )

        val variantsToUpdate =
            productRegistrationService.findBySeriesUUIDAndSupplierId(
                seriesToUpdate.id,
                seriesToUpdate.supplierId,
            ).map {
                it.copy(
                    draftStatus = DraftStatus.DONE,
                    adminStatus = AdminStatus.PENDING,
                    updatedBy = REGISTER,
                )
            }

        saveAndCreateEventIfNotDraftAndApproved(updatedSeries, true)
        productRegistrationService.saveAllAndCreateEventIfNotDraftAndApproved(variantsToUpdate, true)

        return updatedSeries
    }

    @Transactional
    open suspend fun setSeriesToDraftStatus(
        seriesToUpdate: SeriesRegistration,
        authentication: Authentication,
    ): SeriesRegistration {
        val updatedSeries =
            seriesToUpdate.copy(
                draftStatus = DraftStatus.DRAFT,
                adminStatus = AdminStatus.PENDING,
                updatedBy = REGISTER,
            )

        val variantsToUpdate =
            productRegistrationService.findAllBySeriesUuid(
                seriesToUpdate.id,
            ).map {
                it.copy(
                    draftStatus = DraftStatus.DRAFT,
                    adminStatus = AdminStatus.PENDING,
                    updatedBy = REGISTER,
                )
            }

        saveAndCreateEventIfNotDraftAndApproved(updatedSeries, true)
        productRegistrationService.saveAllAndCreateEventIfNotDraftAndApproved(variantsToUpdate, true)

        return updatedSeries
    }

    @Transactional
    open suspend fun deleteSeries(
        seriesToDelete: SeriesRegistration,
        authentication: Authentication,
    ): SeriesRegistration {
        val updatedSeries =
            seriesToDelete.copy(
                status = SeriesStatus.DELETED,
                expired = LocalDateTime.now(),
                updatedByUser = authentication.name,
                updatedBy = REGISTER,
                updated = LocalDateTime.now(),
            )

        val deleted = saveAndCreateEventIfNotDraftAndApproved(updatedSeries, isUpdate = true)

        val variantsToDelete =
            productRegistrationService.findAllBySeriesUuid(seriesToDelete.id).map {
                it.copy(
                    registrationStatus = RegistrationStatus.DELETED,
                    expired = LocalDateTime.now(),
                    updatedByUser = authentication.name,
                    updatedBy = REGISTER,
                    updated = LocalDateTime.now(),
                )
            }

        productRegistrationService.saveAllAndCreateEventIfNotDraftAndApproved(variantsToDelete, isUpdate = true)

        return deleted
    }

    open suspend fun deleteDraft(
        seriesToDelete: SeriesRegistration,
        authentication: Authentication
    ) {
        if (authentication.isSupplier() && seriesToDelete.supplierId != authentication.supplierId()) {
            throw BadRequestException("series belongs to another supplier", type = ErrorType.UNAUTHORIZED)
        }
        if (seriesToDelete.published != null) {
            throw BadRequestException("series ${seriesToDelete.id} is not a draft", ErrorType.INVALID_VALUE)
        }

        productRegistrationService.deleteDraftVariants(
            productRegistrationService.findAllBySeriesUuid(seriesToDelete.id).map(ProductRegistration::id),
            authentication
        )

        LOG.info("delete called for series {}", seriesToDelete.id)

        seriesRegistrationRepository.delete(seriesToDelete)
    }

    open suspend fun findSeriesToApprove(
        pageable: Pageable,
        params: java.util.HashMap<String, String>?,
    ): Page<SeriesToApproveDTO> {
        return seriesRegistrationRepository
            .findAll(buildCriteriaSpecPendingProducts(params), pageable)
            .mapSuspend { it.toSeriesToApproveDTO() }
    }

    @Transactional
    open suspend fun approveManySeriesAndVariants(
        seriesListToUpdate: List<SeriesRegistration>,
        authentication: Authentication,
    ): List<SeriesRegistration> =
        seriesListToUpdate.map { series ->
            approveSeriesAndVariants(series, authentication)
        }

    @Transactional
    open suspend fun approveSeriesAndVariants(
        seriesToUpdate: SeriesRegistration,
        authentication: Authentication,
    ): SeriesRegistration {
        val updatedSeries =
            saveAndCreateEventIfNotDraftAndApproved(
                seriesToUpdate.copy(
                    message = null,
                    adminStatus = AdminStatus.APPROVED,
                    draftStatus = DraftStatus.DONE,
                    updatedBy = REGISTER,
                    published = seriesToUpdate.published ?: LocalDateTime.now(),
                ),
                isUpdate = true,
            )

        val variantsToUpdate =
            productRegistrationService.findAllBySeriesUUIDAndAdminStatus(
                seriesToUpdate.id,
                AdminStatus.PENDING,
            ).map {
                it.copy(
                    adminStatus = AdminStatus.APPROVED,
                    draftStatus = DraftStatus.DONE,
                    updatedBy = REGISTER,
                    published = it.published ?: LocalDateTime.now(),
                )
            }

        productRegistrationService.saveAllAndCreateEventIfNotDraftAndApproved(
            variantsToUpdate,
            true,
        )

        return updatedSeries
    }

    @Transactional
    open suspend fun rejectSeriesAndVariants(
        seriesToUpdate: SeriesRegistration,
        message: String?,
        authentication: Authentication,
    ): SeriesRegistration {
        val updatedSeries =
            saveAndCreateEventIfNotDraftAndApproved(
                seriesToUpdate.copy(
                    message = message,
                    adminStatus = AdminStatus.REJECTED,
                    updatedBy = REGISTER,
                ),
                isUpdate = true,
            )

        val variantsToUpdate =
            productRegistrationService.findAllBySeriesUUIDAndAdminStatus(
                seriesToUpdate.id,
                AdminStatus.PENDING,
            ).map {
                if (it.adminStatus != AdminStatus.PENDING) throw BadRequestException("product is not pending approval")
                if (it.draftStatus != DraftStatus.DONE) throw BadRequestException("product is not done")
                if (it.registrationStatus == RegistrationStatus.DELETED) {
                    throw BadRequestException(
                        "RegistrationStatus should not be be Deleted",
                    )
                }
                it.copy(
                    adminStatus = AdminStatus.REJECTED,
                    updatedBy = REGISTER,
                )
            }

        productRegistrationService.saveAllAndCreateEventIfNotDraftAndApproved(
            variantsToUpdate,
            true,
        )

        return updatedSeries
    }

    @Transactional
    open suspend fun setPublishedSeriesRegistrationStatus(
        seriesToUpdate: SeriesRegistration,
        authentication: Authentication,
        status: SeriesStatus,
    ): SeriesRegistration {
        if (seriesToUpdate.published == null || seriesToUpdate.draftStatus != DraftStatus.DRAFT) {
            throw IllegalArgumentException(
                "series cant be set to expired. published = ${seriesToUpdate.published}, draftstatus: ${seriesToUpdate.draftStatus}}",
            )
        }

        val newExpirationDate =
            if (status == SeriesStatus.INACTIVE) LocalDateTime.now() else LocalDateTime.now().plusYears(10)

        val updatedSeries =
            seriesToUpdate.copy(
                status = status,
                expired = newExpirationDate,
                updated = LocalDateTime.now(),
                updatedBy = REGISTER,
                updatedByUser = authentication.name,
            )

        val oldRegistrationStatus =
            if (status == SeriesStatus.ACTIVE) RegistrationStatus.INACTIVE else RegistrationStatus.ACTIVE
        val newRegistrationStatus =
            if (status == SeriesStatus.ACTIVE) RegistrationStatus.ACTIVE else RegistrationStatus.INACTIVE

        val variantsToUpdate =
            productRegistrationService.findAllBySeriesUUIDAndRegistrationStatusAndPublishedIsNotNull(
                seriesToUpdate.id,
                oldRegistrationStatus,
            ).map {
                it.copy(
                    registrationStatus = newRegistrationStatus,
                    expired = newExpirationDate,
                    updated = LocalDateTime.now(),
                    updatedBy = REGISTER,
                    updatedByUser = authentication.name,
                )
            }

        saveAndCreateEventIfNotDraftAndApproved(updatedSeries, true)
        productRegistrationService.saveAllAndCreateEventIfNotDraftAndApproved(
            variantsToUpdate,
            true,
        )

        return updatedSeries
    }

    @Transactional
    open suspend fun patchSeries(
        id: UUID,
        patch: UpdateSeriesRegistrationDTO,
        authentication: Authentication,
        isoVersion: IsoVersion = IsoVersion.v16,
    ): SeriesRegistration {
        val inDbSeries = getSeriesValidate(id, authentication)

        val patchIsoCategory22 = patch.isoCategory22?.filterNot { it.isWhitespace() }
        if (patchIsoCategory22 != null && patchIsoCategory22 != inDbSeries.isoCategory22) {
            if (iso22Service.lookUpCode(patchIsoCategory22) == null) {
                throw BadRequestException("Iso22 category $patchIsoCategory22 does not exist")
            }
        }

        val inDbSeriesData = inDbSeries.seriesData
        val inDbSeriesAttributes = inDbSeries.seriesData.attributes

        val seriesDataAttributes = inDbSeries.seriesData.attributes.copy(
            keywords = patch.keywords ?: inDbSeriesAttributes.keywords,
            url = patch.url ?: inDbSeriesAttributes.url,
            documentUrls = patch.documentUrls ?: inDbSeriesAttributes.documentUrls,
            compatibleWith = inDbSeriesAttributes.compatibleWith,
        )

        val seriesData = inDbSeries.seriesData.copy(
            media = inDbSeriesData.media,
            attributes = seriesDataAttributes,
        )

        val requestedIsoCategory22 = patchIsoCategory22?.takeIf {
            it != inDbSeries.isoCategory22 || patch.resetTechnicalData == true
        }
        val requestedIsoCategory = patch.isoCategory?.takeIf {
            it != inDbSeries.isoCategory || patch.resetTechnicalData == true
        }
        val iso16Changed = patch.isoCategory != null && patch.isoCategory != inDbSeries.isoCategory
        val iso22Changed = patchIsoCategory22 != null && patchIsoCategory22 != inDbSeries.isoCategory22
        val categoryVersion = when {
            iso22Changed && !iso16Changed -> IsoVersion.v22
            iso16Changed && !iso22Changed -> IsoVersion.v16
            requestedIsoCategory22 != null && requestedIsoCategory == null -> IsoVersion.v22
            else -> isoVersion
        }
        val categoryCode = if (categoryVersion == IsoVersion.v22) requestedIsoCategory22 else requestedIsoCategory
        val updatedCategories = categoryCode?.let { seriesIsoMapper.update(inDbSeries, it, categoryVersion) } ?: inDbSeries
        val saved = saveAndCreateEventIfNotDraftAndApproved(
            updatedCategories
                .copy(
                    title = patch.title ?: inDbSeries.title,
                    text = patch.text ?: inDbSeries.text,
                    seriesData = seriesData,
                    updated = LocalDateTime.now(),
                    updatedByUser = authentication.name

                ),
            true,
        )

        if (categoryCode != null) {
            val products = productRegistrationService.findAllBySeriesUuid(id)
            products.forEach { product ->
                val updatedProduct = product.copy(
                    productData = if (patch.resetTechnicalData == true)
                        product.productData.copy(techData = createTechDataDraft(categoryCode, categoryVersion))
                    else
                        product.productData.copy(
                            techData = createTechDataDraftWithCopy(
                                product.productData.techData,
                                categoryCode,
                                categoryVersion
                            )
                        )
                )
                productRegistrationService.saveAndCreateEventIfNotDraftAndApproved(updatedProduct, isUpdate = true)
            }
        }

        return saved
    }

    suspend fun countBySupplier(supplierId: UUID): Long =
        seriesRegistrationRepository.count(
            where {
                root[SeriesRegistration::supplierId] eq supplierId
                root[SeriesRegistration::status] eq SeriesStatus.ACTIVE
            },
        )

    @Transactional
    open suspend fun uploadMediaAndUpdateSeries(
        seriesUUID: UUID,
        files: Publisher<CompletedFileUpload>,
        authentication: Authentication
    ) {
        val seriesToUpdate = getSeriesValidate(seriesUUID, authentication)

        val mediaDtos =
            files.asFlow().map { mediaUploadService.uploadMedia(it, seriesToUpdate.id, ObjectType.SERIES) }.toSet()

        var lowestPriority = seriesToUpdate.seriesData.media.let { oldMedia ->
            if (oldMedia.isEmpty()) 0 else oldMedia.maxOf { it.priority }
        }
        val mediaInfos =
            mediaDtos.map {
                MediaInfoDTO(
                    sourceUri = it.sourceUri,
                    filename = it.filename,
                    uri = it.uri,
                    type = it.type,
                    text = it.filename?.substringBeforeLast("."),
                    source = it.source,
                    updated = it.updated,
                    priority = ++lowestPriority
                )
            }.toSet()

        val newMedia = seriesToUpdate.seriesData.media.plus(mediaInfos)
        val newData = seriesToUpdate.seriesData.copy(media = newMedia)
        val newUpdate = seriesToUpdate.copy(
            seriesData = newData,
            updated = LocalDateTime.now(),
            updatedByUser = authentication.name,
            updatedBy = REGISTER,
        )

        saveAndCreateEventIfNotDraftAndApproved(newUpdate, isUpdate = true)
    }

    @Transactional
    open suspend fun updateSeriesMediaPriority(
        seriesUUID: UUID,
        media: List<MediaSort>,
        authentication: Authentication
    ) {
        val seriesToUpdate = getSeriesValidate(seriesUUID, authentication)

        val seriesMedia = seriesToUpdate.seriesData.media
        val updatedMedia = media.map { mediaSort ->
            seriesMedia.find { series -> series.uri == mediaSort.uri }?.copy(priority = mediaSort.priority)
                ?: throw BadRequestException(
                    message = "Media uri ${mediaSort.uri} not found",
                    type = ErrorType.INVALID_VALUE
                )
        }
        val mergedMedia =
            seriesMedia.filter { series -> !media.any { mediaSort -> mediaSort.uri == series.uri } }.plus(updatedMedia)
                .toSet()

        saveAndCreateEventIfNotDraftAndApproved(
            seriesToUpdate
                .copy(
                    seriesData = seriesToUpdate.seriesData.copy(media = mergedMedia),
                    updated = LocalDateTime.now(),
                    updatedByUser = authentication.name
                ),
            true,
        )
    }


    @Transactional
    open suspend fun deleteDocumentUrl(
        seriesUUID: UUID,
        documentUrl: String,
        authentication: Authentication
    ) {
        val seriesToUpdate = getSeriesValidate(seriesUUID, authentication)

        val existingDocumentUrls = seriesToUpdate.seriesData.attributes.documentUrls ?: emptyList()
        val updatedDocumentUrls: List<DocumentUrl> =
            existingDocumentUrls.filter { documentUrl != it.url }

        val updatedAttributes = seriesToUpdate.seriesData.attributes.copy(
            documentUrls = updatedDocumentUrls
        )

        val updatedSeriesData = seriesToUpdate.seriesData.copy(
            attributes = updatedAttributes
        )

        saveAndCreateEventIfNotDraftAndApproved(
            seriesToUpdate
                .copy(
                    seriesData = updatedSeriesData,
                    updated = LocalDateTime.now(),
                    updatedByUser = authentication.name
                ),
            true,
        )
    }

    @Transactional
    open suspend fun deleteSeriesMedia(
        seriesUUID: UUID,
        mediaUris: List<String>,
        authentication: Authentication
    ) {
        val seriesToUpdate = getSeriesValidate(seriesUUID, authentication)

        val seriesMedia = seriesToUpdate.seriesData.media
        val updatedMedia = seriesMedia.filter { !mediaUris.contains(it.uri) }.toSet()

        saveAndCreateEventIfNotDraftAndApproved(
            seriesToUpdate
                .copy(
                    seriesData = seriesToUpdate.seriesData.copy(media = updatedMedia),
                    updated = LocalDateTime.now(),
                    updatedByUser = authentication.name
                ),
            true,
        )
    }

    open suspend fun addDocumentUrl(
        seriesUUID: UUID,
        documentUrl: NewDocumentUrl,
        authentication: Authentication
    ) {

        val newDocumentUrl = DocumentUrl(url = documentUrl.uri, title = documentUrl.title)

        val seriesToUpdate = getSeriesValidate(seriesUUID, authentication)
        val existingDocumentUrls = seriesToUpdate.seriesData.attributes.documentUrls ?: emptyList()
        val updatedDocumentUrls: List<DocumentUrl> = existingDocumentUrls + newDocumentUrl

        val updatedAttributes = seriesToUpdate.seriesData.attributes.copy(
            documentUrls = updatedDocumentUrls
        )

        val updatedSeriesData = seriesToUpdate.seriesData.copy(
            attributes = updatedAttributes
        )

        saveAndCreateEventIfNotDraftAndApproved(
            seriesToUpdate
                .copy(
                    seriesData = updatedSeriesData,
                    updated = LocalDateTime.now(),
                    updatedByUser = authentication.name
                ),
            true,
        )
    }

    @Transactional
    open suspend fun addVideos(
        seriesUUID: UUID,
        videos: List<NewVideo>,
        authentication: Authentication
    ) {
        val seriesToUpdate = getSeriesValidate(seriesUUID, authentication)

        val mappedVideos = videos.map {
            MediaInfoDTO(
                sourceUri = "",
                uri = it.uri,
                type = MediaType.VIDEO,
                text = it.title,
                source = MediaSourceType.EXTERNALURL,
                priority = 0
            )
        }.toSet()

        val mergedMedia = seriesToUpdate.seriesData.media.plus(mappedVideos)

        saveAndCreateEventIfNotDraftAndApproved(
            seriesToUpdate
                .copy(
                    seriesData = seriesToUpdate.seriesData.copy(media = mergedMedia),
                    updated = LocalDateTime.now(),
                    updatedByUser = authentication.name
                ),
            true,
        )
    }

    @Transactional
    open suspend fun changeFileTitle(
        seriesUUID: UUID,
        file: FileTitleDto,
        authentication: Authentication
    ) {
        val seriesToUpdate = getSeriesValidate(seriesUUID, authentication)

        val seriesMedia = seriesToUpdate.seriesData.media
        val updatedMedia =
            seriesMedia.find { media -> media.uri == file.uri }?.copy(text = file.newFileTitle)
                ?: throw BadRequestException(
                    message = "Media uri ${file.uri} not found",
                    type = ErrorType.INVALID_VALUE
                )
        val mergedMedia =
            seriesMedia.filter { media -> media.uri != file.uri }.plus(updatedMedia)
                .toSet()

        saveAndCreateEventIfNotDraftAndApproved(
            seriesToUpdate
                .copy(
                    seriesData = seriesToUpdate.seriesData.copy(media = mergedMedia),
                    updated = LocalDateTime.now(),
                    updatedByUser = authentication.name
                ),
            true,
        )
    }

    private suspend fun getSeriesValidate(seriesUUID: UUID, authentication: Authentication): SeriesRegistration {
        val seriesToUpdate = seriesRegistrationRepository.findById(seriesUUID)
            ?: throw BadRequestException("Series $seriesUUID not found", ErrorType.NOT_FOUND)

        if (authentication.isSupplier() && seriesToUpdate.supplierId != authentication.supplierId()) {
            throw BadRequestException(
                "SupplierId in request does not match authenticated supplierId",
                ErrorType.UNAUTHORIZED
            )
        }

        if (authentication.isHms() && seriesToUpdate.mainProduct) {
            throw BadRequestException(
                "HMS user can not update main product",
                ErrorType.UNAUTHORIZED
            )
        }

        return seriesToUpdate
    }

    private fun createTechDataDraft(isoCode: String, isoVersion: IsoVersion = IsoVersion.v16): List<TechData> =
        isoVersion.labels(techLabelService, isoCode, isoCode).map {
            TechData(key = it.label, value = "", unit = it.unit ?: "")
        }

    private fun createTechDataDraftWithCopy(oldTechData: List<TechData>, isoCode: String, isoVersion: IsoVersion = IsoVersion.v16): List<TechData> {
        val draftLabels = isoVersion.labels(techLabelService, isoCode, isoCode)
        return draftLabels.map { label ->
            val existing = oldTechData.find { it.key == label.label }
            TechData(
                key = label.label,
                value = existing?.value ?: "",
                unit = label.unit ?: existing?.unit ?: ""
            )
        }
    }

    suspend fun ungroupSeries(seriesToUngroup: SeriesRegistration) {
        var count = 0
        productRegistrationService.findAllBySeriesUuid(seriesToUngroup.id).forEach { product ->
            LOG.info("Ungrouping product {} from series {}", product.id, seriesToUngroup.id)
            if (count == 0) {
                // First product keeps the series, but use article name as title
                saveAndCreateEventIfNotDraftAndApproved(
                    seriesToUngroup.copy(
                        title = product.articleName,
                        updated = LocalDateTime.now(),
                    ),
                    isUpdate = true
                )
                productRegistrationService.saveAndCreateEventIfNotDraftAndApproved(
                    product.copy(
                        updated = LocalDateTime.now(),
                    ), true
                )
            }
            if (count > 0) {
                val series = saveAndCreateEventIfNotDraftAndApproved(
                    SeriesRegistration(
                        id = UUID.randomUUID(),
                        supplierId = seriesToUngroup.supplierId,
                        isoCategory = seriesToUngroup.isoCategory,
                        title = product.articleName,
                        text = seriesToUngroup.text,
                        identifier = UUID.randomUUID().toString(),
                        draftStatus = seriesToUngroup.draftStatus,
                        adminStatus = seriesToUngroup.adminStatus,
                        status = seriesToUngroup.status,
                        createdBy = REGISTER,
                        updatedBy = REGISTER,
                        createdByUser = seriesToUngroup.createdByUser,
                        updatedByUser = seriesToUngroup.updatedByUser,
                        created = LocalDateTime.now(),
                        updated = LocalDateTime.now(),
                        seriesData = seriesToUngroup.seriesData,
                        mainProduct = seriesToUngroup.mainProduct
                    ),
                    isUpdate = false
                )
                LOG.info("Created new series {} for product {}", series.id, product.id)
                productRegistrationService.saveAndCreateEventIfNotDraftAndApproved(
                    product.copy(
                        seriesUUID = series.id,
                        updated = LocalDateTime.now(),
                    ), true
                )
            }
            count++
        }
    }

    @Transactional
    open suspend fun markSeriesForDeletion() {
        val seriesToDelete = seriesRegistrationRepository.findSeriesThatDoesNotHaveProducts().filter { it.status != SeriesStatus.DELETED }
        seriesToDelete.forEach {
            if (it.updated.isBefore(LocalDateTime.now().minusDays(30))) {
                LOG.debug("Mark series {} for deletion, does not have products and is older than 30 days", it.id)
                saveAndCreateEventIfNotDraftAndApproved(it.copy(status = SeriesStatus.DELETED), isUpdate = true)
            }
        }
    }

}

data class MediaSort(val uri: String, val priority: Int)
data class NewVideo(val uri: String, val title: String)
data class DeleteDocumentUrl(val uri: String)
data class FileTitleDto(val uri: String, val newFileTitle: String)
data class NewDocumentUrl(val uri: String, val title: String)
