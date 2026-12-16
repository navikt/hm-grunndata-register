package no.nav.hm.grunndata.register.iso.updatev22

import no.nav.hm.grunndata.register.logging.sanitizeForLog
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Put
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import io.swagger.v3.oas.annotations.Hidden
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.toList
import no.nav.hm.grunndata.register.iso.v22.IsoMapService
import no.nav.hm.grunndata.register.iso.v22.getLevelFromIsoCode
import no.nav.hm.grunndata.register.series.SeriesRegistration
import no.nav.hm.grunndata.register.series.SeriesRegistrationRepository

@Hidden
@Secured(SecurityRule.IS_ANONYMOUS)
@Controller("/internal/iso22-util/series/update")
class SeriesIso22UpdateController(private val seriesRegistrationRepository: SeriesRegistrationRepository,
                                  private val isoMapService: IsoMapService) {

    @Put("/mapIso22full")
    suspend fun mapIso22() {
        val series = seriesRegistrationRepository.findAll()
        mapIsoCode16ToIsoCode22(series.toList())
    }

    @Put("/mapIso22")
    suspend fun mapIso22Blank() {
        val series = seriesRegistrationRepository.findAll().filter { it.isoCategory22.isNullOrBlank() }.toList()
        LOG.info("Found ${series.size} series with blank isoCategory22 to map")
        mapIsoCode16ToIsoCode22(series)
    }

    suspend fun mapIsoCode16ToIsoCode22(series: List<SeriesRegistration>) {
        var cMapped=0
        var foundButNotVerified=0
        var noMapping = 0
        var notSameLevel = 0
        var code16NotMapped : MutableSet<String> = mutableSetOf()
        series.forEach { serie ->
            isoMapService.mapIso16To22(serie.isoCategory)?.let { isoMap ->
                if (isoMap.verified && isoMap.code22 != null && (getLevelFromIsoCode(isoMap.code22) >= 3)) {
                        cMapped++
                        if (getLevelFromIsoCode(serie.isoCategory) == getLevelFromIsoCode(isoMap.code22)) {
                            seriesRegistrationRepository.update(serie.copy(isoCategory22 = isoMap.code22))

                        }
                        else {
                            notSameLevel++
                            LOG.warn("Found mapping for {} to iso22 {} but not same level, skipping update", serie.isoCategory.sanitizeForLog(), isoMap.code22.sanitizeForLog())
                        }
                }
                else {
                    foundButNotVerified++
                    LOG.warn("Found mapping for {} to iso22 {} but not verified, skipping update", serie.isoCategory.sanitizeForLog(), isoMap.code22.sanitizeForLog())
                }
            } ?: run {
                noMapping++
                code16NotMapped.add(serie.isoCategory)
            }
        }
        LOG.info("Mapped $cMapped series, found but not verified $foundButNotVerified series, no mapping for $noMapping series, code16 not mapped: $code16NotMapped, not same level: $notSameLevel")
    }

    companion object {
        private val LOG = org.slf4j.LoggerFactory.getLogger(SeriesIso22UpdateController::class.java)
    }
}