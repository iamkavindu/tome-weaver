# Search-Driven Asynchronous Report Export POC

## Documentation pack

This documentation describes a portfolio-oriented proof of concept for a
search-driven application that supports interactive search and
asynchronous export of large result sets to CSV.

### Document map

1.  **01-system-overview-and-architecture.md** --- goals, scope,
    architecture, components, deployment topology, and key decisions.
2.  **02-search-architecture-and-integration.md** --- logical search
    contracts, criteria persistence, Search Application
    responsibilities, interactive retrieval, and export retrieval.
3.  **03-export-processing-and-reliability.md** --- export lifecycle,
    JobRunr, worker execution, retries, idempotency, consistency, and
    recovery.
4.  **04-data-storage-api-and-security.md** --- data model, object
    storage, CSV generation, API surface, download security, and
    notification handling.
5.  **05-implementation-plan-and-delivery.md** --- phased implementation
    plan, milestones, dependencies, acceptance criteria, and delivery
    sequence.
6.  **06-quality-observability-and-decisions.md** --- testing,
    performance, observability, operational considerations, risks, and
    architecture decision records.

7.  **07-oracle-build-plan.md** --- API contract, search profiles, and
    build steps for the Search Application (`tome-weaver-oracle`). It
    takes precedence over documents 01--06 where they differ.

### How to read this pack

Read documents 01--04 to understand the target system. Document 05 is
the implementation roadmap. Document 06 defines how the implementation
will be validated and operated.

### Architecture baseline

The initial implementation is a modular monolith for the primary
application, deployed in API and worker runtime modes from the same
application codebase. A separately deployed Search Application owns
OpenSearch integration. PostgreSQL stores application and export state.
JobRunr coordinates background execution. Export output is streamed to
private S3-compatible object storage. Email delivery is a separate
concern from report generation.

### Scope discipline

The POC should demonstrate sound engineering without becoming a
miniature enterprise platform. The initial design intentionally avoids
Kafka or RabbitMQ, a custom job engine, microservices for every module,
Kubernetes as a prerequisite, and unnecessary distributed
infrastructure.
