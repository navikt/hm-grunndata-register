package no.nav.hm.grunndata.register.internal.iso

import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.openapi.visitor.security.SecurityRule
import io.micronaut.security.annotation.Secured
import io.swagger.v3.oas.annotations.Hidden
import io.swagger.v3.oas.annotations.tags.Tag
import no.nav.hm.grunndata.rapid.dto.IsoCategoryDTO
import no.nav.hm.grunndata.register.iso.IsoCategoryService

@Hidden
@Secured(SecurityRule.IS_ANONYMOUS)
@Controller("/internal/v1/isocategories")
class IsoCategoryController(private val isoCategoryService: IsoCategoryService) {

    @Get("/")
    fun getAllCategories(): List<IsoCategoryDTO> =isoCategoryService.retrieveAllCategories()

    @Get("/{isocode}")
    fun getCategoryByIsocode(isocode: String): IsoCategoryDTO? = isoCategoryService.lookUpCode(isocode)
}