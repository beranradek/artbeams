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
import java.sql.Connection
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

/**
 * One PostgreSQL in Docker for all tests of the run. It starts with the first database, Testcontainers removes it after the end of the run.
 * Reason: a start of a container takes longer than most of the tests.
 */
object TestPostgres {
    val container: PostgreSQLContainer by lazy { PostgreSQLContainer("postgres:17").apply { start() } }

    fun jdbcUrl(database: String) = "jdbc:postgresql://${container.host}:${container.firstMappedPort}/$database"

    fun <T> connect(database: String = container.databaseName, block: (Connection) -> T): T =
        DriverManager.getConnection(jdbcUrl(database), container.username, container.password).use(block)

    fun execute(sql: String, database: String = container.databaseName) {
        connect(database) { connection -> connection.createStatement().use { it.execute(sql) } }
    }
}

/** Empty throwaway database with the schema of create_tables.sql, each instance has its own. */
class TestDatabase : AutoCloseable {
    private val name = "test_${COUNTER.incrementAndGet()}"
    private val postgres = TestPostgres.container
    val dataSource: DataSource = DriverManagerDataSource(TestPostgres.jdbcUrl(name), postgres.username, postgres.password)

    /** URL for a direct connection, with credentials. */
    val connectionUrl: String = "${TestPostgres.jdbcUrl(name)}?user=${postgres.username}&password=${postgres.password}"

    val dsl: DSLContext = DefaultDSLContext(DataSourceConnectionProvider(TransactionAwareDataSourceProxy(dataSource)), SQLDialect.POSTGRES)
    private val transactionManager: TransactionManager = DataSourceTransactionManager(dataSource)
    val transactions = TransactionTemplate(transactionManager as DataSourceTransactionManager)

    init {
        TestPostgres.execute("CREATE DATABASE $name")
        TestPostgres.execute(File("src/main/resources/sql/create_tables.sql").readText(), name)
    }

    /** Applies @Transactional annotations as the application does. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> transactional(target: T): T = ProxyFactory(target)
        .apply {
            isProxyTargetClass = true
            addAdvice(TransactionInterceptor(transactionManager, AnnotationTransactionAttributeSource()))
        }.proxy as T

    /** Drops the database also when a connection was not closed. */
    override fun close() = TestPostgres.execute("DROP DATABASE $name WITH (FORCE)")

    private companion object {
        val COUNTER = AtomicInteger()
    }
}

class MutableClock(
    var now: Instant
) : Clock() {
    override fun instant(): Instant = now

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this
}
