# Steps after payment

When an order is paid (SimpleShop callback, bank transfer, manual confirmation in administration), these steps follow:

| Step | What it does |
| --- | --- |
| Access e-mail | Password setup e-mail for a new customer, member section e-mail for a member with a password |
| Start of product e-mail series | Starts e-mail workflows with the trigger "acquisition", for each order item |
| Subscription to mailing group | Adds the customer to the MailerLite group of the product, for each order item |
| Alert e-mail for administrator | Only when another step failed for good. Sent to `admin.notification.email` |

## How it works

- The steps are background tasks in the shared queue, see [Background tasks](../BACKGROUND_TASKS.md). They are stored in the same
  transaction that marks the order as paid. The payment callback does not call Mailgun or MailerLite, so it answers quickly also
  when they do not work.
- The steps run in the background right after the payment, before tasks of other features. A job runs each minute and repeats failed ones.
- Delays between attempts: 1, 5, 15 and 30 minutes, then 1, 2, 4, 6 and 10 hours. It is 10 attempts in about 24 hours.
- Each step exists only once for an order (or order item). A repeated payment callback adds nothing.
- Each attempt of the password setup e-mail creates a new token, so the link is valid from the time of sending (2 days, or
  `PASSWORD_SETUP.code.validity` in config). A customer who set the password in the meantime gets the member section e-mail.
- Steps of an order that is not paid any more (e.g. refunded) are cancelled.

An e-mail can be sent twice only in two rare cases: Mailgun accepted it but did not answer in 30 seconds, or the application was
killed between the sending and the saving of the result. Mailgun has no protection against duplicates and a customer without
the e-mail is worse.

## What the administrator sees

- **Orders**: a red box with orders where a step failed for good. The state of an access e-mail that was not sent yet is at the order.
- **Order detail**: state, attempts and last error of each step. **Send access e-mail again** is available for every paid order,
  also for orders paid before this function existed. Finished steps are shown for 90 days.
  **Repeat other failed steps** is shown when there are any.
- **Background Tasks** (`/admin/background-tasks`): all steps of all orders, see [Background tasks](../BACKGROUND_TASKS.md#administration).
- **System Events**: `POST_PAYMENT_PROCESSING_FAILED` after the first failure and after the last attempt.
- **Activity Logs**: `POST_PAYMENT_STEP_REPEATED` when an administrator repeated a step.

Mailgun is the only way to send e-mails. When it does not work at all, the alert e-mail waits in the same queue and arrives after
Mailgun works again. Until then the failure is visible only in administration.
