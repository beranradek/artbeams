package org.xbery.artbeams.orders.admin

import net.formio.FormData
import net.formio.FormMapping
import net.formio.servlet.ServletRequestParams
import net.formio.validation.ValidationResult
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.*
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.mvc.support.RedirectAttributes
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.orders.admin.service.OrderCreatingAdminService
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import org.xbery.artbeams.postpayment.service.PostPaymentTaskHandler
import org.xbery.artbeams.postpayment.service.PostPaymentTaskService
import org.xbery.artbeams.refunds.service.RefundRequestService
import jakarta.servlet.http.HttpServletRequest

/**
 * Order administration routes.
 * @author Radek Beran
 */
@Controller
@RequestMapping("/admin/orders")
class OrderAdminController(
    private val orderService: OrderService,
    private val orderCreatingAdminService: OrderCreatingAdminService,
    private val refundRequestService: RefundRequestService,
    private val postPaymentTaskService: PostPaymentTaskService,
    private val common: ControllerComponents
) : BaseController(common) {
    private val tplBasePath: String = "admin/orders"
    private val createFormDef: FormMapping<CreateOrderData> = CreateOrderForm.definition

    @GetMapping
    fun list(
        @RequestParam("offset", defaultValue = "0") offset: Int,
        @RequestParam("limit", defaultValue = "20") limit: Int,
        @RequestParam("search", required = false) searchTerm: String?,
        @RequestParam("state", required = false) stateFilter: String?,
        request: HttpServletRequest
    ): Any {
        val pagination = Pagination(offset, limit)
        val resultPage = if (searchTerm.isNullOrBlank() && stateFilter.isNullOrBlank()) {
            orderService.findOrders(pagination)
        } else {
            orderService.searchOrders(searchTerm, stateFilter, pagination)
        }
        val model = createModel(
            request,
            "resultPage" to resultPage,
            "orderStates" to OrderState.entries.filter { it != OrderState.REFUNDED }.map { it.name },
            "searchTerm" to (searchTerm ?: ""),
            "stateFilter" to (stateFilter ?: ""),
            "openRefundRequestCount" to refundRequestService.countOpenRequests(),
            "failedOrders" to postPaymentTaskService.findOrdersWithFailedStep(),
            "accessEmails" to findAccessEmails(resultPage.records.map { it.id }),
            "maxAttempts" to PostPaymentTaskHandler.RETRY_POLICY.maxAttempts
        )
        return ModelAndView("$tplBasePath/orderList", model)
    }

    @GetMapping("/create")
    fun createForm(request: HttpServletRequest): Any = renderCreateForm(
        request,
        orderCreatingAdminService.prepareNewOrderData(),
        ValidationResult.empty
    )

    @PostMapping("/create")
    fun create(request: HttpServletRequest): Any {
        val params = ServletRequestParams(request)
        val formData = createFormDef.bind(params)
        return if (!formData.isValid) {
            logger.warn("Form with validation errors: " + formData.validationResult)
            renderCreateForm(request, formData.data, formData.validationResult)
        } else {
            val createData: CreateOrderData = formData.data
            val (success, errorMessage) = orderCreatingAdminService.createOrder(createData)

            if (success) {
                redirect("/admin/orders")
            } else {
                renderCreateForm(request, createData, ValidationResult.empty, errorMessage)
            }
        }
    }

    private fun renderCreateForm(
        request: HttpServletRequest,
        data: CreateOrderData,
        validationResult: ValidationResult,
        errorMessage: String? = null
    ): Any {
        val createForm = createFormDef.fill(FormData(data, validationResult))
        val users = orderCreatingAdminService.findAllUsers()
        val products = orderCreatingAdminService.findAllProducts()
        val model = createModel(
            request,
            "createForm" to createForm,
            "users" to users,
            "products" to products,
            "errorMessage" to errorMessage
        )
        return ModelAndView("$tplBasePath/orderCreate", model)
    }

    @PostMapping("/{id}/state")
    fun changeState(
        @PathVariable("id") id: String,
        @RequestParam("state") state: OrderState,
        request: HttpServletRequest
    ): Any = tryOrErrorResponse(request) {
        require(state != OrderState.REFUNDED) { "Confirm the order refund through the refund request." }
        orderService.updateOrderState(id, state)
        redirect("/admin/orders")
    }

    @GetMapping("/{id}")
    fun detail(@PathVariable("id") id: String, request: HttpServletRequest): Any {
        val order = orderService.findOrder(id)
        val model = createModel(
            request,
            "order" to order,
            "orderStates" to OrderState.entries.filter { it != OrderState.REFUNDED }.map { it.name },
            "postPaymentTasks" to postPaymentTaskService.findByOrderId(id),
            "maxAttempts" to PostPaymentTaskHandler.RETRY_POLICY.maxAttempts
        )
        return ModelAndView("$tplBasePath/orderDetail", model)
    }

    @PostMapping("/{id}/notes")
    fun updateNotes(
        @PathVariable("id") id: String,
        @RequestParam("notes") notes: String,
        request: HttpServletRequest
    ): Any {
        orderService.updateOrderNotes(id, notes)
        return redirect("/admin/orders/$id")
    }

    /** Sends the access e-mail (password setup or member section login) of a paid order again. */
    @PostMapping("/{id}/access-email")
    fun resendAccessEmail(
        @PathVariable("id") id: String,
        request: HttpServletRequest,
        redirectAttributes: RedirectAttributes
    ): Any = tryOrErrorResponse(request) {
        val admin = common.getLoggedUser(request) ?: return@tryOrErrorResponse unauthorized(request)
        val message = if (postPaymentTaskService.resendAccessEmail(id, admin.id)) {
            "The access e-mail is being sent. Reload the page in a while to see the result."
        } else {
            "The access e-mail is being sent now or was sent less than a minute ago, so it was not sent again."
        }
        redirectAttributes.addFlashAttribute("infoMessage", message)
        redirect("/admin/orders/$id")
    }

    /** Repeats the other failed steps that follow the payment. */
    @PostMapping("/{id}/failed-steps")
    fun repeatFailedSteps(
        @PathVariable("id") id: String,
        request: HttpServletRequest,
        redirectAttributes: RedirectAttributes
    ): Any = tryOrErrorResponse(request) {
        val admin = common.getLoggedUser(request) ?: return@tryOrErrorResponse unauthorized(request)
        val count = postPaymentTaskService.repeatFailedSteps(id, admin.id)
        redirectAttributes.addFlashAttribute("infoMessage", "Repeated steps: $count. Reload the page in a while to see the result.")
        redirect("/admin/orders/$id")
    }

    private fun findAccessEmails(orderIds: List<String>): Map<String, PostPaymentTask> = postPaymentTaskService
        .findByOrderIds(orderIds)
        .mapNotNull { (orderId, tasks) -> tasks.find { it.type == PostPaymentTaskType.ACCESS_EMAIL }?.let { orderId to it } }
        .toMap()

    @DeleteMapping("/{id}")
    fun delete(@PathVariable("id") id: String, request: HttpServletRequest): Any {
        orderService.deleteOrder(id)
        return redirect("/admin/orders")
    }
}
