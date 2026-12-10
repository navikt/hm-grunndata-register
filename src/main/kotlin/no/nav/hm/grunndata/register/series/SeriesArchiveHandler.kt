package no.nav.hm.grunndata.register.series

import io.micronaut.context.annotation.Context
import io.micronaut.core.annotation.Order
import no.nav.hm.grunndata.rapid.dto.SeriesStatus
import no.nav.hm.grunndata.register.archive.Archive
import no.nav.hm.grunndata.register.archive.ArchiveHandler
import no.nav.hm.grunndata.register.archive.ArchiveType
import org.slf4j.LoggerFactory
import tools.jackson.databind.ObjectMapper
import java.time.LocalDateTime

@Context
@Order(3)
class SeriesArchiveHandler(
    private val objectMapper: ObjectMapper,
    private val seriesRegistrationRepository: SeriesRegistrationRepository,
) : ArchiveHandler {

    override fun getArchiveType(): ArchiveType = ArchiveType.SERIES

    override suspend fun archive(): List<Archive> {
        val toBeDeleted = seriesRegistrationRepository.findByStatus(SeriesStatus.DELETED)
        LOG.debug("{} series to be archived with status DELETED", toBeDeleted.size)

        return toBeDeleted.map { series ->
            val archive = Archive(
                oid = series.id,
                type = getArchiveType(),
                keywords = "${series.isoCategory}, ${series.title}",
                payload = objectMapper.writeValueAsString(series),
                archivedByUser = series.updatedByUser,
            )
            seriesRegistrationRepository.deleteById(series.id)
            archive
        }
    }

    override suspend fun unArchive(unarchive: Archive) {
        val series = objectMapper.readValue(
            unarchive.payload,
            SeriesRegistration::class.java,
        )
        val existing = seriesRegistrationRepository.findById(series.id)
        if (existing != null) {
            LOG.info(
                "Found existing SeriesRegistration with id: {}, skipping it",
                existing.id,
            )
        } else {
            seriesRegistrationRepository.save(
                series.copy(status = SeriesStatus.INACTIVE, updated = LocalDateTime.now()),
            )
        }
    }

    companion object {
        private val LOG = LoggerFactory.getLogger(SeriesArchiveHandler::class.java)
    }
}