package no.nav.hm.grunndata.register.servicejob

import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.jpa.kotlin.CoroutineJpaSpecificationExecutor
import io.micronaut.data.repository.kotlin.CoroutineCrudRepository
import java.util.UUID

@JdbcRepository(dialect = Dialect.POSTGRES)
interface ServiceJobRepository : CoroutineCrudRepository<ServiceJob, UUID>,
    CoroutineJpaSpecificationExecutor<ServiceJob> {

    suspend fun findBySupplierIdAndHmsArtNr(supplierId: UUID, hmsArtNr: String): ServiceJob?
    suspend fun findBySupplierId(supplierId: UUID): List<ServiceJob>
}