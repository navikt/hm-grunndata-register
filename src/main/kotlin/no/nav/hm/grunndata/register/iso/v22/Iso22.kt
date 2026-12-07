package no.nav.hm.grunndata.register.iso.v22

import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.model.DataType
import no.nav.hm.grunndata.rapid.dto.IsoCategory22DTO
import no.nav.hm.grunndata.rapid.dto.IsoTranslationsDTO
import no.nav.hm.grunndata.register.REGISTER
import no.nav.hm.grunndata.register.iso.IsoTranslations
import java.time.LocalDateTime
import java.util.UUID

@MappedEntity("iso_v22")
data class Iso22 (
    @field:Id
    val id: UUID = UUID.randomUUID(),
    val isoCode: String,
    val isoTitle: String,
    val isoText: String?=null,
    @field:TypeDef(type = DataType.JSON)
    val isoTranslations: IsoTranslations = IsoTranslations(),
    @field:TypeDef(type = DataType.JSON)
    val searchWords: List<String> = emptyList(),
    val isoType: IsoType = IsoType.ISO,
    val createdByUser: String = "system",
    val updatedByUser: String = "system",
    val createdBy: String = REGISTER,
    val updatedBy: String = REGISTER,
    val created: LocalDateTime = LocalDateTime.now(),
    val updated: LocalDateTime = LocalDateTime.now(),
    val isActive: Boolean = true,
)

data class Iso22DTO (
    val id: UUID = UUID.randomUUID(),
    val isoCode: String,
    val isoTitle: String,
    val isoText: String?=null,
    val level: Int = getLevelFromIsoCode(isoCode),
    val isoTranslations: IsoTranslations = IsoTranslations(),
    val searchWords: List<String> = emptyList(),
    val isoType: IsoType = IsoType.ISO,
    val createdByUser: String,
    val updatedByUser: String,
    val createdBy: String = REGISTER,
    val updatedBy: String = REGISTER,
    val created: LocalDateTime = LocalDateTime.now(),
    val updated: LocalDateTime = LocalDateTime.now(),
)

fun Iso22.toRapidDTO(): IsoCategory22DTO = IsoCategory22DTO(
    isoCode = isoCode,
    isoTitle = isoTitle,
    isoText = isoText?:"",
    isoTranslations = IsoTranslationsDTO(titleEn = isoTranslations.titleEn, textEn = isoTranslations.textEn),
    isoLevel = getLevelFromIsoCode(isoCode),
    searchWords = searchWords
)


enum class IsoType {
    ISO,
    NAT,
    OEBS
}

fun getLevelFromIsoCode(isoCode: String): Int {
    return when (isoCode.length) {
        2 -> 1
        4 -> 2
        6 -> 3
        8 -> 4
        else -> 0
    }
}

fun isOebsCategory(isoCode: String): Boolean = getLevelFromIsoCode(isoCode)== 3 && isoCode[4] == '9'
