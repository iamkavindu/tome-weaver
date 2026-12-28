# Oracle

A generic, read-only search service in front of OpenSearch. The data types it
serves are defined in YAML. The design and full API rules are in
[docs/07](../docs/07-oracle-build-plan.md).

## Run it

You need Java 25 and Docker.

```sh
docker compose -f ../compose.yaml up -d --wait                  # start OpenSearch
./mvnw spring-boot:run -Dspring-boot.run.profiles=seed          # load sample data, then exit
./mvnw spring-boot:run                                          # start oracle on port 8080
```

```sh
curl localhost:8080/api/v1/search -H 'Content-Type: application/json' -d '{
  "profile": "orders",
  "filters": [{"field": "status", "operator": "eq", "value": "PAID"}],
  "sort": {"field": "createdAt", "direction": "desc"},
  "size": 5
}'
```

| URL | What it shows |
|---|---|
| `/swagger-ui.html` | API documentation you can try out |
| `/v3/api-docs` | The OpenAPI spec |
| `/actuator/health` | Whether oracle can reach OpenSearch, and whether each profile matches its index |
| `/actuator/metrics/http.server.requests` | Request counts and times |

## Read a large result set

Page numbers stop at 10,000 rows. To read further:

1. Send the search, sorted by the ID field, with `"size": 1000`.
2. Send the same search again with `"cursor"` set to the `nextCursor` you got.
3. Stop when `nextCursor` is `null`. The last batch can be empty.

On a 503 or 504, wait and send the same request again.

## Add a data type

1. Create the index in OpenSearch, with an alias. Map `keyword` fields as
   `keyword`, not `text`.
2. Add a profile under `oracle.profiles` in `application.yaml`.
   Write field names with dots or special characters in brackets, such as
   `"[address.city]"` or `"[@timestamp]"`.
3. Restart oracle. It refuses to start if the profile is invalid.
4. Open `/actuator/health`. `profileCheck` lists any field that does not match
   the index.

## Settings

| Setting | Default | Meaning |
|---|---|---|
| `oracle.opensearch.url` | `http://localhost:9200` | Where OpenSearch is |
| `oracle.opensearch.timeout` | `10s` | How long to wait before a 504 |
| `oracle.opensearch.max-connections` | `50` | Searches that can run at once. Others wait for a free connection, and can get a 503 after up to the timeout above |
| `server.address` | `127.0.0.1` | Oracle has no login, so only this machine can connect |
| `seed.orders` | `1000000` | Number of sample orders |
| `management.opentelemetry.tracing.export.otlp.endpoint` | not set | Where to send traces |

Each search writes one log line with its trace ID, and never the filter values
or text. Send a W3C `traceparent` header to carry your own trace ID into it.

## Build and test

`./mvnw verify` needs Docker, because the tests start their own OpenSearch. If
it reports format violations, run `./mvnw spotless:apply`.
