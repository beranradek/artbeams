package org.xbery.artbeams.postpayment.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.xbery.artbeams.admin.notification.AdminNotificationService
import org.xbery.artbeams.common.assets.domain.AssetAttributes
import org.xbery.artbeams.emailworkflows.service.EmailWorkflowTriggerService
import org.xbery.artbeams.mailing.api.MailingApi
import org.xbery.artbeams.members.service.MemberSectionMailer
import org.xbery.artbeams.orders.domain.Order
import org.xbery.artbeams.orders.domain.OrderItem
import org.xbery.artbeams.orders.domain.OrderState
import org.xbery.artbeams.orders.repository.OrderItemRepository
import org.xbery.artbeams.postpayment.domain.PermanentTaskFailureException
import org.xbery.artbeams.postpayment.domain.PostPaymentTask
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskStatus
import org.xbery.artbeams.postpayment.domain.PostPaymentTaskType
import org.xbery.artbeams.postpayment.repository.PostPaymentTaskRepository
import org.xbery.artbeams.prices.domain.Price
import org.xbery.artbeams.products.domain.Product
import org.xbery.artbeams.products.service.ProductService
import org.xbery.artbeams.users.domain.CommonRoles
import org.xbery.artbeams.users.domain.Role
import org.xbery.artbeams.users.domain.User
import org.xbery.artbeams.users.password.setup.service.PasswordSetupMailer
import org.xbery.artbeams.users.repository.UserRepository
import java.math.BigDecimal
import java.time.Instant

class PostPaymentTaskExecutorTest :
    StringSpec({
        fun attrs(id: String) = AssetAttributes(id, Instant.EPOCH, "user-1", Instant.EPOCH, "user-1")

        val item = OrderItem(attrs("item-1"), "order-1", "product-1", 1, Price(BigDecimal("490"), "CZK"), null)
        val order = Order(attrs("order-1"), "2512010001", OrderState.PAID, emptyList())
        val newUser = User(attrs("user-1"), "jana@example.com", "random", "Jana", "Nova", null, emptyList())
        val member = newUser.copy(roles = listOf(Role(attrs("role-1"), CommonRoles.MEMBER.roleName)))

        fun task(type: PostPaymentTaskType, subjectId: String = "order-1", status: PostPaymentTaskStatus = PostPaymentTaskStatus.PENDING) =
            PostPaymentTask("task-$type", "order-1", type, subjectId, status, 1, lastError = "Mailgun returned HTTP 401")

        class Fixture(
            user: User? = newUser,
            mailingGroup: String? = "group-1"
        ) {
            val tasks = mockk<PostPaymentTaskRepository>()
            val passwordSetupMailer = mockk<PasswordSetupMailer>(relaxed = true)
            val memberSectionMailer = mockk<MemberSectionMailer>(relaxed = true)
            val workflows = mockk<EmailWorkflowTriggerService>(relaxed = true)
            val mailingApi = mockk<MailingApi>(relaxed = true)
            val notifications = mockk<AdminNotificationService>(relaxed = true)
            val users = mockk<UserRepository>()
            private val product = mockk<Product> {
                every { id } returns "product-1"
                every { mailingGroupId } returns mailingGroup
            }
            val executor = PostPaymentTaskExecutor(
                tasks,
                mockk<OrderItemRepository> { every { findByOrderId("order-1") } returns listOf(item) },
                users,
                mockk<ProductService> { every { findProducts() } returns listOf(product) },
                passwordSetupMailer,
                memberSectionMailer,
                workflows,
                mailingApi,
                notifications
            )

            init {
                every { users.findByIdWithRoles("user-1") } returns user
            }
        }

        "customer without the member role gets the password setup e-mail" {
            val f = Fixture()

            f.executor.execute(task(PostPaymentTaskType.ACCESS_EMAIL), order)

            verify(exactly = 1) { f.passwordSetupMailer.sendPasswordSetupMail("jana@example.com") }
            verify(exactly = 0) { f.memberSectionMailer.sendMemberSectionLoginMail(any()) }
        }

        "member without a password gets the password setup e-mail" {
            val f = Fixture(member.copy(password = ""))

            f.executor.execute(task(PostPaymentTaskType.ACCESS_EMAIL), order)

            verify(exactly = 1) { f.passwordSetupMailer.sendPasswordSetupMail("jana@example.com") }
        }

        "customer who set the password between two attempts gets the member section e-mail" {
            val f = Fixture()
            every { f.passwordSetupMailer.sendPasswordSetupMail(any()) } throws IllegalStateException("mail down")
            shouldThrow<IllegalStateException> { f.executor.execute(task(PostPaymentTaskType.ACCESS_EMAIL), order) }

            every { f.users.findByIdWithRoles("user-1") } returns member
            f.executor.execute(task(PostPaymentTaskType.ACCESS_EMAIL), order)

            verify(exactly = 1) { f.memberSectionMailer.sendMemberSectionLoginMail("jana@example.com") }
            verify(exactly = 1) { f.passwordSetupMailer.sendPasswordSetupMail(any()) }
        }

        "missing customer, deleted account and missing order item are permanent failures" {
            shouldThrow<PermanentTaskFailureException> { Fixture(null).executor.execute(task(PostPaymentTaskType.ACCESS_EMAIL), order) }
            shouldThrow<PermanentTaskFailureException> {
                Fixture(newUser.copy(login = "deleted_user-1")).executor.execute(task(PostPaymentTaskType.ACCESS_EMAIL), order)
            }
            shouldThrow<PermanentTaskFailureException> {
                Fixture().executor.execute(task(PostPaymentTaskType.MAILING_GROUP, "item-2"), order)
            }
        }

        "starts e-mail workflow of the purchased item" {
            val f = Fixture()

            f.executor.execute(task(PostPaymentTaskType.EMAIL_WORKFLOW, "item-1"), order)

            verify(exactly = 1) { f.workflows.startForAcquisition("user-1", "product-1", "item-1", true) }
        }

        "subscribes the customer to the mailing group of the product and passes a failure on" {
            val f = Fixture()
            f.executor.execute(task(PostPaymentTaskType.MAILING_GROUP, "item-1"), order)
            verify(exactly = 1) { f.mailingApi.subscribeToGroup("jana@example.com", "Jana Nova", "group-1", null) }

            every { f.mailingApi.subscribeToGroup(any(), any(), any(), any()) } throws IllegalStateException("MailerLite down")
            shouldThrow<IllegalStateException> { f.executor.execute(task(PostPaymentTaskType.MAILING_GROUP, "item-1"), order) }
        }

        "product without a mailing group needs no subscription" {
            val f = Fixture(mailingGroup = null)

            f.executor.execute(task(PostPaymentTaskType.MAILING_GROUP, "item-1"), order)

            verify(exactly = 0) { f.mailingApi.subscribeToGroup(any(), any(), any(), any()) }
        }

        "alert lists the failed steps and is not sent when nothing is failed any more" {
            val f = Fixture()
            val alert = task(PostPaymentTaskType.ADMIN_ALERT)
            every { f.tasks.findByOrderIds(listOf("order-1")) } returns
                listOf(
                    task(PostPaymentTaskType.ACCESS_EMAIL, status = PostPaymentTaskStatus.FAILED),
                    task(PostPaymentTaskType.EMAIL_WORKFLOW, "item-1", PostPaymentTaskStatus.DONE),
                    alert
                )
            f.executor.execute(alert, order)
            verify(exactly = 1) { f.notifications.sendPostPaymentFailureAlert(order, listOf("Access e-mail: Mailgun returned HTTP 401")) }

            every { f.tasks.findByOrderIds(listOf("order-1")) } returns listOf(task(PostPaymentTaskType.ACCESS_EMAIL), alert)
            f.executor.execute(alert, order)
            verify(exactly = 1) { f.notifications.sendPostPaymentFailureAlert(any(), any()) }
        }
    })
