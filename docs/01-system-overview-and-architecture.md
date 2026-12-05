# 1. System Overview and Architecture

## 1.1 Purpose

The project is a portfolio-oriented proof of concept demonstrating how a
search-driven application can let users explore data interactively and
request large reports without tying up an HTTP request or exhausting
application memory.

The central engineering problem is not simply generating a CSV. It is
coordinating a potentially long-running workflow across application
state, a search system, background workers, object storage, and email
while remaining observable, recoverable, and secure.

The design should demonstrate: - separation between interactive
request/response workloads and long-running export workloads; - clear
ownership boundaries between the primary application and the Search
Application; - durable export requests and asynchronous execution; -
bounded-memory processing of large result sets; - multi-worker execution
and retry-safe processing; - secure report storage and download; -
meaningful testing, performance measurement, and operational visibility.

## 1.2 User experience

The intended user journey is:

1.  A user opens a search screen and selects a logical search category,
    such as CUSTOMER, ORDER, or ITEM.
2.  The user enters the criteria supported by that category.
3.  The primary application submits the search request to the Search
    Application.
4.  The Search Application validates and translates the logical request
    into its internal OpenSearch query and returns a page of results.
5.  The user reviews the results.
6.  The user requests an export using the criteria.
7.  The primary application validates the request, records an export,
    and schedules background processing.
8.  A worker retrieves the export record, re-runs the search using the
    saved criteria, and streams the matching records into a CSV object
    in S3.
9.  The export is marked COMPLETED when the report has been successfully
    stored and its metadata persisted.
10. The system attempts to notify the user by email.
11. The user can view export status and download the report through an
    authenticated application endpoint.

The export is not a continuation of the UI's current page. It is a
separate execution of the saved search request.

## 1.3 Scope

### Included in the POC

-   Search categories with category-specific criteria.
-   Interactive search with pagination.
-   A separate Search Application backed by OpenSearch.
-   Persistence of export requests and their criteria snapshots.
-   Four business statuses: PENDING, STARTED, COMPLETED, FAILED.
-   JobRunr-based asynchronous processing.
-   Multiple worker instances.
-   Search re-execution at export processing time.
-   OpenSearch Point in Time (PIT) and search_after for export
    traversal.
-   Streaming CSV generation with bounded memory.
-   Private S3 object storage, with a local S3-compatible service for
    development.
-   Export history/status APIs and authenticated downloads.
-   Email notification with independent retry handling.
-   Structured logging, metrics, tracing, automated tests, and
    performance testing.

### Explicitly deferred

-   Exact reproduction of the records shown in the original interactive
    search.
-   Kafka or RabbitMQ.
-   A custom job-processing framework.
-   Microservices for every application module.
-   Kubernetes as a requirement for the initial local POC.
-   WebSockets or server-sent events for status updates.
-   Complex workflow orchestration.
-   Advanced report formats such as XLSX or PDF.
-   A full administrative portal.
-   Sophisticated scheduling, user-defined recurring exports, and report
    sharing.
-   A transactional outbox in the first iteration, unless implementation
    experience demonstrates it is necessary.
-   Advanced data lineage or a historical snapshot service.

## 1.4 Architectural principles

### Keep responsibilities explicit

The primary application owns user-facing workflows, authorization,
export business state, and report access. The Search Application owns
search semantics and OpenSearch-specific behavior. JobRunr owns
technical background-job execution. S3 owns durable report-object
storage. The email provider handles delivery.

### Separate business state from execution state

An export's business lifecycle is represented by the four application
statuses. JobRunr's internal states describe the execution of a
background job. They are related but not interchangeable.

For example, a job may be retried by JobRunr while the export remains
STARTED. The export becomes FAILED only after the processing attempt is
definitively exhausted or otherwise determined to have failed
permanently.

### Use one primary application codebase

The primary application is a modular monolith. API and worker processes
are separate runtime deployments of the same application artifact,
configured to activate different responsibilities. This gives the POC
operational separation without creating unnecessary service boundaries.

### Stream large data

The export worker must not load all search results or construct the
complete CSV in memory. It retrieves bounded batches, serializes each
batch, and writes incrementally to object storage.

### Make retries safe

Background jobs may be executed again after interruption or failure.
Export processing must therefore tolerate retries, duplicate scheduling,
and crashes at awkward points in the workflow.

## 1.5 Logical architecture

### Primary Application

Responsibilities: - REST API and user-facing application workflow. -
Authentication and authorization. - Search request validation at the
application boundary. - Export request creation and persistence. -
Export business status transitions. - JobRunr job submission and handler
invocation. - Search Application client integration. - CSV serialization
and upload coordination. - S3 object metadata persistence. - Export
history and secure download authorization. - Email notification
initiation. - Logging, metrics, tracing, and health endpoints.

Suggested internal modules: - Identity and Access - Search Facade -
Export Management - Export Processing - Report Generation - Object
Storage - Notification - Operational Support

These are logical modules within one codebase, not separately deployed
services.

### Search Application

Responsibilities: - Own logical search categories and their supported
criteria. - Validate criteria and apply search-specific rules. - Map
logical search types to physical OpenSearch indexes or aliases. -
Construct OpenSearch queries. - Execute interactive and export-oriented
searches. - Manage PIT lifecycle and search_after traversal for
exports. - Return a stable, documented search response contract.

The Search Application hides physical index names and OpenSearch DSL
from the primary application.

### Infrastructure

-   PostgreSQL: export records, criteria snapshots, status, and report
    metadata.
-   JobRunr storage: durable job metadata and coordination, using its
    supported persistence configuration.
-   OpenSearch: indexed searchable data, owned by the Search
    Application.
-   S3: private report objects.
-   LocalStack or MinIO: local S3-compatible development environment.
-   Mailpit: local email capture.
-   Docker Compose: local orchestration.

## 1.6 Deployment topology

The primary application is built once and can be run in two modes:

**API mode** - Exposes REST endpoints. - Accepts interactive searches
and export requests. - Serves export status/history and download
authorization. - Does not need to perform long-running export work in
the request thread.

**Worker mode** - Runs JobRunr background processing. - Claims and
executes export jobs. - Can be deployed as one or more instances. - Does
not need to expose the full public API surface.

Both modes use the same application codebase and compatible
configuration. They share PostgreSQL and JobRunr's
persistence/coordination mechanism. They communicate with the Search
Application and object storage.

The Search Application is a separate deployable component because it
owns the search technology boundary. It may initially be a small service
dedicated to this POC.

Docker Compose is sufficient for the initial environment. The topology
should make it possible to scale worker instances independently without
requiring Kubernetes.

## 1.7 Technology baseline

  -----------------------------------------------------------------------
  Concern                             Selected direction
  ----------------------------------- -----------------------------------
  Language                            Java 25 or later

  Application framework               Spring Boot 4 or later

  API                                 Spring MVC

  Primary persistence                 PostgreSQL

  Persistence access                  Spring Data JDBC or JdbcClient
                                      preferred for explicit SQL and
                                      state transitions

  Background jobs                     JobRunr

  Search engine                       OpenSearch, encapsulated by Search
                                      Application

  Object storage                      Amazon S3; LocalStack or MinIO
                                      locally

  Email                               Spring Mail or equivalent; Mailpit
                                      locally

  Frontend                            React, TypeScript, Vite

  Local orchestration                 Docker Compose

  Testing                             JUnit 5, AssertJ, Testcontainers,
                                      WireMock

  Performance testing                 Gatling

  Observability                       Spring Boot Actuator, Micrometer,
                                      OpenTelemetry
  -----------------------------------------------------------------------

Exact compatible library versions should be selected and pinned when the
repository is initialized. Confirm framework and JobRunr compatibility
at that time rather than assuming every latest release is mutually
compatible.

## 1.8 High-level request and processing flow

Interactive search: - Browser → Primary API → Search Application →
OpenSearch - Search Application → Primary API → Browser

Export: - Browser → Primary API - Primary API → PostgreSQL: persist
PENDING export - After database commit → JobRunr: enqueue a job request
containing the export ID - Worker → PostgreSQL: load export - Worker →
Search Application: open export search context - Search Application →
OpenSearch: PIT and search_after - Worker → CSV serializer → S3
multipart upload - Worker → PostgreSQL: persist object metadata and
COMPLETED status - Notification component → email provider - Browser →
Primary API → authenticated download authorization → short-lived
presigned S3 URL

## 1.9 Architectural quality goals

The implementation should be evaluated against: - Correctness of search
criteria and result traversal. - Bounded memory use as result volume
grows. - Ability to process jobs with multiple worker instances. -
Recovery from worker restarts and transient downstream failures. - No
duplicate or unauthorized report downloads. - Clear separation of export
success from email delivery. - Traceability of a single export across
API, job, search, and storage operations. - Reproducible local setup and
automated validation.
