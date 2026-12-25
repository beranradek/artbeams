package org.xbery.artbeams.common.persistence

import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.jooq.impl.DataSourceConnectionProvider
import org.jooq.impl.DefaultDSLContext
import org.springframework.aop.framework.ProxyFactory
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy
import org.springframework.transaction.TransactionManager
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource
import org.springframework.transaction.interceptor.TransactionInterceptor
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.postgresql.PostgreSQLContainer
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** Throwaway PostgreSQL in Docker with the schema of create_tables.sql. */
class TestDatabase : AutoCloseable {
    private val postgres = PostgreSQLContainer("postgres:17").apply { start() }
    private val dataSource = DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password)

    val dsl: DSLContext = DefaultDSLContext(DataSourceConnectionProvider(TransactionAwareDataSourceProxy(dataSource)), SQLDialect.POSTGRES)
    private val transactionManager: TransactionManager = DataSourceTransactionManager(dataSource)
    val transactions = TransactionTemplate(transactionManager as DataSourceTransactionManager)

    init {
        runScript("src/main/resources/sql/create_tables.sql")
    }

    fun runScript(path: String) {
        dataSource.connection.use { it.createStatement().execute(File(path).readText()) }
    }

    /** Applies @Transactional annotations as the application does. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> transactional(target: T): T = ProxyFactory(target)
        .apply {
            isProxyTargetClass = true
            addAdvice(TransactionInterceptor(transactionManager, AnnotationTransactionAttributeSource()))
        }.proxy as T

    override fun close() = postgres.stop()
}

class MutableClock(
    var now: Instant
) : Clock() {
    override fun instant(): Instant = now

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this
}
