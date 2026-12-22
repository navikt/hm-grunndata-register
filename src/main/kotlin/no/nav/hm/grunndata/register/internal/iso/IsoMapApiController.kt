package no.nav.hm.grunndata.register.internal.iso

import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.openapi.visitor.security.SecurityRule
import io.micronaut.security.annotation.Secured
import io.swagger.v3.oas.annotations.Hidden
import io.swagger.v3.oas.annotations.tags.Tag
import no.nav.hm.grunndata.register.iso.v22.IsoMapDTO
import no.nav.hm.grunndata.register.iso.v22.IsoMapService
@Hidden
@Secured(SecurityRule.IS_ANONYMOUS)
@Controller("/internal/v22/isomap")
class IsoMapApiController(private val isoMapService: IsoMapService) {

    @Get("/")
    fun getAllMappings(): List<IsoMapDTO> = isoMapService.retrieveAll()

}