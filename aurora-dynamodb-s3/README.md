# aurora-dynamodb-s3 — «Что тебе снится, крейсер Аврора?»

One CRUD scenario on Aurora Serverless v2 PostgreSQL and MySQL, DynamoDB, S3, S3 Express One
Zone and MongoDB Atlas, and on local twins of them. The test writes a report that explains itself: `target/benchmark/summary.md`, shown on the
summary page of every run.

| kind | target | what it is |
|---|---|---|
| local | `h2` | H2 in memory, in the JVM. Its own table (columns + JSON): H2 cannot run the Postgres schema (JSONB, `->>`) |
| local | `embedded-postgres` | a real PostgreSQL 17 started by [Zonky](https://github.com/zonkyio/embedded-postgres) in the test; the same code as on Aurora (`OrderJdbcClient`, Flyway) |
| local | `embedded-dynamodb` | AWS's DynamoDB Local in-process (`software.amazon.dynamodb:DynamoDBLocal`), in memory, no Docker |
| local | `embedded-mongo` | a real `mongod` (8.0) started by [Flapdoodle](https://github.com/flapdoodle-oss/de.flapdoodle.embed.mongo) in the test, no Docker; the binary is downloaded once into `~/.embedmongo` |
| local | `docker-mysql` | MySQL 8.0 in Docker ([Testcontainers](https://java.testcontainers.org/modules/databases/mysql/)), the twin of Aurora MySQL; skipped where there is no Docker |
| cloud | `aurora-mysql` | Aurora Serverless v2 MySQL 3 (MySQL 8.0 compatible; pauses itself at 0 ACU), the same table shape as Postgres: `JSON` payload, virtual generated columns with indexes |
| cloud | `aurora-postgres` | Aurora Serverless v2 PostgreSQL 17 (pauses itself at 0 ACU) |
| cloud | `dynamodb` | a DynamoDB table on demand, the order as a native map |
| cloud | `s3` | an S3 bucket, one JSON object per order (`orders/<id>.json`); by id only, no search |
| cloud | `s3-express` | an S3 Express One Zone directory bucket in one availability zone (`use1-az4`): the same code and requests as `s3`, single-digit-millisecond storage |
| cloud | `mongodb-atlas` | a MongoDB Atlas cluster in AWS us-east-1 (`BENCH_MONGO_URL`); the same code as `embedded-mongo`. AWS's own DocumentDB has no public endpoint, so a GitHub runner cannot reach it |

*Local* targets are free and need no network: for unit tests and local games. *Cloud* targets
are the managed services, reached from the GitHub runner over the internet.

## What is stored

An `Order` of about 0.5 KB as JSON: who owns it, the account it is funded from, the account
it pays into, limits, audit data. In Postgres it is the payload of a `VersionedEntity<Order>`:

```
id                  UUID        PRIMARY KEY   -- UUIDv7: ordering by id is ordering by creation time
version             INTEGER     NOT NULL      -- optimistic locking: 1 after the insert, +1 per update
last_updated_at     TIMESTAMPTZ NOT NULL
last_updated_reason TEXT
payload             JSONB       NOT NULL      -- the order, without the envelope fields
```

`VersionedEntity` and `VersionedEntityJdbcClient` (`src/main/java/.../persistence/jdbc`) are the
envelope of every Postgres table of the project they come from; `OrderJdbcClient` is the store
of orders built on it.

## The scenario

0. ping: `SELECT 1` (DynamoDB: a read of a missing key; S3: a HEAD of a missing key) a thousand times — the round trip alone;
1. create N orders (`-Dbench.orders`, 10 000 by default), ten per user, of random types;
2. load each by id; update each with a version check;
3. per user (not on S3): lookup(user, type), orders of the user, active orders of the user, orders of the DDA account;
4. the newest order of every user in one query, ten times: `DISTINCT ON` in Postgres, `ROW_NUMBER()` in H2 and MySQL (they have no `DISTINCT ON`), `$sort` + `$group` in MongoDB, none in DynamoDB;
5. delete each.

**MongoDB** stores an order as one document of the shape of the Postgres row (`_id`, `version`,
timestamps, `payload` as a sub-document), with the indexes of the Postgres migration on the
paths inside the payload. Update is one `updateOne` filtered by id *and* the expected version.

**S3** is a key-value store without indexes, so it takes part in the operations by id only.
Create is a PUT with `If-None-Match: *` (fails when the key exists), update a PUT with
`If-Match: <ETag>` (S3 refuses it when the object changed: the optimistic lock, one round trip
because the target remembers the ETag of the version it last read or wrote), delete one DELETE.
The version and the timestamps are the object's metadata (`x-amz-meta-*`), the body is the order.

One operation at a time, one thread, one open connection: these are latencies, not throughput.
For every operation the report gives *count*, *total*, *ops/s*, and the percentiles:
*p50* (median: half were faster), *p95* (1 in 20 was slower), *p99* (1 in 100 was slower), *max*.

## Running it

- **Locally**, the local targets only (Java 21, Maven):
  ```
  mvn test                      # 10 000 orders, about a minute
  mvn test -Dbench.orders=1000
  ```
  The cloud targets take part when `BENCH_PG_URL`, `BENCH_PG_USER`, `BENCH_PG_PASSWORD` (Aurora)
  Aurora MySQL when `BENCH_MYSQL_URL`, `BENCH_MYSQL_USER`, `BENCH_MYSQL_PASSWORD` are set, and
  `BENCH_DDB_TABLE` / `BENCH_S3_BUCKET` / `BENCH_S3X_BUCKET` with AWS credentials (DynamoDB / S3 /
  S3 Express) are set;
  MongoDB Atlas when `BENCH_MONGO_URL` is set. The first local run downloads `mongod` once
  (about 100 MB): the only local target that needs the internet, and only that once.
- **Every push** (workflow **build**): the local targets with 1 000 orders. Free.
- **The full benchmark**: Actions → **aurora-benchmark** → *Run workflow*, by hand only. It
  creates the AWS databases when they are missing (`infra/aurora-benchmark.yaml`), starts a
  stopped cluster, opens Postgres for the runner's IP only, runs the benchmark and puts
  `summary.md` on the summary page of the run. Setup: see the [README of the repository](../README.md).
- **The databases** without the benchmark: Actions → **aurora**: `status`, `up`, `start`, `stop`,
  `down` (deletes everything with the data; type `down` into *confirm*).

## Cost

**Not free.** Every run of 10 000 orders costs about **$0.35–0.75** in AWS, and the stack costs
about **$8 a month** while it exists, run or not. The report of each run works out what that run
cost from the operations it made (`BenchCost`). Prices: us-east-1, on demand, 2026-12-04/06.

| what | per run of 10 000 orders | while the stack exists |
|---|--:|--:|
| Aurora Serverless v2, PostgreSQL and MySQL each: 0.5–2 ACU × (the run + 15 idle minutes until it pauses) at $0.12 per ACU-hour, I/O $0.20 per million | ~$0.05–0.25 each | storage $0.10 per GB-month (cents) |
| the public IPv4 address of each Aurora cluster, $0.005 an hour | — | ~$3.65 a month each |
| the password of each Aurora cluster in Secrets Manager | — | $0.40 a month each |
| DynamoDB on demand: 30 000 writes × 3 write units (table + 2 indexes) at $0.625 per million; reads cost a fraction of a cent | ~$0.06 | nothing (the benchmark deletes its items) |
| S3: 20 000 PUTs at $0.005 per 1 000 (≈ $0.10), 11 000 GET/HEADs at $0.0004 per 1 000, DELETEs free | ~$0.10 | nothing (the bucket is emptied; leftovers expire after a day) |
| S3 Express One Zone: 20 000 PUTs at $0.00113 per 1 000, GETs at $0.00003 per 1 000, $0.0032 per GB uploaded | ~$0.02 | nothing (the same) |
| data out of AWS to the runner: some tens of MB | ~$0 (first 100 GB a month are free) | — |

The cost grows with the number of orders (`orders` input of the workflow): 1 000 orders cost a
tenth. The workflow **aurora** → `down` deletes the stack and with it the monthly part.

**When to run it.** The same code against the same AWS services gives about the same numbers
(only the runner's distance to AWS moves *ping*, and every cloud line with it). Run it again
when something changes: the code, the region, the capacity settings, an AWS release.
