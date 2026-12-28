# 6. Quality, Observability, Risks, and Architecture Decisions

## 6.1 Testing strategy

Testing should validate both business behavior and distributed-system
failure behavior.

### Unit tests

Cover: - criteria validation at the primary boundary; - export status
transition rules; - authorization decisions; - CSV escaping and
formula-injection handling; - object-key generation; - retryability
classification; - notification outcome handling.

### Integration tests

Use: - Testcontainers for PostgreSQL; - Testcontainers or a controlled
OpenSearch environment for search integration where practical; - local
S3-compatible storage for multipart upload and object retrieval; -
Mailpit or a mail test double for notification; - WireMock for
controlled Search Application responses when testing the primary
application in isolation.

### Contract tests

Validate that: - logical search requests are accepted/rejected
consistently; - criteria versions are handled correctly; - interactive
and export operations apply the same filtering semantics; - export
cursors are opaque and used consistently; - errors and retryability are
represented predictably.

### End-to-end tests

Cover: - search and display; - create export; - asynchronous
processing; - status progression; - completed report download; -
authorization denial for another user; - notification success and
failure; - empty result exports.

### Resilience tests

Simulate: - Search Application unavailable; - OpenSearch transient
errors; - S3 upload failure; - database outage at important transition
boundaries; - worker process termination during export; - JobRunr
retry; - duplicate job scheduling; - PIT expiration; - email provider
failure; - stale PENDING and STARTED records.

The test suite should verify the final export state and object
integrity, not only that an exception was thrown.

## 6.2 Performance testing

Use Gatling to model both interactive and export workloads.

### Interactive workload

Measure: - concurrent users; - search request rate; - response latency
percentiles; - error rate; - Search Application and OpenSearch latency.

### Export workload

Measure: - concurrent export submissions; - total result volume per
export; - records per second; - export completion time; - worker CPU and
memory; - search batch latency; - S3 upload throughput; - queue/backlog
growth; - impact on interactive search latency.

### Mixed workload

Run interactive search while multiple exports are processing. This is
important because the system deliberately separates the workloads but
they may still share Search Application and OpenSearch resources.

### Performance report

Publish: - hardware/container resource limits; - dataset size and
shape; - number of workers; - batch size; - concurrent exports; -
concurrent interactive users; - observed throughput and latency; -
memory profile; - bottlenecks and tuning changes.

Do not publish a single throughput number without its workload and
environment context.

## 6.3 Resource isolation

API and worker processes can be scaled separately. This is an important
benefit of the two-runtime deployment model.

The Search Application and OpenSearch may still be shared by interactive
and export traffic. If exports degrade interactive search, consider: -
worker concurrency limits; - export-specific rate limits; - search
request prioritization; - separate resource pools or cluster capacity; -
dedicated export search infrastructure only if measurements justify it.

Do not introduce additional infrastructure before demonstrating
contention.

## 6.4 Observability

### Structured logging

Include useful identifiers: - request/correlation ID; - export ID; -
JobRunr job identifier where available; - user identifier in a
privacy-conscious form; - search type; - processing attempt; - worker
instance identifier.

Do not log full sensitive criteria, result records, presigned URLs, or
report contents.

### Metrics

Recommended metrics: - export requests accepted; - current PENDING and
STARTED counts; - export completion and failure counts; - export
processing duration; - records exported; - records per second; - search
batch latency; - Search Application error rate; - S3 multipart upload
duration and failures; - JobRunr retries; - stale PENDING/STARTED
count; - notification attempts and failures.

Use bounded-cardinality labels. Do not use export IDs or user IDs as
metric labels.

### Tracing

Propagate trace context across: - primary API; - Search Application; -
worker processing; - object storage operations where instrumentation
supports it; - notification initiation.

A background job may execute after the original HTTP request has ended.
Preserve a correlation link between the originating request and the job
execution, even if the trace is represented as a linked or separate
trace.

## 6.5 Operational considerations

-   Keep API and worker configuration explicit.
-   Make worker concurrency and batch size configurable.
-   Define graceful shutdown behavior so a worker does not leave an
    upload in an unknown state.
-   Ensure temporary multipart uploads are aborted or eventually cleaned
    up.
-   Provide a reconciliation path for old PENDING exports.
-   Define how stale STARTED exports are detected and recovered.
-   Define report retention and cleanup.
-   Monitor queue backlog and oldest pending age.
-   Keep local startup and test data deterministic.

## 6.6 Principal risks and mitigations

  -----------------------------------------------------------------------
  Risk                                Mitigation
  ----------------------------------- -----------------------------------
  Job record not enqueued after       Reconcile old PENDING exports;
  export commit                       consider outbox later

  Duplicate execution                 Conditional state transitions and
                                      idempotent handler

  Worker crashes during CSV upload    Abort/restart safely; deterministic
                                      object key

  Object uploaded but DB update fails Retry-safe object
                                      validation/replacement and
                                      conditional DB update

  PIT expires                         Controlled abort and full restart
                                      with new PIT

  Deep pagination becomes expensive   PIT plus search_after for exports

  Export workload harms interactive   Separate worker deployment,
  search                              concurrency controls, measure
                                      shared search capacity

  Email fails after report completion Independent notification retry;
                                      keep export COMPLETED

  Criteria contract evolves           Persist criteria_version and
                                      maintain explicit compatibility

  Unauthorized report access          Ownership checks and short-lived
                                      presigned URLs

  CSV formula injection               Sanitize or neutralize
                                      formula-triggering values according
                                      to documented policy

  Unbounded memory use                Batch retrieval and streaming
                                      multipart upload
  -----------------------------------------------------------------------

## 6.7 Architecture decision records

The following decisions should be recorded as ADRs in the repository.

### ADR 001 --- Modular monolith for the primary application

Decision: Keep the primary application in one codebase with logical
modules and separate API/worker runtime modes. Reason: The POC needs
independent workload scaling without the operational cost of many
microservices.

### ADR 002 --- Separate Search Application boundary

Decision: The Search Application owns OpenSearch-specific concerns and
exposes a logical search contract. Reason: Prevent physical index names
and query DSL from leaking into the primary application.

### ADR 003 --- Persist logical criteria, not OpenSearch DSL

Decision: Store search type, criteria version, and user-entered criteria
JSONB. Reason: Preserve business intent and allow search implementation
changes.

### ADR 004 --- Re-execute criteria when export processing starts

Decision: Export uses saved criteria and opens its search context when
the worker starts. Reason: Avoid storing a potentially large result set
or retaining the interactive search snapshot. The report reflects
processing-time data.

### ADR 005 --- JobRunr for background processing

Decision: Use JobRunr rather than building a custom job engine. Reason:
Provides durable background execution, worker coordination, and retry
facilities while keeping application business status separate.

### ADR 006 --- Four export business statuses

Decision: Use PENDING, STARTED, COMPLETED, and FAILED. Reason: Keep the
business lifecycle understandable and avoid duplicating technical job
states.

### ADR 007 --- Job request contains only export ID

Decision: Worker loads export details from PostgreSQL. Reason: Keep job
payload small and maintain one authoritative criteria snapshot.

### ADR 008 --- Cursor paging over live data for large results

Decision: Read large results with a search_after cursor sorted by a
unique, unchanging ID, without a PIT. This replaces the earlier decision
to use a PIT for each export. Reason: Avoid deep-offset pagination while
keeping the Search Application stateless and unaware of exports. Exports
only need the data available when the job runs. Consequence: Records
added, changed or deleted during a read may or may not appear.

### ADR 009 --- Streaming CSV to private S3

Decision: Stream bounded batches into multipart object storage. Reason:
Support large reports without loading the complete dataset or file into
memory.

### ADR 010 --- Email is independent of export completion

Decision: Notification failure does not change a COMPLETED export to
FAILED. Reason: The report's availability and email delivery are
separate outcomes.

### ADR 011 --- Reconciliation before transactional outbox

Decision: Use a simple PENDING-export reconciliation mechanism for the
POC; keep outbox as a future hardening option. Reason: Address the
enqueue-after-commit gap without prematurely expanding infrastructure.

### ADR 012 --- Docker Compose before Kubernetes

Decision: Use Docker Compose for local development and initial
demonstrations. Reason: Validate multi-process and multi-worker behavior
without requiring a cluster platform.

### ADR 013 --- Search types defined by configuration

Decision: Define each searchable data type as a YAML search profile.
Reason: Keep the Search Application generic, so a new type needs no Java
code. See document 07.

### ADR 014 --- No user identity in the Search Application

Decision: The Search Application has no JWT or user identity, and every
user can search all records. Reason: The project showcases report
exporting. Consequence: It must only be reachable on a private network.

## 6.8 Explicit non-goals

The POC is not intended to: - guarantee the export contains exactly the
records seen on the original search page; - act as a general-purpose
reporting platform; - support arbitrary user-authored queries; - expose
OpenSearch DSL to the frontend or primary application; - provide
unlimited export sizes without quotas or operational controls; - provide
exactly-once execution semantics; - guarantee email delivery; -
eliminate every possible distributed failure.

The design instead aims for durable requests, retry-safe processing,
bounded resource use, clear failure behavior, and secure report access.

## 6.9 Completion standard for the portfolio

The project is ready to present when it includes: - a clear architecture
and decision record; - reproducible local setup; - interactive search
through the Search Application; - asynchronous export through JobRunr; -
multi-worker execution; - PIT/search_after traversal of a large
dataset; - streaming CSV upload to S3-compatible storage; - secure
report download; - independent email notification; - automated tests for
core failure paths; - observable processing with logs, metrics, and
traces; - a performance report with reproducible workload assumptions; -
a candid list of limitations and future improvements.
