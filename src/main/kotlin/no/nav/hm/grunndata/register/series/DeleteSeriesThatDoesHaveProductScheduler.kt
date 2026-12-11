package no.nav.hm.grunndata.register.series

import io.micronaut.context.annotation.Requires
import io.micronaut.scheduling.annotation.Scheduled
import io.micronaut.transaction.annotation.Transactional
import jakarta.inject.Singleton
import kotlinx.coroutines.runBlocking
import no.nav.hm.micronaut.leaderelection.LeaderOnly


@Singleton
@Requires(property = "schedulers.enabled", value = "true")
open class DeleteSeriesThatDoesHaveProductScheduler(private val seriesRegistrationService: SeriesRegistrationService) {

    @LeaderOnly
    @Scheduled(cron = "0 */5 * * * *")
    @Transactional
    open fun deleteSeriesThatDoesNotHaveProduct() = runBlocking {
        LOG.info("Running DeleteSeriesThatDoesHaveProductScheduler")
        seriesRegistrationService.markSeriesForDeletion()
    }


    companion object {
        private val LOG = org.slf4j.LoggerFactory.getLogger(DeleteSeriesThatDoesHaveProductScheduler::class.java)
    }
}