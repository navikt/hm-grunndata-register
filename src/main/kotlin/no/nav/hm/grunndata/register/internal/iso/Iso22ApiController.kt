package no.nav.hm.grunndata.register.internal.iso

import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.openapi.visitor.security.SecurityRule
import io.micronaut.security.annotation.Secured
import io.swagger.v3.oas.annotations.Hidden
import io.swagger.v3.oas.annotations.tags.Tag
import no.nav.hm.grunndata.rapid.dto.IsoCategory22DTO
import no.nav.hm.grunndata.register.iso.v22.Iso22Service

@Hidden
@Secured(SecurityRule.IS_ANONYMOUS)
@Controller("/internal/v22/isocategories")
class Iso22ApiController(private val iso22Service: Iso22Service) {

    @Get("/")
    suspend fun getAllCategories(): List<IsoCategory22DTO> = iso22Service.retrieveAll()

    @Get("/{isocode}")
    suspend fun getCategoryByIsocode(isocode: String): IsoCategory22DTO? = iso22Service.lookUpCode(isocode)

}