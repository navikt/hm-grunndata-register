package no.nav.hm.grunndata.register.iso.v22

import io.kotest.matchers.shouldBe
import io.micronaut.http.HttpStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import no.nav.hm.grunndata.register.error.BadRequestException
import no.nav.hm.grunndata.register.error.ErrorType
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.UUID

class IsoMapDeletionTest {
    private val repository = mockk<IsoMapRepository>()
    private val controller = IsoMapAdminController(repository)
    private val id = UUID.randomUUID()

    @Test
    fun `deletes unverified mapping`() = runBlocking {
        coEvery { repository.deleteUnverifiedById(id) } returns 1
        controller.deleteIsoMap(id).status shouldBe HttpStatus.NO_CONTENT
        coVerify(exactly = 0) { repository.existsById(any()) }
        verifyNoUnconditionalDelete()
    }

    @Test
    fun `verified mapping gives conflict`() = runBlocking {
        coEvery { repository.deleteUnverifiedById(id) } returns 0
        coEvery { repository.existsById(id) } returns true
        assertThrows<BadRequestException> { controller.deleteIsoMap(id) }.type shouldBe ErrorType.CONFLICT
        verifyNoUnconditionalDelete()
    }

    @Test
    fun `missing mapping gives not found`() = runBlocking {
        coEvery { repository.deleteUnverifiedById(id) } returns 0
        coEvery { repository.existsById(id) } returns false
        assertThrows<BadRequestException> { controller.deleteIsoMap(id) }.type shouldBe ErrorType.NOT_FOUND
        verifyNoUnconditionalDelete()
    }

    private fun verifyNoUnconditionalDelete() {
        coVerify(exactly = 0) { repository.deleteById(any()) }
        coVerify(exactly = 0) { repository.delete(any()) }
    }
}
