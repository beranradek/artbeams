package org.xbery.artbeams.users.admin

import net.formio.validation.InterpolatedMessage
import net.formio.validation.ValidationContext
import net.formio.validation.validators.AbstractValidator
import org.xbery.artbeams.common.form.validation.ChainedEmailValidator

/**
 * A login in the administration does not have to be an e-mail address, but it must fit into the database.
 * @author Radek Beran
 */
class LoginLengthValidator : AbstractValidator<String>() {
    override fun <U : String> validate(ctx: ValidationContext<U>): List<InterpolatedMessage> {
        val login: String? = ctx.validatedValue
        return if (login != null && login.length > ChainedEmailValidator.MAX_LENGTH) {
            listOf(error(ctx.elementName, "{constraints.Email.message}"))
        } else {
            emptyList()
        }
    }
}
