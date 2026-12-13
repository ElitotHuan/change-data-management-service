# Change Data Management Service (CDMS)

A prototype that keeps **only the changes** of Vietful inventory products, each distinct change **exactly once**, whether it
arrives by **polling** or by **Excel upload** - even when both run at the same time, when files arrive late or twice, and
when parts of the system fail.

Java 25 · Spring Boot 4.2.0 · Spring Data JPA (Hibernate) · PostgreSQL 16  · runs on a single machine.

| Module | What it is |
|---|---|
| `cdms-service` | **CDMS**: poller, Excel upload endpoint, one shared write path, read/ops API; persistence with Spring Data JPA (`com.cdms.persistence`: entities + repositories) |
| `vietful-simulator` | **Emulated Vietful**: Products API on its own PostgreSQL (the `vietful_product` table, Spring Data JPA), Datafaker data, REST client that exports and uploads `.xlsx`, spike-test runner + verifier |

The two modules share **no code**. Each owns its model of a product.


## Quick start



| URL | |
|---|---|
| http://localhost:8080 | CDMS (`/actuator/health`, `/actuator/prometheus`) |
| http://localhost:8081 | Simulator control (`/sim/...`): spike scenario, manual seed / mutate / excel-upload |
|  localhost:5433 / 5434 | change database `cdms` / Vietful database `vietful` (user = password = db name)  |


## The two mechanisms

| Mechanism | How | Configure |
|---|---|---|
| **Polling** | CDMS calls `GET {vietful}/api/v1/products?updatedFrom=&cursor=&limit=` on a fixed delay and walks the pages from its checkpoint. `POST /api/v1/admin/poll` runs a cycle on demand. | `cdms.vietful.*` (URL, API key, timeouts, retries), `cdms.polling.*` (interval, page size, overlap) |
| **Excel** | `POST /api/v1/uploads/products`, multipart field `file` (`.xlsx`, first sheet, header row, see `samples/products-sample.xlsx`). Streamed (constant memory) and committed in chunks. `GET /api/v1/uploads/{id}` shows the audit record. | `cdms.upload.chunk-size` |

Every call answers with what happened to its rows:

```json
{"received":30,"created":30,"updated":0,"duplicates":0,"stale":0,"raced":0,"invalid":0}
```

Read side: `GET /api/v1/products` (current state, keyset paged by `afterProductId`), `/{productId}`, `/{productId}/history`,
`/by-sku/{sku}`. Ops: `GET /api/v1/admin/status`, `GET /api/v1/admin/integrity` (all counters must be 0).

## The contract (written down once, implemented on both sides)

The table is Vietful's `vietful_product`.

| JSON field | Excel column | Vietful column | Notes |
|---|---|---|---|
| `productId` | `product_id` | `product_id int PK` | **required**, identity of the product |
| `sku` | `sku` | `sku text NOT NULL UNIQUE` | **required**; unique in Vietful but can be renamed |
| `partnerSku`, `productName`, `assetType`, `color`, `size`, `description` | same, snake_case | text | |
| `hasSerial`, `hasExpiration`, `isActive` | `has_serial`, `has_expiration`, `is_active` | boolean | Excel: TRUE/FALSE, 1/0, yes/no |
| `units` | `units` | `text[]` | JSON array; Excel: comma, semicolon or pipe separated; order matters |
| `createdAt`, `updatedAt` | `created_at`, `updated_at` | `timestamptz` | ISO-8601 (Excel: text, or `yyyy-MM-dd HH:mm:ss` UTC); `updatedAt` orders versions |

* **Polling API**: `GET /api/v1/products?updatedFrom=<ISO>&cursor=<opaque>&limit=<n>` returns
  `{"items":[...], "nextCursor":"..."|null}` ordered by `(updatedAt, productId)`; follow `nextCursor` until it is null.
* **Excel**: first sheet, header in the first non-empty row, column order free, header names match ignoring case, spaces
  and underscores. Required: `product_id`, `sku`. An empty `updated_at` means "the upload time". Bad rows are reported
  (`rowErrors`) and skipped, the rest of the file is processed.
* **Normalisation** before comparing: surrounding whitespace is trimmed, blank = absent, blank units are dropped, no
  units = absent. Letter case is kept (CDMS does not know which fields are case-insensitive codes).


## How "exactly once" is achieved

*Delivery is at-least-once everywhere (the poller re-reads an overlap window, files get re-uploaded, two uploads run at
once); the storage is idempotent.*

1. **Identity and content.** A product is identified by `productId`. Its business fields are normalised and hashed
   (SHA-256); the id and the timestamps are *not* part of the hash. The same product therefore gets the same fingerprint
   whichever channel delivered it.
2. **Data model.** `product_change` is the append-only history and the only place product data lives - one row per
   distinct version, primary key `(product_id, version)`. `product_head` holds one row per product (latest version, hash,
   source timestamp): it is the lock target and the concurrency guard. `product_current` is a view over both.
3. **One atomic statement decides.** `ProductHeadRepository.advanceHead` (a native `@Query`, because JPQL cannot express
   `INSERT ... ON CONFLICT ... WHERE`) does `INSERT ... ON CONFLICT (product_id) DO UPDATE ... WHERE <rule> RETURNING version`
   on the head. Only when it returns a version does `ChangeApplier` store the matching `ProductChange` entity (a normal
   JPA insert, JDBC-batched at commit) - in the same transaction. A version is **new** iff

   * its content hash differs from the head's, **and**
   * `(source_updated_at, content_hash)` is greater than the head's.

   The `WHERE` is evaluated while holding the head row lock (held until commit), so concurrent writers of the same product
   (the poller and several uploads) are serialised and each version is stored at most once. The hash only breaks exact
   timestamp ties, which makes the outcome independent of arrival order.

| Input | Result |
|---|---|
| unseen product | stored (version 1) |
| same content again - overlap re-read, other channel, a re-sent file | `duplicates`, nothing stored |
| same content, only `updatedAt` moved (no-op write at the source) | `duplicates`, nothing stored |
| older than what is stored (a file exported yesterday, uploaded today) | `stale`, nothing stored |
| changed content, newer | stored (version n+1) |
| only the sku changed | stored (version n+1) of the **same** product |
| A → B → A flip with increasing timestamps | three versions - it *is* a change history |

4. **Batches are all-or-nothing.** `ChangeApplier` handles a whole batch in one transaction: a read-side filter (a Spring Data
   projection query) drops obvious duplicates/stale rows, `advanceHead` is the authority for the rest. Rows are processed in
   product-id order, so concurrent batches lock rows in the same order and cannot deadlock (deadlock/serialization failures
   are retried anyway). The polling checkpoint is advanced **in the same transaction** as the page it covers.
5. **Spikes degrade into latency, not loss.** `WriteGate` limits concurrent database writers; callers beyond that wait up to
   3 s and then get `429 Retry-After`. If the database is unreachable the answer is `503 Retry-After` after at most 3 s
   (Hikari timeout). The Excel client retries with exponential backoff; because the write is idempotent, retrying a whole
   file is always safe.

## Failure handling

| Failure | What happens | Why nothing is lost or duplicated |
|---|---|---|
| **CDMS crashes** mid-batch / mid-upload / mid-poll | PostgreSQL rolls the open transaction back; Docker restarts the container (`restart: unless-stopped`) | batch and checkpoint commit together; the poller resumes from its checkpoint minus an overlap window, the client re-sends the file - every replay is recognised as duplicate |
| **CDMS database down** | requests get `503 Retry-After` within 3 s, poll cycles fail and are retried next interval; Hikari reconnects by itself, Flyway waits for the DB at start-up | no partial writes; the Excel client keeps retrying; the checkpoint did not move |
| **Vietful API down / failing** | polling retries 4× with backoff, then waits for the next interval; the checkpoint does not move | the next successful cycle starts at the old watermark, so the gap is closed |
| **An upload is interrupted half-way** | the chunks already committed stay | re-sending the file turns them into duplicates and stores the rest |
| **A file arrives late, or twice at the same time** | late: its rows are `stale` or `duplicates`; twice: the second copy finds the first one's rows | the ordering rule above and the head row lock |
| **Machine hosting CDMS restarts** | compose restarts database and service, Flyway/Hikari wait for the database | volumes keep the data; same as the crash case |
| **Overload (spike)** | `WriteGate` sheds with `429`, virtual threads wait cheaply | back-pressure + client retry, see 5. above |
| **Corrupt / partially bad Excel** | bad rows are counted and described (`rowErrors`), the file is not rejected; unreadable files get `422` | valid rows are processed once |


## Configuration (environment variables of the compose file)

| Variable | Default | Meaning |
|---|---|---|
| `CDMS_DB_URL` / `_USER` / `_PASSWORD` | local `cdms` | change database |
| `VIETFUL_BASE_URL`, `VIETFUL_API_KEY` | `http://localhost:8081`, empty | polled service (key is sent as `X-API-Key`) |
| `CDMS_POLL_ENABLED`, `CDMS_POLL_INTERVAL` | `true`, `PT15S` (compose: `PT10S`) | polling schedule, ISO-8601 duration |
| `cdms.polling.page-size / overlap` | 500 / `PT60S` | page size; history re-read on every cycle (covers commit-vs-timestamp skew) |
| `cdms.ingest.max-concurrent-writes / acquire-timeout` | 16 / `3s` | write slots (keep below the Hikari pool of 20) / wait before `429` |
| `cdms.upload.chunk-size` | 500 | rows per transaction |
| `spring.jpa.properties.hibernate.jdbc.batch_size` | 200 | accepted versions of a batch are inserted as JDBC batches |
| `CDMS_BASE_URL` (simulator) | `http://localhost:8080` | where the simulator uploads files and triggers polls |

Any property can be overridden with the usual Spring mechanisms (`CDMS_...` env vars, `--cdms.polling.interval=PT5S`, ...).


