package no.nav.hm.grunndata.register.agreement

import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Value
import io.micronaut.context.env.Environment
import io.micronaut.data.model.Page
import io.micronaut.http.HttpResponse
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.*
import io.micronaut.http.client.annotation.Client
import io.micronaut.runtime.Micronaut
import no.nav.hm.grunndata.rapid.dto.DraftStatus
import no.nav.hm.grunndata.rapid.dto.AgreementStatus
import no.nav.hm.grunndata.register.CONTEXT_PATH
import no.nav.hm.grunndata.register.agreement.AgreementRegistrationApiController.Companion.API_V1_AGREEMENT_REGISTRATIONS
import no.nav.hm.grunndata.register.agreement.AgreementRegistrationAdminApiController.Companion.API_V1_ADMIN_AGREEMENT_REGISTRATIONS
import java.util.*

@Client(id = "$CONTEXT_PATH/$API_V1_ADMIN_AGREEMENT_REGISTRATIONS" )
interface AgreementRegistrationAdminApiClient {

    @Get(uri = "/", consumes = [MediaType.APPLICATION_JSON])
    fun findAgreements(@CookieValue("JWT") jwt: String,
                       @QueryValue draftStatus: DraftStatus? = null,
                       @QueryValue reference: String?=null,
                       @QueryValue createdByUser: String? = null,
                       @QueryValue updatedByUser: String? = null,
                       @QueryValue title: String? = null,
                       @QueryValue agreementStatus: AgreementStatus? = null,
                       @QueryValue excludedAgreementStatus: AgreementStatus? = null,
                       @QueryValue filter: String? = null,
                       @QueryValue("size") size: Int? = null,
                       @QueryValue("page") page: Int?=null,
                       @QueryValue("sort") sort: List<String>? = null): Page<AgreementAdminBasicInformationDto>

    @Get(uri = "/", consumes = [MediaType.APPLICATION_JSON])
    fun findAgreementsJson(
        @CookieValue("JWT") jwt: String,
        @QueryValue reference: String? = null,
        @QueryValue agreementStatus: AgreementStatus? = null,
        @QueryValue excludedAgreementStatus: AgreementStatus? = null,
        @QueryValue filter: String? = null,
        @QueryValue("size") size: Int? = null,
        @QueryValue("page") page: Int? = null,
        @QueryValue("sort") sort: List<String>? = null,
    ): String

    @Get(uri = "/{id}", consumes = [MediaType.APPLICATION_JSON])
    fun getAgreementById(@CookieValue("JWT") jwt: String, id: UUID): HttpResponse<AgreementRegistrationDTO>

    @Put(uri= "/{id}", processes = [MediaType.APPLICATION_JSON])
    fun updateAgreement(@CookieValue("JWT") jwt: String, id: UUID,
                        @Body agreementRegistrationDTO: AgreementRegistrationDTO):HttpResponse<AgreementRegistrationDTO>

    @Post(uri= "/", processes = [MediaType.APPLICATION_JSON])
    fun createAgreement(@CookieValue("JWT") jwt: String,
                        @Body agreementRegistrationDTO: AgreementRegistrationDTO):HttpResponse<AgreementRegistrationDTO>

}

@Client(id = "$CONTEXT_PATH/$API_V1_AGREEMENT_REGISTRATIONS")
interface AgreementRegistrationApiClient {

    @Get(uri = "/", consumes = [MediaType.APPLICATION_JSON])
    fun findAgreements(
        @CookieValue("JWT") jwt: String,
        @QueryValue reference: String? = null,
    ): Page<AgreementBasicInformationDto>

    @Get(uri = "/", consumes = [MediaType.APPLICATION_JSON])
    fun findAgreementsJson(
        @CookieValue("JWT") jwt: String,
        @QueryValue reference: String? = null,
    ): String
}
