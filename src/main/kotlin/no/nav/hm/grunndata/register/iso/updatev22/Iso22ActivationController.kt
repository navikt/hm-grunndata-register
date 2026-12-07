package no.nav.hm.grunndata.register.iso.updatev22

import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Put
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import io.swagger.v3.oas.annotations.Hidden
import jakarta.transaction.Transactional
import no.nav.hm.grunndata.register.iso.v22.Iso22Repository
import org.slf4j.LoggerFactory
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.ObjectMapper
import java.time.LocalDateTime

@Secured(SecurityRule.IS_ANONYMOUS)
@Controller("/internal/fix/iso22")
@Hidden
open class Iso22ActivationController(
    private val iso22Repository: Iso22Repository,
    private val objectMapper: ObjectMapper,
) {

    @Put("/activation")
    @Transactional
    open suspend fun updateActivation(): Map<String, Int> {
        val entries = checkNotNull(
            javaClass.getResourceAsStream("/iso/deactivated-isos.json")
        ) {
            "Missing resource: /iso/deactivated-isos.json"
        }.use { stream ->
            objectMapper.readValue(
                stream,
                object : TypeReference<List<IsoActivationEntry>>() {},
            )
        }

        var updated = 0

        for ((iso, isActive) in entries) {
            val category = iso22Repository.findByIsoCode(iso)
            if (category != null && category.isActive != isActive) {
                iso22Repository.update(
                    category.copy(
                        isActive = isActive,
                        updated = LocalDateTime.now(),
                    )
                )
                updated++
            }
        }

        LOG.info("Updated activation status for {} ISO categories", updated)
        return mapOf("updated" to updated)
    }

    data class IsoActivationEntry(
        val iso: String,
        val isActive: Boolean,
    )

    companion object {
        private val LOG =
            LoggerFactory.getLogger(Iso22ActivationController::class.java)
    }
}