package org.xbery.artbeams.salespages.controller

import net.formio.Field
import net.formio.FormData
import net.formio.FormMapping
import net.formio.Forms
import net.formio.validation.ValidationResult
import net.formio.validation.validators.RequiredValidator
import org.xbery.artbeams.common.form.FormUtils
import org.xbery.artbeams.common.form.validation.ChainedEmailValidator

data class ReleaseNotificationFormData(
    val email: String
)

/**
 * Form for visitors who want a message when the product is released.
 * @author Radek Beran
 */
object ReleaseNotificationForm {
    const val MODEL_NAME = "releaseNotificationForm"

    val definition: FormMapping<ReleaseNotificationFormData> =
        Forms
            .basic(ReleaseNotificationFormData::class.java, "releaseNotification")
            .field(
                Forms
                    .field<String>("email", Field.EMAIL)
                    .validator(RequiredValidator())
                    .validator(ChainedEmailValidator.INSTANCE)
                    .build()
            ).build(FormUtils.CZ_CONFIG)

    fun empty(): FormMapping<ReleaseNotificationFormData> = definition.fill(FormData(ReleaseNotificationFormData(""), ValidationResult.empty))
}
