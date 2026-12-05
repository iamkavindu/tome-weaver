# 3. Export Processing and Reliability

## 3.1 Export lifecycle

The application-level export lifecycle contains exactly four business
statuses:

  -----------------------------------------------------------------------
  Status                              Meaning
  ----------------------------------- -----------------------------------
  PENDING                             The export request has been
                                      accepted and persisted but
                                      processing has not begun.

  STARTED                             A worker has begun processing the
                                      export.

  COMPLETED                           The report has been successfully
                                      generated, stored, and its metadata
                                      persisted.

  FAILED                              Processing has definitively failed
                                      and will not be retried
                                      automatically.
  -----------------------------------------------------------------------

Do not add technical states such as RETRYING or UPLOADING to the
business status field in the initial POC. Those details belong in job
execution metadata and operational logs.

A separate notification outcome may be tracked if needed, but email
failure must not change a successfully generated export from COMPLETED
to FAILED.

## 3.2 JobRunr's responsibility

JobRunr is the background execution infrastructure. It provides durable
job storage, worker coordination, execution, retries, and scheduling
capabilities.

The application remains responsible for: - export business status; -
authorization and ownership; - deciding when an export is considered
completed or failed; - ensuring the report object and metadata are
consistent; - notification semantics.

JobRunr's internal state is not the export's business state. An export
can remain STARTED while JobRunr retries a transient failure.

The application should transition to FAILED only when the processing
workflow is definitively exhausted or a non-retryable failure occurs
according to the defined policy.

## 3.3 Job request design

Use JobRunr's request/handler pattern. The job request should contain
only the export identifier.

The worker loads the full export record from PostgreSQL when it begins.
The criteria, requester, and other business data remain in the
application's database rather than being duplicated into serialized job
payloads.

Benefits: - small, stable job payload; - one authoritative export
record; - less risk of stale duplicated criteria; - simpler job
serialization and compatibility; - easier inspection and recovery.

The handler should validate that the export exists and is in a
processable state before doing work.

## 3.4 Submission consistency

Export creation and job scheduling cross two persistence boundaries:
PostgreSQL and JobRunr's job storage. A normal PostgreSQL transaction
does not automatically make both operations atomic.

The initial POC flow is: 1. Validate and authorize the request. 2.
Persist the export as PENDING and commit the database transaction. 3.
Enqueue the JobRunr request after commit. 4. Return HTTP 202 Accepted
with the export identifier.

There is a possible failure gap: the export record may commit, but
enqueueing may fail. The export remains PENDING.

For the POC, use a reconciliation mechanism that periodically identifies
sufficiently old PENDING exports that have not been scheduled and
attempts to enqueue them. The reconciliation mechanism must avoid
uncontrolled duplicate scheduling; the worker must still be idempotent
because duplicate delivery or execution can occur.

A transactional outbox is a future hardening option if the simple
reconciliation mechanism proves inadequate. Do not introduce it
automatically before the POC demonstrates the need.

## 3.5 Worker execution flow

A worker should perform the following logical steps:

1.  Load the export record by ID.
2.  Confirm that it exists and is eligible for processing.
3.  Verify or re-evaluate required authorization and ownership rules for
    the requested data.
4.  Claim the export using a conditional state transition so concurrent
    workers do not process the same export unintentionally.
5.  Transition PENDING to STARTED.
6.  Open an export search context in the Search Application using the
    saved search type, criteria version, and criteria.
7.  Retrieve result batches using the opaque continuation token.
8.  Serialize each batch into CSV and stream it to object storage.
9.  Complete the multipart upload.
10. Persist object key, size, relevant metadata, completion timestamp,
    and COMPLETED status.
11. Close the search context/PIT in a finally-style cleanup path where
    possible.
12. Trigger notification independently.

The exact order of object completion and database status update must be
designed to handle crashes between those operations.

## 3.6 Multiple workers and concurrency

Multiple worker instances may run concurrently. JobRunr coordinates
background execution, but application-level correctness must not depend
solely on an assumption that a job can never be delivered twice.

Use conditional database state transitions or equivalent claims to
ensure that only an eligible worker can move an export from PENDING to
STARTED. A second execution that finds the export already completed
should exit safely. A second execution that finds it actively being
processed should not generate a competing report.

If worker leases or stale STARTED recovery are needed, define them
explicitly. The initial four-status model can remain unchanged;
operational timestamps and JobRunr execution information can help
identify stale work.

## 3.7 Retry policy

Classify failures into retryable and non-retryable categories.

Likely retryable: - transient network errors; - temporary Search
Application unavailability; - transient OpenSearch failures surfaced by
the Search Application; - temporary S3 or multipart upload failures; -
temporary database connectivity failures.

Likely non-retryable: - invalid or unsupported criteria version; -
invalid search request; - authorization failure; - permanent
schema/contract mismatch; - unsupported export type.

The final classification must be explicit and testable. Avoid retrying
deterministic validation failures indefinitely.

Retries should use bounded attempts and an appropriate delay/backoff
policy supported by JobRunr. The export remains STARTED during retryable
execution attempts unless the application has definitively decided that
processing has ended.

When retries are exhausted, record a useful failure reason for
support/debugging, transition the export to FAILED, and ensure temporary
resources are cleaned up.

## 3.8 Idempotency and crash recovery

Consider crashes at every boundary: - after PENDING is committed but
before enqueue; - after enqueue but before a worker starts; - after
transition to STARTED; - after opening the PIT; - after reading some
batches; - during multipart upload; - after S3 object completion but
before PostgreSQL is updated; - after COMPLETED is committed but before
email is sent.

Use a deterministic object key per export, for example a stable path
derived from the export ID. Do not create a new random object key on
every retry without a deliberate retention/cleanup strategy.

A retry must not append to a partially generated CSV. It should abort or
discard incomplete multipart state and begin a fresh complete report, or
otherwise use a carefully designed resumable protocol. For the POC,
restarting the export from the beginning is simpler and safer.

The difficult boundary is S3 upload completion followed by a database
failure. On retry, the worker may find an object already present. It
must either validate and adopt a known-complete object or replace it
safely with a newly generated complete report. It must never mark an
incomplete or unknown object as completed.

Use conditional database updates so status transitions are not
overwritten by stale workers.

## 3.9 PIT expiration and restart

A PIT is temporary and may expire if processing takes too long or the
worker is interrupted. Do not persist an assumption that a PIT will
remain valid across an arbitrary restart.

For the initial POC, if the traversal cannot continue with its existing
PIT, abort the current partial output and restart the export with a new
PIT and a new complete traversal. This means the eventual report may
reflect a later snapshot than the first attempt. This is consistent with
the chosen processing-time consistency model, but should be documented.

## 3.10 Notification separation

Report generation and email delivery are separate outcomes.

The report is COMPLETED once: - all matching records have been
processed; - the report object is fully stored; - report metadata is
persisted.

Email is attempted after successful completion. If the email provider is
unavailable, the report remains COMPLETED. Notification can be retried
independently.

For the POC, notification retries may use a small independent JobRunr
job or equivalent mechanism. Avoid coupling notification retry to
regenerating the report.

## 3.11 Retention and cleanup

Define a simple POC retention policy for: - completed report objects; -
expired presigned download URLs; - failed or abandoned multipart
uploads; - old export records; - stale PENDING exports; - stale STARTED
exports and associated temporary resources.

The exact retention period is a product decision to set before
implementation. It should be configurable rather than hard-coded across
the application.

S3 lifecycle rules can help clean up old objects and incomplete
multipart uploads. Application-level cleanup should remove or reconcile
database metadata according to the selected retention policy.
