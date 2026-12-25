# Background tasks

One shared queue for actions that must not be lost and are repeated after a failure (e-mails, calls of external services).
Package `org.xbery.artbeams.common.tasks`, table `background_tasks`. Do not create another queue for a new feature.

| Used by | Kinds | Priority |
| --- | --- | --- |
| [Steps after payment](payments/POST_PAYMENT_STEPS.md) | `POST_PAYMENT_*` | 100 |
| [E-mail series](email-series/email-series-spec.md) | `EMAIL_SERIES_START`, `EMAIL_SERIES_DELIVERY`, `EMAIL_SERIES_FAILURE_SUMMARY` | 0 |

## How it works

- A task says only **what kind** it is, **which entity** it is for (`task_key`) and **when to try**. Business data stay in tables of the
  feature. A task contains no personal data.
- The number of attempts and the time of the next one are only in the task, tables of features do not have them.
- `kind` and `task_key` are unique together, so the same action is never planned twice.
- A task is added in the transaction of the business change. Either both are saved or none.
- Tasks run one by one in each application instance: right after they are added and then each minute. A higher priority goes first.
- An instance claims a task for 10 minutes (`claimed_until`). Another instance takes it over only after this time, and then the late
  result of the first one is ignored.
- Default attempts: after 1, 5, 15 and 30 minutes, then 1, 2, 4, 6 and 10 hours. It is 10 attempts in about 24 hours.
- Error texts are masked: no e-mail addresses, tokens or response bodies.
- An action can run twice in rare cases: the external service did it but did not answer in time, or the application was killed before
  the result was saved. The handler has to accept it.

| Status | Meaning | Deleted |
| --- | --- | --- |
| `PENDING` | waits for an attempt, or is in progress | never |
| `DONE` | finished | after 90 days |
| `CANCELLED` | not needed any more, reason in `last_error` | after 90 days |
| `FAILED` | all attempts failed, or the failure is permanent | never, it stays until somebody starts it again |

## Administration

Page **Background Tasks** (`/admin/background-tasks`, menu **More** on smaller screens), only for administrators. It lists all tasks, the
newest first, with a filter by kind and status. It shows the masked last error, attempts, time of the next attempt and links to the order, or
to the series and customer.

- **Start again** (failed tasks): the task gets all attempts again and runs at once. An e-mail of a series with a fixed time still waits for
  its time of day.
- **Cancel** (waiting and failed tasks): the task is not done and is deleted after 90 days. The last error stays in the reason. For an
  e-mail of a series also the delivery is cancelled, other e-mails of the series are sent. A task that is in progress cannot be cancelled.
  The same action requested again opens the task again, e.g. a new download of the product starts its cancelled series. To stop a series
  for all customers, deactivate its workflow.
- The application log says which administrator (ID) did it.

For steps after payment prefer the order detail: it can also send an access e-mail that is already done, and it writes to Activity Logs.

## Failed e-mails of a series

The administrator gets one e-mail at 7:00 with a summary of e-mails and starts of series that finally failed the day before. A day
without a failure has no e-mail. When the summary itself cannot be sent, it is repeated for a day as other tasks and then once a day for
30 days. After a long outage of the mail service, more summaries can come together, one for each day with a failure. System Events contain
each of the failures. When the cause is fixed, start the failed tasks again in the administration, or cancel them.

## Add a new kind of task

1. Define its `BackgroundTaskKind` (name, priority). Do not rename it later, tasks with the old name would never run.
2. Implement `BackgroundTaskHandler` as a Spring bean. `execute` does one attempt:
   - returns `Done`, `Cancelled(reason)`, or `NotNow(time)`, which does not count as an attempt,
   - throws an exception to repeat the task, or `PermanentTaskFailureException` to give up at once,
   - loads current data by the key and checks that the action is still needed.
3. Optionally override `retryPolicy`, `onGivenUp` (e.g. an alert, same transaction), `onFailedAttempt` (logging), `adminLinks` (links on the
   administration page) and `onCancelledByAdmin` (to cancel also data of the feature).
4. Add tasks by `BackgroundTaskService.addOrReopen` in the transaction of the business change. Fill in the owner when the tasks have to be
   listed or deleted together with an entity.
