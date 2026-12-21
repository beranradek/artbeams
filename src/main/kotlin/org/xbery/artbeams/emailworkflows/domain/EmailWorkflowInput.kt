package org.xbery.artbeams.emailworkflows.domain

/** Workflow data submitted by an administrator, validated by the workflow service. */
data class EmailWorkflowInput(
    val productId: String,
    val name: String,
    val active: Boolean,
    val trigger: String,
    val timeZone: String,
    val steps: List<EmailWorkflowStepInput>
)

data class EmailWorkflowStepInput(
    val templateId: String,
    val delayDays: Int,
    /** Local time "HH:mm"; blank for a relative delay. */
    val sendTime: String,
    val delayMinutes: Int
)
