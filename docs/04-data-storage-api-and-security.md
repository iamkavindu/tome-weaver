# 4. Data, Storage, API, and Security

## 4.1 Data model

The POC should keep the persistence model small and focused.

### Export record

Recommended conceptual attributes: - export ID; - requesting user ID; -
logical search type; - criteria contract version; - criteria JSONB
snapshot; - business status; - created timestamp; - started timestamp; -
completed timestamp; - failed timestamp, if applicable; - failure
code/category and concise diagnostic message; - report object key; -
report content type; - report size; - report record count, if measured
reliably; - report creation timestamp; - report expiry timestamp; -
notification outcome metadata, if required; - optimistic version or
equivalent concurrency-control field where appropriate.

Do not store raw OpenSearch DSL or physical index names in this record.

### JobRunr records

JobRunr maintains its own job metadata and execution information. Do not
duplicate its entire internal state machine in the export table.

### Optional notification record

If notification delivery requires independent retries and auditability,
represent notification attempts separately from the export business
status. Keep this lightweight in the POC.

## 4.2 Database access and transitions

Spring Data JDBC or JdbcClient is a good fit for the initial persistence
layer because the data model is relatively small and explicit SQL helps
make conditional state transitions clear.

JPA is also viable, but avoid hiding concurrency-sensitive status
changes behind assumptions about entity state. Whichever approach is
selected, test concurrent claims and updates.

Important invariants: - export IDs are unique; - the requester and
criteria snapshot are fixed after creation; - only valid status
transitions are permitted; - COMPLETED requires valid report metadata; -
FAILED must not be overwritten by a stale worker; - a completed report
must be associated with the correct export; - download authorization
must be checked against the requester or permitted access policy.

## 4.3 Object storage

Use Amazon S3 in the target architecture. Use LocalStack or MinIO for
local development so the application exercises an S3-compatible API
without requiring a cloud account for every development run.

The bucket must be private. Do not make report objects publicly
readable.

Object key design should be deterministic and scoped by export identity.
The key should not expose sensitive search criteria or personal
information.

Persist the object key and metadata in PostgreSQL. The database is the
application's source of truth for whether a report is available; the
presence of an object alone does not imply that the export is COMPLETED.

## 4.4 CSV generation

CSV generation must be streaming and bounded-memory.

Requirements: - define a stable column order for each export type; -
write a header row; - use UTF-8; - correctly quote delimiters, quotes,
and line breaks; - handle null values consistently; - protect
spreadsheet users against CSV formula injection for values beginning
with formula-triggering characters; - avoid loading all records or the
full CSV into memory; - use multipart upload for large reports; - abort
incomplete multipart uploads on failure; - ensure a retry never appends
to a partial previous report; - record content type and file size; -
define behavior for zero-result exports.

Batch size should be configurable. A starting range of 500--1,000
records per search batch is a hypothesis for testing, not a guaranteed
optimum. Tune using realistic records and memory/throughput
measurements.

The report schema should be explicit and documented. Avoid serializing
arbitrary internal search documents directly to CSV.

## 4.5 API surface

A reasonable initial API surface is:

  -----------------------------------------------------------------------
  Endpoint                            Purpose
  ----------------------------------- -----------------------------------
  POST /api/search                    Execute an interactive search

  POST /api/exports                   Create an export request

  GET /api/exports/{id}               Retrieve one export's status and
                                      metadata

  GET /api/exports                    List the authenticated user's
                                      exports

  GET /api/exports/{id}/download      Authorize and initiate report
                                      download
  -----------------------------------------------------------------------

### Create export

The create endpoint: - authenticates the user; - validates the logical
search request; - captures the criteria snapshot and contract version; -
persists PENDING; - schedules background processing after commit; -
returns HTTP 202 Accepted and the export ID.

The endpoint should not wait for report generation.

### Status and history

Status responses should expose business status and relevant timestamps.
They may expose failure information suitable for the user, but should
not leak internal stack traces, infrastructure details, or sensitive
search implementation information.

History must be scoped to the authenticated user unless an explicit
administrative permission model is introduced.

### Download

The download endpoint: - authenticates the user; - loads the export; -
verifies ownership or explicit access permission; - confirms COMPLETED
status and unexpired report availability; - generates a short-lived
presigned URL; - redirects or otherwise provides the URL securely.

Do not return permanent public object URLs. Presigned URLs are bearer
credentials and should have a short, configurable lifetime.

## 4.6 Frontend behavior

The frontend should provide: - search category selection; -
category-specific criteria fields; - interactive result display and
pagination; - export request action; - export history/status view; -
polling for status changes; - download action when completed; - useful
failed-state messaging.

Polling is sufficient for the POC. WebSockets and server-sent events add
complexity without being necessary for a portfolio demonstration.

The UI should explain that export processing re-executes saved criteria
and can reflect data as of the worker's search-context creation time,
not necessarily the exact results previously displayed.

## 4.7 Security

Minimum controls: - authenticated access to search and export APIs; -
authorization at export creation; - authorization re-evaluation when
processing sensitive data, where applicable; - user-scoped export
history; - ownership/access check on every download request; - private
S3 bucket; - short-lived presigned URLs; - credentials supplied through
environment or secret management, never committed; - validation of
criteria and export type; - bounded request sizes and maximum export
constraints; - careful logging that avoids sensitive criteria and report
contents.

Presigned URLs should not be logged in full. Treat them as secrets while
valid.

## 4.8 Email notification

Email should contain a concise completion message and a link to the
application's authenticated download flow, rather than embedding a
permanent S3 URL.

Use Mailpit for local development. In production-like deployment,
configure an email provider through environment-based configuration.

Email delivery failure must not invalidate the report. Track
notification attempts separately if needed and make notification retries
independent of report generation.
