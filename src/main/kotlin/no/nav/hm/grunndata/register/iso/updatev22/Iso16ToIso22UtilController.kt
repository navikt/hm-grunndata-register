package no.nav.hm.grunndata.register.iso.updatev22

import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Put
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import io.swagger.v3.oas.annotations.Hidden
import kotlinx.coroutines.flow.toList
import no.nav.hm.grunndata.register.error.BadRequestException
import no.nav.hm.grunndata.register.iso.IsoCategoryRegistrationRepository
import no.nav.hm.grunndata.register.iso.v22.Iso22
import no.nav.hm.grunndata.register.iso.v22.Iso22Repository
import no.nav.hm.grunndata.register.iso.v22.IsoMap
import no.nav.hm.grunndata.register.iso.v22.IsoMapEnum
import no.nav.hm.grunndata.register.iso.v22.IsoMapRepository
import no.nav.hm.grunndata.register.iso.v22.IsoType
import no.nav.hm.grunndata.register.iso.v22.getLevelFromIsoCode
import no.nav.hm.grunndata.register.iso.v22.isOebsCategory
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.ObjectMapper

@Hidden
@Secured(SecurityRule.IS_ANONYMOUS)
@Controller(Iso16ToIso22UtilController.INTERNAL_ISO22_UTIL)
class Iso16ToIso22UtilController(
    private val iso16ToIso22Util: Iso16ToIso22Util,
    private val objectMapper: ObjectMapper,
    private val iso22Repository: Iso22Repository,
    private val isoMapRepository: IsoMapRepository,
    private val isoCategoryRepository: IsoCategoryRegistrationRepository
    ,
) {

    @Post("/upload")
    suspend fun uploadList(@Body isos: List<Iso22>) {
        LOG.info("Got ${isos.size} isos to upload")
        // All standard ISO only have 3 levels and should never have '9' on the third level.
        isos.forEach { iso22 ->
            if (iso22.isoCode.length == 6 && iso22.isoCode[4] == '9') {
                throw BadRequestException("Iso22 ${iso22.isoCode} has '9' on the third level, which is not allowed for standard ISO categories")
            }
            if (iso22.isoType == IsoType.ISO && iso22.isoCode.length > 6) {
                throw BadRequestException("Iso22 ${iso22.isoCode} is a standard ISO category and should not have more than 3 levels")
            }
        }
        isos.forEach { iso22 ->
            iso22Repository.findByIsoCode(iso22.isoCode)?.let {
                iso22Repository.update(iso22.copy(id = it.id, created = it.created))
            } ?:run {
                iso22Repository.save(iso22)
            }
        }
    }

    @Put("/update-unverified")
    suspend fun updateUnverified() {
        val (verified, unverified) = isoMapRepository.findAll().toList().partition { it.verified }
        LOG.info("Found ${verified.size} verified mappings and ${unverified.size} unverified mappings")

        unverified.forEach { mapping ->
            val code16 = mapping.code16
            val code22 = mapping.code22

            if (code16.isNullOrBlank() || code22.isNullOrBlank()) {
                LOG.warn("Mapping ${code16} -> ${code22} has null or blank code16 or code22, just make it verified")
                isoMapRepository.update(mapping.copy(verified = true))
                return@forEach
            }

            val iso22 = iso22Repository.findByIsoCode(code22)
            if (iso22 != null && getLevelFromIsoCode(code16) == getLevelFromIsoCode(code22)) {
                isoMapRepository.update(mapping.copy(verified = true))
                LOG.info("Mapping ${code16} -> ${code22} verified")
            } else if (
                iso22 == null &&
                isOebsCategory(code16) &&
                code22.length >= 4 &&
                code16.startsWith(code22.take(4)) &&
                mapping.mapEnum.contains(IsoMapEnum.SAME)
            ) {
                val iso16 = isoCategoryRepository.findById(code16)
                if (iso16 == null) {
                    LOG.warn("Mapping ${code16} -> ${code22} remains unverified because iso16 does not exist")
                    return@forEach
                }

                iso22Repository.save(
                    Iso22(
                        isoCode = code22,
                        isoTitle = iso16.isoTitle,
                        isoText = iso16.isoText,
                        isoTranslations = iso16.isoTranslations,
                        searchWords = iso16.searchWords,
                        isoType = IsoType.OEBS,
                    )
                )
                isoMapRepository.update(mapping.copy(verified = true))
                LOG.info("Created iso22 ${code22} based on iso16 ${code16} and verified mapping")
            } else {
                LOG.warn("Mapping ${code16} -> ${code22} remains unverified because code22 does not exist or levels do not match")
            }
        }
    }

    @Get("/verify-mappings")
    suspend fun verifyMappings() {
        val mappings = isoMapRepository.findAll().toList()
        var cUnverified = 0
        var noIso22 = 0
        var notLevelMatched = 0
        mappings.forEach { mapping ->

            if (!mapping.verified) {
                LOG.warn("Mapping ${mapping.code16} -> ${mapping.code22} is unverified")
               cUnverified++
            }
            else if (!mapping.code22.isNullOrBlank()) {
                if (getLevelFromIsoCode(mapping.code16!!) != getLevelFromIsoCode(mapping.code22)) {
                    LOG.warn("Mapping ${mapping.code16} -> ${mapping.code22} is verified but levels do not match")
                    notLevelMatched++
                }
                val iso22 = iso22Repository.findByIsoCode(mapping.code22)
                if (iso22 == null) {
                    LOG.error("iso22 ${mapping.code22} does not exist, for mapping ${mapping.code16} -> ${mapping.code22}")
                    val iso22uplevel = iso22Repository.findByIsoCode(mapping.code22.substring(0, 4))
                    if (iso22uplevel == null) {
                       LOG.error("iso22 ${mapping.code22.substring(0, 4)} does not exist, for mapping ${mapping.code16} -> ${mapping.code22}")
                    }
                    noIso22++
                }
            }
        }
        LOG.info("Found ${cUnverified} unverified mappings and ${noIso22} mappings with missing iso22 and ${notLevelMatched} mappings with not level matched")
    }

    @Put("/update-mapping")
    suspend fun updateMapping() {
        var count = 0
        checkNotNull(
            javaClass.getResourceAsStream("/iso/16To22-isos.json")
        ) {
            "Missing resource: /iso/16To22-isos.json"
        }.use { stream ->
            val mappings = objectMapper.readValue(
                stream,
                object : TypeReference<List<IsoMap>>() {},
            )
            mappings.forEach { mapping ->
                val existing = isoMapRepository.findByCode16AndCode22(mapping.code16!!, mapping.code22!!)
                if (existing != null) {
                    isoMapRepository.update(
                        existing.copy(
                            code22 = mapping.code22,
                            mapEnum = mapping.mapEnum,
                            verified = mapping.verified,
                            level22 = mapping.level22,
                        )
                    )
                } else {
                    isoMapRepository.save(mapping)
                }
            }
            LOG.info("Updated ${mappings.size} iso16 to iso22 mappings")
        }
    }


    // this will create iso22 categories based on the verified mapping, if the iso22 category does not exist, it will be created.
    @Post("/rebuild-iso22-tree")
    suspend fun rebuildIso22Tree() {
        iso16ToIso22Util.rebuildIso22TreeBasedOnVerifiedMapping()
    }

    companion object {
        const val INTERNAL_ISO22_UTIL = "/internal/iso22-util"
        private val LOG: Logger = LoggerFactory.getLogger(Iso16ToIso22UtilController::class.java)
    }
}