# 2. Search Architecture and Integration

> Document 07 takes precedence over this one. In particular, the PIT
> lifecycle and separate export operations in 2.5--2.9 are replaced by
> cursor paging on the single search endpoint (ADR 008).

## 2.1 Boundary and ownership

The primary application must not need to understand OpenSearch indexes,
aliases, mappings, or query DSL. It understands the business-level
search request and delegates search execution to the Search Application.

The Search Application is the sole owner of: - logical search type to
physical index/alias mapping; - index naming and index evolution; -
OpenSearch query construction; - OpenSearch-specific pagination and
cursor mechanics; - search criteria validation that depends on indexed
data or search semantics; - PIT creation, continuation, and closure for
export traversal.

This boundary permits the Search Application to change index names,
split one logical category across indexes, or change internal search
implementation without requiring the primary application to change its
business contract.

## 2.2 Logical search request

A search request consists of: - a logical search type, such as CUSTOMER,
ORDER, or ITEM; - a criteria contract version; - a criteria object
containing user-entered logical fields and values; - retrieval
instructions appropriate to the use case.

The primary application persists the logical request, not the generated
OpenSearch query.

### Persisted criteria snapshot

The export record stores: - `search_type`; - `criteria_version`; -
`criteria` as JSONB.

The criteria object contains the actual user-provided values in the
logical contract. It must not contain a physical OpenSearch index name
or raw OpenSearch DSL.

The saved criteria are an immutable snapshot for that export request.
Editing a later search in the UI must not silently change an
already-created export.

### Why include criteria_version?

Search criteria contracts evolve. A version allows the Search
Application to interpret a saved request using the correct contract or
reject an unsupported version explicitly. Versioning also makes
compatibility decisions visible rather than relying on accidental
behavior.

The initial POC can support one version per search type, but the field
should exist from the beginning.

## 2.3 Search categories and validation

Different search categories may expose different fields and validation
rules. Some fields may be required, while others are optional. The UI
may present separate tabs or screens for each category.

Validation should occur at more than one boundary: - The frontend
provides usability validation. - The primary API validates request
shape, authorization, and basic contract constraints. - The Search
Application validates the authoritative search semantics and supported
criteria for the given search type and version.

The Search Application must not trust arbitrary criteria simply because
they originated from the primary application.

Unknown fields, unsupported versions, invalid ranges, and incompatible
combinations should produce documented validation errors.

## 2.4 Physical index resolution

The primary application sends a logical search type. The Search
Application resolves that type internally to an index or alias.

For example, a logical CUSTOMER search may resolve to a customer index
alias. The alias can later point to a new physical index after
reindexing without changing the primary application's persisted
criteria.

Do not make the physical index name part of the export record. That
would leak an implementation detail and make index migrations
unnecessarily disruptive.

If one logical type later spans multiple indexes or data sources, the
Search Application handles that complexity behind the same logical
contract.

## 2.5 Shared search semantics, different retrieval strategies

Interactive search and export search must use the same logical criteria
contract and business filtering rules. They should not, however, be
forced to use the same retrieval mechanics.

### Interactive search

Purpose: - low-latency user interaction; - display a limited page of
results; - support navigation through result pages.

Characteristics: - synchronous request/response; - small result batches,
commonly around 10--50 records; - offset pagination may be acceptable
for shallow pages; - cursor pagination is a reasonable option where
stable navigation is required; - response includes the result data and
relevant pagination metadata.

The POC does not need to mandate one interactive pagination approach
universally. Choose based on the UI's needs and Search Application
contract.

### Export search

Purpose: - traverse the complete matching result set; - process
potentially large result volumes; - avoid deep-offset pagination.

Characteristics: - asynchronous worker-owned execution; - independent
search context for each export; - PIT to provide a stable view during
the traversal; - search_after cursor to request successive batches; -
deterministic sort order with a unique tie-breaker; - bounded batch
size, initially perhaps 500--1,000 records, then tuned by measurement; -
no requirement to return all results to the primary application in one
response.

Do not use increasing `from`/`size` offsets to walk a large export. Deep
pagination becomes increasingly expensive and OpenSearch commonly
enforces a default result window around 10,000 unless configured
otherwise. Increasing that limit is not a substitute for cursor-based
traversal.

## 2.6 Export consistency model

The POC uses re-execution of saved criteria when the export worker
starts.

This means: - the export is based on the criteria snapshot saved when
the user requested it; - the matching records are determined when the
worker opens its search context; - records may have changed between the
original interactive search and export execution; - the export is not
guaranteed to contain precisely the records the user saw in the UI.

Once the worker opens a PIT, the PIT provides a stable search view for
the duration of that export traversal, subject to the search engine's
PIT semantics and lifetime.

This is a deliberate consistency trade-off. It is simpler than
persisting the original result set or retaining a search snapshot from
the interactive request.

The UI should communicate that an export is generated from the saved
criteria and may reflect data as of export processing time, rather than
promising an exact copy of the previously displayed results.

## 2.7 PIT and search_after lifecycle

The Search Application should provide an export-oriented interaction
that supports: 1. Opening a search context for a logical search request.
2. Returning the first batch and the continuation information needed for
the next batch. 3. Continuing with search_after using the same PIT. 4.
Indicating when no further results remain. 5. Closing the PIT when
processing completes or is abandoned.

The Search Application should own the physical PIT identifier and
OpenSearch details. The primary worker may need an opaque continuation
token, but it should not need to construct OpenSearch requests.

A PIT has a finite keep-alive. The Search Application should renew it as
appropriate while pages are being retrieved. The worker must handle
expiration or invalidation as a failure of the current traversal. A
restart cannot blindly assume that a previous PIT remains usable.

For the initial POC, a failed traversal may restart from the beginning
using a new PIT and overwrite the same deterministic report object,
provided the upload and status handling are made retry-safe. This
produces a new processing-time snapshot. Do not silently append a
restarted traversal to a partially generated CSV.

## 2.8 Sort and cursor correctness

The Search Application must use a deterministic sort for export
traversal. The sort must include a unique tie-breaker so records with
equal primary sort values are not skipped or repeated between pages.

The cursor returned by one page must be used unchanged to retrieve the
next page. The primary application should treat it as opaque.

The Search Application should document: - sort semantics; - cursor/token
lifetime; - PIT lifetime behavior; - maximum page size; - behavior when
a token or PIT expires; - whether retries can safely repeat a page
request; - terminal-page behavior.

## 2.9 Search API contract considerations

The contract should distinguish: - interactive search operations; -
export traversal operations.

It should define: - logical search type; - criteria version; - criteria
schema and validation errors; - response records and field projection; -
pagination metadata for interactive search; - opaque cursor/context
token for export traversal; - maximum batch size; - error categories and
retryability; - request correlation identifiers.

Avoid exposing raw OpenSearch responses to the primary application.
Return domain-oriented results with stable field names and types.

## 2.10 Search data and test fixtures

The POC should have repeatable data generation for CUSTOMER, ORDER, and
ITEM (or the final selected categories). The generated data should
include: - realistic field distributions; - enough records to test
multiple export batches; - values that exercise optional and required
criteria; - duplicate sort values to verify tie-breaker correctness; -
records that match no criteria and records that match broad criteria.

The same fixture strategy should make local demonstrations and
performance tests repeatable.
