# 5. Implementation Plan and Delivery Roadmap

## 5.1 Delivery strategy

Build the system in vertical, demonstrable increments. Each phase should
leave the repository in a runnable and testable state. Avoid
implementing the entire infrastructure first and postponing end-to-end
behavior until the end.

The sequence below deliberately establishes the search boundary before
implementing exports, then adds durable asynchronous processing,
streaming storage, and user-facing completion.

## 5.2 Phase 0 --- Repository and engineering foundation

### Objectives

Establish a reproducible development environment and repository
structure.

### Work

-   Create a monorepo with clear separation between the primary
    application, Search Application, frontend, and performance-test
    assets.
-   Establish build conventions, formatting, static analysis, and test
    conventions.
-   Pin Java, Spring Boot, Node, and dependency versions.
-   Add Docker Compose for PostgreSQL, OpenSearch, S3-compatible
    storage, and Mailpit.
-   Add health checks and documented startup/shutdown instructions.
-   Establish configuration profiles for local development and test
    environments.
-   Add CI for compilation, static checks, unit tests, and frontend
    checks.

### Exit criteria

-   A new developer can clone the repository and start the
    infrastructure using documented steps.
-   CI runs on every pull request.
-   Secrets are not committed.
-   Service health can be checked locally.

## 5.3 Phase 1 --- Search foundation

### Objectives

Deliver a working Search Application and interactive search path before
introducing exports.

### Work

-   Define the logical search categories for the POC.
-   Define criteria schemas and versioning.
-   Create repeatable test-data generation.
-   Create OpenSearch indexes and aliases.
-   Implement logical type-to-index resolution inside the Search
    Application.
-   Implement criteria validation and query construction.
-   Implement the interactive search contract.
-   Implement primary-application integration with the Search
    Application.
-   Build the minimal frontend search screens and result pagination.
-   Add contract and integration tests.

### Exit criteria

-   A user can search each selected category through the frontend.
-   The primary application does not know physical OpenSearch index
    names or DSL.
-   Invalid criteria produce documented errors.
-   Search behavior is repeatable against seeded data.
-   Interactive pagination works for the supported UI flow.

## 5.4 Phase 2 --- Export domain and persistence

### Objectives

Create the export business workflow without background processing yet.

### Work

-   Define the export record and database migration.
-   Persist search type, criteria version, and criteria JSONB snapshot.
-   Implement the four business statuses.
-   Define and enforce valid status transitions.
-   Implement export creation and status/history APIs.
-   Add user ownership and authorization checks.
-   Return HTTP 202 for accepted export requests.
-   Add tests for criteria snapshot immutability and status invariants.

### Exit criteria

-   A valid export request creates a PENDING record.
-   The saved criteria are independent of later UI changes.
-   The export can be retrieved only by an authorized user.
-   Invalid requests do not create export records.

## 5.5 Phase 3 --- JobRunr and worker runtime

### Objectives

Introduce durable asynchronous execution and independently deployable
worker processes.

### Work

-   Add JobRunr with its supported persistence configuration.
-   Implement a JobRequest/handler flow with only the export ID in the
    job request.
-   Add API and worker runtime modes to the same primary application
    codebase.
-   Schedule the job only after the export database transaction commits.
-   Implement conditional PENDING-to-STARTED claim behavior.
-   Configure bounded retries and failure classification.
-   Add reconciliation for old PENDING exports that were not
    successfully enqueued.
-   Run multiple worker instances locally and validate coordination.
-   Add structured logs around job and export identifiers.

### Exit criteria

-   Export creation returns promptly without doing report work in the
    API request.
-   A worker picks up a persisted export.
-   Multiple workers do not intentionally process the same export
    concurrently.
-   Transient failures are retried.
-   Definitive failures result in FAILED.
-   A committed PENDING export can be recovered if initial enqueueing
    fails.

## 5.6 Phase 4 --- Export search traversal

### Objectives

Implement reliable large-result retrieval from the Search Application.

### Work

-   Define the export-search contract separately from interactive
    pagination.
-   Implement PIT creation and opaque continuation tokens in the Search
    Application.
-   Implement search_after traversal with deterministic sorting and a
    unique tie-breaker.
-   Define batch-size limits and token/PIT expiration behavior.
-   Implement worker-side batch iteration.
-   Ensure PIT cleanup on completion and failure.
-   Test duplicates, omissions, equal sort values, empty results, broad
    result sets, and PIT expiry.

### Exit criteria

-   The worker can traverse a result set larger than the normal
    OpenSearch result window.
-   No records are skipped or duplicated in controlled test fixtures.
-   The worker does not use deep offset pagination.
-   PITs are closed when possible.
-   Expiration produces a controlled failure/restart behavior.

## 5.7 Phase 5 --- CSV and S3 storage

### Objectives

Generate complete reports without unbounded memory use.

### Work

-   Define CSV schemas per export type.
-   Implement CSV serialization and escaping.
-   Add formula-injection protection.
-   Stream records into S3 multipart upload.
-   Use deterministic object keys.
-   Persist object metadata.
-   Implement multipart abort and cleanup behavior.
-   Implement safe retry behavior when upload or database completion
    fails.
-   Transition to COMPLETED only after the object is fully stored and
    metadata is persisted.
-   Add integration tests against local S3-compatible storage.

### Exit criteria

-   Large exports complete without loading the entire result set or CSV
    into memory.
-   The stored CSV is valid and has the expected columns and record
    count.
-   Failed uploads do not leave a report marked COMPLETED.
-   Retried jobs do not append to partial reports.
-   Object metadata and export status remain consistent under tested
    failure scenarios.

## 5.8 Phase 6 --- User-facing export experience and notifications

### Objectives

Complete the end-to-end user workflow.

### Work

-   Add export history UI.
-   Add status polling.
-   Show PENDING, STARTED, COMPLETED, and FAILED appropriately.
-   Add secure download endpoint and short-lived presigned URL
    generation.
-   Verify user ownership and report expiry.
-   Add email notification after successful report completion.
-   Configure Mailpit locally.
-   Implement independent notification retry handling.
-   Add clear user-facing failure messages.

### Exit criteria

-   A user can request an export, monitor it, and download it.
-   Another user cannot access the export or download it.
-   Email failure does not change COMPLETED to FAILED.
-   The notification link leads through authenticated application
    authorization.

## 5.9 Phase 7 --- Hardening, observability, and performance

### Objectives

Demonstrate engineering quality beyond the happy path.

### Work

-   Add metrics for export backlog, duration, throughput, failures,
    retries, search latency, and upload duration.
-   Add trace propagation across primary application and Search
    Application.
-   Add correlation identifiers in structured logs.
-   Add dashboards or documented metric views.
-   Add worker-crash and restart tests.
-   Add downstream outage tests.
-   Add cleanup for stale jobs, multipart uploads, and expired reports.
-   Run Gatling workloads for interactive searches and concurrent
    exports.
-   Tune batch size, worker concurrency, and resource limits based on
    evidence.
-   Document measured results and known limits.

### Exit criteria

-   Key workflow stages can be traced using an export ID.
-   Failure scenarios are reproducible and tested.
-   Performance results include workload assumptions and environment
    details.
-   Memory remains bounded as export size grows.
-   Known limitations and tuning decisions are documented.

## 5.10 Phase dependencies

The important dependency chain is:

1.  Repository and local infrastructure.
2.  Search contract and Search Application.
3.  Interactive search integration.
4.  Export data model and APIs.
5.  JobRunr and worker runtime.
6.  Export traversal contract using PIT/search_after.
7.  CSV streaming and S3.
8.  User-facing history, download, and email.
9.  Hardening and performance.

Some frontend work can proceed in parallel with backend phases once the
API contract is agreed. The Search Application and primary application
can also be developed in parallel after the logical search contract is
stable.

## 5.11 Suggested work breakdown

For a small team, organize work around demonstrable outcomes rather than
large technical layers.

-   Foundation: repository, Compose, CI, configuration.
-   Search vertical slice: one category end-to-end, then additional
    categories.
-   Export vertical slice: create request, persist, execute a small
    export, complete.
-   Scale path: PIT/search_after and bounded batches.
-   Storage path: streaming CSV and multipart upload.
-   User path: history, polling, download, notification.
-   Reliability path: retries, recovery, security, metrics, performance.

Implement one search category end-to-end first. Once the contract and
lifecycle are proven, add further categories through the same extension
points.

## 5.12 Definition of done

A feature is not complete merely because the happy path works. Its
completion should include: - documented behavior and API contract; -
validation and authorization; - unit and integration tests appropriate
to the feature; - failure behavior; - logs and metrics where
operationally relevant; - local reproducibility; - CI passing; - no
secrets or sensitive data in logs; - updated architecture or decision
documentation when a decision changes.

## 5.13 Demonstration milestones

Useful portfolio demonstrations: 1. Search a category and browse
paginated results. 2. Submit an export and show that the API returns
immediately. 3. Show a worker processing the job independently. 4. Run
more than one worker instance. 5. Export a dataset larger than 10,000
records without deep offset pagination. 6. Show the CSV stored in
private object storage. 7. Demonstrate secure download and user
ownership checks. 8. Simulate a transient dependency failure and show
retry/recovery. 9. Show metrics/traces and Gatling performance results.
