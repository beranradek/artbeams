package org.xbery.artbeams.common.persistence.jooq

import org.jooq.Field
import org.jooq.Name
import org.jooq.impl.DSL
import org.jooq.impl.SQLDataType
import org.xbery.artbeams.common.persistence.jooq.converter.InstantConverter
import java.time.Instant

/**
 * Creates a plain SQL field for a `timestamp` column mapped to [Instant].
 * Reason: `DSL.field(name, Instant::class.java)` does not convert values read from the database
 * (the driver returns java.sql.Timestamp, which then fails with ClassCastException); the converter used
 * by generated JOOQ classes must be applied explicitly.
 */
fun instantField(name: Name): Field<Instant> = DSL.field(name, SQLDataType.LOCALDATETIME.asConvertedDataType(InstantConverter()))
