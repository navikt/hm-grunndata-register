package no.nav.hm.grunndata.register.series

import io.micronaut.context.annotation.Requires
import io.micronaut.scheduling.annotation.Scheduled
import io.micronaut.transaction.annotation.Transactional
import jakarta.inject.Singleton
import kotlinx.coroutines.runBlocking
import no.nav.hm.grunndata.rapid.dto.SeriesStatus
import no.nav.hm.micronaut.leaderelection.LeaderOnly
import java.time.LocalDateTime


@Singleton
@Requires(property = "schedulers.enabled", value = "true")
open class DeleteSeriesThatDoesHaveProductScheduler(private val seriesRegistrationRepository: SeriesRegistrationRepository) {

    @LeaderOnly
    @Scheduled(cron = "0 05 0 * * *")
    @Transactional
    open fun deleteSeriesThatDoesHaveProduct() = runBlocking {
        val seriesToDelete = seriesRegistrationRepository.findSeriesThatDoesNotHaveProducts().filter { it.status != SeriesStatus.DELETED }
        LOG.info("Deleting ${seriesToDelete.size} series that do not have products")
        seriesToDelete.forEach {
            if (it.updated.isBefore(LocalDateTime.now().minusDays(30))) {
                LOG.info("Deleting series ${it.id} that does not have products and is older than 30 days")
                seriesRegistrationRepository.update(it.copy(status = SeriesStatus.DELETED))
            }
        }
    }


    companion object {
        private val LOG = org.slf4j.LoggerFactory.getLogger(DeleteSeriesThatDoesHaveProductScheduler::class.java)
    }
}