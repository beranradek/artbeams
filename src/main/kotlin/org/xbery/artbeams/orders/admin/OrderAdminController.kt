package org.xbery.artbeams.orders.admin

import net.formio.FormData
import net.formio.FormMapping
import net.formio.servlet.ServletRequestParams
import net.formio.validation.ValidationResult
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.*
import org.springframework.web.servlet.ModelAndView
import org.xbery.artbeams.common.controller.BaseController
import org.xbery.artbeams.common.controller.ControllerComponents
import org.xbery.artbeams.common.overview.Pagination
import org.xbery.artbeams.orders.admin.service.OrderCreatingAdminService
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.service.OrderService
import org.xbery.artbeams.payments.admin.PaymentAdminController
import org.xbery.artbeams.payments.service.PaymentService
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
    private val paymentService: PaymentService,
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
            "openRefundRequestCount" to refundRequestService.countOpenRequests()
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
        if (state == OrderState.CANCELLED) {
            // Pending gateway payments of a cancelled order must not be paid any more (best effort).
            paymentService.cancelPendingPayments(id, common.getLoggedUser(request)?.id ?: id)
        }
        redirect("/admin/orders")
    }

    @GetMapping("/{id}")
    fun detail(@PathVariable("id") id: String, request: HttpServletRequest): Any {
        val order = orderService.findOrder(id)
        val model = createModel(
            request,
            "order" to order,
            "orderStates" to OrderState.entries.filter { it != OrderState.REFUNDED }.map { it.name },
            "payments" to paymentService.findPaymentsOfOrder(id),
            "paymentMessage" to request.getParameter(PaymentAdminController.PARAM_MESSAGE)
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

    @DeleteMapping("/{id}")
    fun delete(@PathVariable("id") id: String, request: HttpServletRequest): Any {
        orderService.deleteOrder(id)
        return redirect("/admin/orders")
    }
}
