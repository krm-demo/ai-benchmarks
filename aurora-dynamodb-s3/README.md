# aurora-dynamodb-s3 — «Что тебе снится, крейсер Аврора?»

The article: [en](https://krm-demo.org/crud-benchmark.en.html) · [ru](https://krm-demo.org/crud-benchmark.ru.html) on krm-demo.org; results on the site of this repository: https://krm-demo.github.io/ai-benchmarks/#crud

One scenario, CRUD and taking orders from a queue, on Aurora Serverless v2 PostgreSQL and MySQL, DynamoDB, S3, S3 Express One
Zone, MongoDB Atlas, Google's Firestore and Spanner, and on local twins of some of them. The test writes a report that explains itself: `target/benchmark/summary.md`, shown on the
summary page of every run.

| kind | target | what it is |
|---|---|---|
| local | `h2` | H2 in memory, in the JVM. The same `OrderTable` as Postgres, on its own table (columns + JSON): H2 cannot run the Postgres schema (JSONB, `->>`) |
| local | `embedded-postgres` | a real PostgreSQL 17 started by [Zonky](https://github.com/zonkyio/embedded-postgres) in the test; the same table as on Aurora (`schema.sql`) |
| local | `embedded-dynamodb` | AWS's DynamoDB Local in-process (`software.amazon.dynamodb:DynamoDBLocal`), in memory, no Docker |
| local | `embedded-mongo` | a real `mongod` (8.0) started by [Flapdoodle](https://github.com/flapdoodle-oss/de.flapdoodle.embed.mongo) in the test, no Docker; the binary is downloaded once into `~/.embedmongo` |
| local | `docker-mysql` | MySQL 8.0 in Docker ([Testcontainers](https://java.testcontainers.org/modules/databases/mysql/)), the twin of Aurora MySQL; skipped where there is no Docker |
| cloud | `aurora-mysql` | Aurora Serverless v2 MySQL 3 (MySQL 8.0 compatible; pauses itself at 0 ACU), the same table shape as Postgres: `JSON` payload, virtual generated columns with indexes |
| cloud | `aurora-postgres` | Aurora Serverless v2 PostgreSQL 17 (pauses itself at 0 ACU) |
| cloud | `dynamodb` | a DynamoDB table on demand, the order as a native map |
| cloud | `s3` | an S3 bucket, one JSON object per order (`orders/<id>.json`); by id only, no search |
| cloud | `s3-express` | an S3 Express One Zone directory bucket in one availability zone (`use1-az4`): the same code and requests as `s3`, single-digit-millisecond storage |
| cloud | `mongodb-atlas` | a MongoDB Atlas cluster in AWS us-east-1 (`BENCH_MONGO_URL`); the same code as `embedded-mongo`, on the version that Atlas gives a new cluster (MongoDB 9.0 on 2026-12-28). AWS's own DocumentDB has no public endpoint, so a GitHub runner cannot reach it |
| cloud | `firestore` | Google Firestore, Enterprise edition, in us-east4 (Northern Virginia, next to AWS us-east-1), through its MongoDB API (`BENCH_FIRESTORE_URL`): the same code as `mongodb-atlas` with an update in a transaction, but no cluster, billed per operation like DynamoDB |
| cloud | `spanner` | Google Spanner, Standard edition, 100 processing units (the least there is, a tenth of a node) in us-east4 (`BENCH_SPANNER_DATABASE`), created for the run and deleted after it |

All thirteen took part in the [full run of 2026-12-28](https://github.com/krm-demo/ai-benchmarks/actions/runs/52305879391).

*Local* targets are free and need no network: for unit tests and local games. *Cloud* targets
are the managed services, reached from the GitHub runner over the internet.

## What is stored

An `Order` of an online shop, about 0.5 KB as JSON: who owns it, the account that placed it,
the address it is shipped to, quantity and price limits, audit data. In Postgres it is the payload of a `VersionedEntity<Order>`:

```
id                  UUID        PRIMARY KEY   -- UUIDv7: ordering by id is ordering by creation time
version             INTEGER     NOT NULL      -- optimistic locking: 1 after the insert, +1 per update
last_updated_at     TIMESTAMPTZ NOT NULL
last_updated_reason TEXT
payload             JSONB       NOT NULL      -- the order, without the envelope fields
```

`VersionedEntity` and `EntityTable` (`src/main/java/.../persistence/jdbc`) are the envelope and the table
of any entity; `OrderTable` is the store of orders built on them. PostgreSQL, MySQL and H2 run the same
`OrderTable`: what differs (the types of the id and the time, how JSON goes in and out, how a field inside it is
searched by) is in the sealed `SqlDialect`, a record for each of the three.

## The scenario

The operations: *create*, *load by id*, *update* with a version check, *delete*, five *searches*, and *take*, the next orders
of the queue for nobody else. Not every storage has all of them: S3 cannot search, DynamoDB has no query for the newest
order of every user, and only SQL databases have a *take* of several orders in one atomic step ([below](#taking-orders-a-table-as-a-queue)).
A dash in the report means "this storage has no such operation", never "too slow".

On every target a matrix of **table size × threads**, then the two races:

1. **The table** is filled to N orders (`-Dbench.orders`: 10 000 by default, 1 000 in the build;
   `-Dbench.sizes=1000,10000` for more than one size), ten orders per user, with all threads of
   the target. Then `ANALYZE` (Postgres, MySQL, H2): the statistics of the query planner,
   which autovacuum would bring up to date a little later by itself.
2. **A cell** for every number of threads K of `-Dbench.threads` (1, 4, 16, 64, 256) that suits
   the target, and for the most that suits it, on each table size; a warm-up cell of 8 threads before the first one is not
   counted. In a cell every operation is one step: all K threads start together and share
   max(100, 20 × K) operations evenly:
   - ping: `SELECT 1` (DynamoDB: a read of a missing key; S3: a HEAD of a missing key; MongoDB:
     `ping`; Firestore: `hello`) — the round trip alone;
   - create (the cell's own users, ten orders each); load random orders of the table by id;
     update the cell's own orders with a version check;
   - random users of the table (not on S3): lookup(user, type), orders of the user, active
     orders of the user, orders of an account;
   - the newest order of every user of the table in one query, ten per cell: `DISTINCT ON` in
     Postgres, `ROW_NUMBER()` in H2 and MySQL (they have no `DISTINCT ON`), `$sort` + `$group` in
     MongoDB and Firestore, `ANY_VALUE(… HAVING MAX …)` in Spanner, none in DynamoDB;
   - delete the cell's own orders: the table keeps its size.

   | target | threads K | connections |
   |---|---|---|
   | h2, embedded-postgres, embedded-dynamodb, embedded-mongo, docker-mysql | 1, 4, 16, 32 | a JDBC pool / in-process / the driver's pool |
   | aurora-postgres | 1, 4, 16, 64, 128 | a JDBC pool (Aurora PostgreSQL allows a few hundred at 2 ACU) |
   | aurora-mysql | 1, 4, 16, 64 | a JDBC pool (Aurora MySQL allows about a hundred at 2 ACU) |
   | mongodb-atlas, firestore | 1, 4, 16, 64, 100 | the driver's pool |
   | spanner | 1, 4, 16, 64, 100 | the client library's gRPC channels |
   | dynamodb, s3, s3-express | 1, 4, 16, 64, 256 | the SDK's HTTP pool |

   K = 1 is the **latency** of one request. Every cell gives the **throughput** (ops/s on the
   clock) and the p50/p99 under that load (`results.json` has the p95 too); ops/s(K) ÷ ops/s(1) is the **speedup**, speedup ÷ K
   the parallel efficiency. While the database keeps up, K threads that each wait a round trip T
   give K ÷ T ops/s (Little's law) and the latency stays; where the speedup stops growing and
   p99 goes up, the database, its connections or the runner (4 vCPUs) has met its limit.
3. **The race**: 20 rounds of 16 threads that update the same new order from version 1 at the
   same moment. Exactly one may win and the version must grow by one; otherwise the test fails.
   A check of the optimistic lock on every target, not a measurement.
4. **Taking orders**: the table is full and every order in it is ready; all pollers of the target empty it
   at once. See [below](#taking-orders-a-table-as-a-queue).

**Why this matrix.** The first full one (2026-12-07: tables of 1 000 and 10 000, threads 1, 2,
4 … 256) showed which rows and columns say the same. In the cloud the throughput grew in
proportion to the threads all the way (ops/s ≈ K ÷ ping: none of the five AWS services met its limit, only
the query over the whole table did), so every fourth step of the ladder is enough; and the size
of the table changed nothing but that query. The run of 2026-12-28 did meet two limits, and the short ladder
[shows them](#the-full-run-of-2026-12-28-in-one-table): writes in Spanner, updates in Aurora PostgreSQL. `-Dbench.threads=1,2,4,8,16,32,64,128,256` and
`-Dbench.sizes=1000,10000` bring the full matrix back.

For every operation the report gives *count*, *time*, *ops/s*, and the percentiles:
*p50* (median: half were faster), *p95* (1 in 20 was slower), *p99* (1 in 100 was slower), *max*.

## One run, step by step

```mermaid
sequenceDiagram
    actor You
    participant R as GitHub runner
    participant AWS
    participant Atlas as MongoDB Atlas
    participant G as Google Cloud
    participant P as Archive (GitHub Pages)
    You->>R: Run workflow aurora-benchmark
    R->>G: are Firestore and its indexes ready? (free)
    R->>Atlas: ask for an M10 cluster (about 10 minutes)
    R->>AWS: create what is missing, open the ports for this runner
    R->>G: create a Spanner instance
    loop every target in turn: cells of 1 to 256 threads, the race, the pollers
        R->>AWS: Aurora PostgreSQL, Aurora MySQL, DynamoDB, S3, S3 Express
        R->>Atlas: MongoDB
        R->>G: Firestore, Spanner
    end
    R->>G: delete the Spanner instance
    R->>AWS: close the ports
    R->>Atlas: delete the cluster
    R->>P: summary.md, results.json
    Note over You,P: the AWS stack stays until the workflow "aurora" deletes it (down)
```

The deletions run even when the benchmark fails. A run needs no AI and no tokens: 49 minutes and about 290 000 measured
operations in the clouds are the work of a script, and only its report (65 KB, the log is 557 KB) is worth reading afterwards.

<details><summary>What the AI spent on writing it</summary>

Two sessions of 2026-12-28 with Claude Code, by their own usage records. They added Firestore, Spanner and the pollers, started the full run
and went through its results:

| session | output | cache writes | cache reads | API-equivalent |
|---|--:|--:|--:|--:|
| Firestore and Spanner | 151 k | 1.29 M | 42.0 M | $22.5 |
| the pollers, the full run, its results | 160 k | 1.32 M | 42.0 M | $22.7 |

A subscription is not billed per token. Not counted: the first version of early December, the conversations around it, the article.
Almost everything is the conversation read again at every step. The saving comes from the script and not from GitHub: it would
be the same on a laptop. GitHub adds a clean machine, a public log and, for a public repository, free minutes.

</details>

## The full run of 2026-12-28 in one table

One thread, then 64 threads, then the most threads K of each target ([the run](https://github.com/krm-demo/ai-benchmarks/actions/runs/52305879391);
every operation and every K: [its report](https://krm-demo.github.io/ai-benchmarks/runs/2026-12-28-52305879391-10000/)):

| target | ping, ms | update above the ping, ms | load on 64, ops/s | update on 64, ops/s | K | update on K, ops/s | update on K: p50 / p95 / p99, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| aurora-postgres | 64.8 | +1.1 | 939 | 782 | 128 | 941 | 101 / 293 / 388 |
| aurora-mysql | 68.1 | +6.7 | 889 | 783 | 64 | 783 | 80 / 93 / 93 |
| dynamodb | 69.3 | +1.8 | 904 | 870 | 256 | 3,306 | 70 / 73 / 81 |
| mongodb-atlas | 68.9 | +2.9 | 899 | 812 | 100 | 1,159 | 83 / 93 / 105 |
| firestore | 62.5 | +85.1 | 866 | 386 | 100 | 648 | 146 / 155 / 163 |
| spanner | 66.7 | +73.2 | 934 | 260 | 100 | 278 | 359 / 397 / 411 |
| s3-express | 70.4 | +72.5 | 862 | 443 | 256 | 1,734 | 141 / 150 / 160 |
| s3 | 77.3 | +100.2 | 672 | 344 | 256 | 1,293 | 176 / 206 / 238 |

- **Compare on 64 threads.** K is the thread limit that the benchmark sets for each target, so the numbers on K show what a target gives
  there and not which one is faster.
- **Two limits were met.** Spanner at its smallest size takes no more than about 300 new or changed orders a second, and among create, load, update and delete the
  longest waits are its deletes (p99 of 1.7–1.8 s on 64 and 100 threads). Aurora PostgreSQL gives half of the ideal growth in updates on 128 threads.
- **It tells** which storage does a job in one trip, what a version check costs and where threads stop helping.
- **It does not tell** how a large table behaves (10 000 orders are a small one), how a mixed load behaves (the operations run one kind
  after another), or what an application would pay a month. It is one run, and its warm-up is left out of the numbers.

## Where the runner stands, and why trips matter

GitHub places every run anew, and a standard runner cannot choose where. The first lines of the job's log name the place
(`Region`, `Cloud`). The databases always stand in Northern Virginia:

| run | runner | ping to AWS, ms |
|---|---|--:|
| [2026-12-06](https://github.com/krm-demo/ai-benchmarks/actions/runs/47711756319) (1 000 orders) | Azure East US 2, Virginia | 5–16 |
| [2026-12-07](https://github.com/krm-demo/ai-benchmarks/actions/runs/47731741070) | Azure Central US, Iowa | 24–43 |
| [2026-12-07](https://github.com/krm-demo/ai-benchmarks/actions/runs/47753846452) | Azure West US 3, Arizona | 56–66 |
| [2026-12-28](https://github.com/krm-demo/ai-benchmarks/actions/runs/52305879391) | Azure West US, California | 65–77 |
| [2026-12-28](https://github.com/krm-demo/ai-benchmarks/actions/runs/52286906936), Google only | **AWS** us-west-2, Oregon | — |

GitHub runs Linux jobs [in Azure and in AWS](https://docs.github.com/en/actions/concepts/runners/github-hosted-runners). So no cloud
is at home here, and a storage in Azure would be next to the runner only when the regions happen to match. Compare the
lines *above the ping*, never the raw milliseconds of two runs.

What grows with the distance is the number of trips. One operation takes:

| | create | load | update | delete | search | take |
|---|--:|--:|--:|--:|--:|--:|
| Aurora PostgreSQL | 1 | 1 | 1 | 1 | 1 | 1 |
| Aurora MySQL | 1 | 1 | 1 | 1 | 1 | 3 |
| DynamoDB, MongoDB Atlas | 1 | 1 | 1 | 1 | 1 | 1 |
| Firestore | 1 | 1 | 2 | 1 | 1 | 1 |
| Spanner | 1 | 1 | 2 | 2 | 1 | 2 |
| S3, S3 Express | 2 | 1 | 2 | 1 | — | 2 |

**The second trip of a write to S3 is the client's.** The AWS SDK for Java with its Apache HTTP client sends
`Expect: 100-continue` with every `PUT` and waits for the answer before it sends the body. A create in S3 Express took 17, 53, 118 and 143 ms
at a ping of 7, 25, 59 and 70 ms: twice the ping and about 3 ms. `ApacheHttpClient.builder().expectContinueEnabled(false)`, together
with the same setting of `S3Configuration`, should save that trip. **Not tried yet**: a candidate for the next run.

## Taking orders: a table as a queue

A poller is a worker that comes to the table again and again: give me the next orders. The difficulty is that all of
them want the same ones.

- `SELECT`, then `UPDATE` "taken": two pollers read the same orders, and an order is carried out twice.
- `SELECT … FOR UPDATE`: nobody gets an order twice, but every poller waits for the one before it.
- `SELECT … FOR UPDATE SKIP LOCKED`: a poller steps over the rows that another one holds and takes the next ones.

This is the statement of the benchmark in PostgreSQL:

```sql
WITH next AS (SELECT id AS next_id FROM orders ORDER BY id LIMIT 10 FOR UPDATE SKIP LOCKED)
DELETE FROM orders USING next WHERE id = next_id
RETURNING *;
```

**The race.** The greatest demand there can be on a queue: every order of the full table is ready, and all pollers start at the
same moment, each with its own connection from a pool that was opened before. `PollerRace` runs it and is the same for every
storage; how a storage hands out its orders is a record of the sealed interface `OrderPoller`:

```java
sealed interface OrderPoller {
    Session open(int me, int all);                      // poller number me of all, with its connection

    interface Session extends AutoCloseable {
        List<Order> poll(int batch, Tally tally);       // takes the next orders, batch at most
    }

    record Postgres(DataSource pool, JsonMapper json, Locking locking) implements OrderPoller { … }
    record SqlTransaction(DataSource pool, SqlDialect dialect, JsonMapper json, Locking locking) implements OrderPoller { … }
    record Mongo(…) … record DynamoDb(…) … record S3(…) … record Spanner(…)
}
```

| storage | how a poller takes orders | orders per poll | round trips per poll |
|---|---|--:|--:|
| PostgreSQL | `SELECT … ORDER BY id LIMIT 10 FOR UPDATE SKIP LOCKED` inside a `DELETE … RETURNING` | 10 | 1 |
| MySQL, H2 | the same `SELECT`, then `DELETE`, then the commit: they have no `DELETE … RETURNING` | 10 | 3 |
| MongoDB, Firestore | `findOneAndDelete`; there is no such call for several documents | 1 | 1 |
| DynamoDB | a `Scan` for the keys, then `DeleteItem` with `attribute_exists(id)`, which returns the item | 1 | 1 |
| S3, S3 Express | a `LIST` for the keys, then `GET`, then `DELETE` with `If-Match` | 1 | 2 |
| Spanner | a read for the ids, then `DELETE … THEN RETURN` of ten of them, then the commit | up to 10 | 2 |

- **To take is to delete.** The delete returns the order, or says that another poller was faster, in one atomic step.
  That needs no new status, column or index in any storage, S3 can take part, and the orders have to be deleted at
  the end of a run anyway. A queue that must survive the death of a worker would mark the order with a lease instead
  and delete it when the work is done: one more write of the same kind.
- **Ten orders per poll** at most (`-Dbench.poll.batch`): what Amazon SQS allows in one receive. Where the
  storage can give only one at a time, that is what is measured.
- **`SKIP LOCKED` against waiting.** The SQL targets run the race twice, on a table filled again: with `SKIP LOCKED`, and
  with a plain `FOR UPDATE`, where each poller waits for the rows of the one before it. The other storages run it once, because
  they are billed by the request.
- **Without `SKIP LOCKED`** (DynamoDB, S3, Spanner) pollers that all began at the same end would mostly refuse each
  other. So each begins with its own share of the table (a segment of the scan, a remainder of a hash), and when that is
  empty it helps with the rest. Spanner has a plain `FOR UPDATE`, but no `SKIP LOCKED`.
- **Oldest first** in PostgreSQL, MySQL, H2 and MongoDB. Not in DynamoDB, which spreads its keys by their hash, nor in the shares of S3
  and Spanner, nor in Firestore, which has no index on `_id` by itself.
- **How many pollers**: the most threads that suit the target (32 locally, 64 to 256 in the cloud). Before them one poller
  alone takes a tenth of the table, for 3 seconds at most: the measure for the speedup.
- **The proof.** Every order must be taken exactly once: a ledger of all ids finds an order that was handed out twice, and one
  that nobody got when the storage says that it is empty. Either fails the test. A race that is not over after two minutes
  is stopped and reported as slow, not as wrong.

It found something on its first run: in DynamoDB Local a plain `DeleteItem` that returns the old item gave the same
order to two pollers (20 of 1 000). With the condition `attribute_exists(id)` it does not. Whether the real DynamoDB needs the
condition was not tried; the benchmark always sends it.

**In the cloud** (the [full run of 2026-12-28](https://github.com/krm-demo/ai-benchmarks/actions/runs/52305879391), 10 000 orders):

| target | pollers | one alone, orders/s | all, orders/s | empty in |
|---|--:|--:|--:|--:|
| aurora-postgres | 128 | 147 | 1,607 | 5.9 s |
| aurora-postgres, waiting | 128 | 147 | 789 | 12 s |
| aurora-mysql | 64 | 47 | 2,361 | 4.2 s |
| aurora-mysql, waiting | 64 | 48 | 71 | stopped at 129 s with 9,210 taken |
| dynamodb | 256 | 14 | 2,862 | 3.5 s |
| mongodb-atlas | 100 | 14 | 788 | 13 s |
| spanner | 100 | 72 | 509 | 19 s |
| firestore | 100 | 13 | 65 | stopped at 120 s with 7,775 taken |
| s3 | 256 | 5 | 406 | 25 s |
| s3-express | 256 | 7 | 371 | 27 s |

No order was taken twice, none was lost. In Firestore each finished request was quick (81 ms), so only about five of the hundred pollers
were at work at any moment. What held the others back was not found out.

**On the local targets** (the same run: 10 000 orders, 32 pollers, everything on the 4 vCPUs of the GitHub runner):

| target | `SKIP LOCKED`, orders/s | waiting, orders/s | gain |
|---|--:|--:|--:|
| docker-mysql | 6,693 | 3,355 | 2.0× |
| embedded-postgres | 26,042 | 20,365 | 1.3× |
| h2 | 5,010 | 1,548 | 3.2× |

embedded-mongo, one order per request: 2,725. embedded-dynamodb: 1,045, which says nothing about DynamoDB (it is SQLite
inside). PostgreSQL gains least because it holds its locks for one short statement; MySQL holds them for two round trips,
so over a network waiting costs it much more: 33 times in the table above. Take the ratios, not the digits: on another runner,
[a few hours earlier](https://github.com/krm-demo/ai-benchmarks/actions/runs/52243554068), the speeds were up to 1.7 times higher and the gains 2.3×, 1.4× and 3.5×.

**What the race does not show.**

- *A dead poller.* Here an order that was taken is gone. A real queue gives it out on lease: a column `visible_at`, an `UPDATE` in place of the
  `DELETE`, and the order comes back by itself when nobody reports it done.
- *An emptied table.* Deleted rows are only marked as dead at first, and a poller that asks for the oldest orders starts exactly
  where the dead ones lie. So a table that was full and is now empty can be slower than a new one: the *high-water mark* of
  Oracle, *bloat* in PostgreSQL. Autovacuum, `TRUNCATE`, `REINDEX` and partitions by day help. The benchmark empties its table once, in seconds, and does not
  measure this; a fair test would fill and empty it many times.
- *An even flow.* All orders are ready at the same instant on purpose. When orders have a time slot, spread them over it: 10 000 orders in
  two hours are 1.4 a second, less than one poller takes from any storage here. Random times clump, halving and golden points do not:
  [How to spread tasks over time without peaks](https://krm-demo.org/golden-frogs.en.html#s4).

**Queues proper are not targets here.** They take orders better than any table, but most of the other operations they do not have:

| | what it is | load by id | update | delete |
|---|---|---|---|---|
| Apache Kafka | an append-only log in partitions, read by consumer groups; since 4.2 also by share groups, record by record | no | no | by age |
| Amazon SQS | a queue as a service: up to ten messages a request, hidden for 30 seconds by default | no | no | what was received |
| Google Cloud Pub/Sub | the same in Google Cloud; what is not acknowledged in time comes again | no | no | acknowledge |
| PGMQ | a queue inside PostgreSQL: ordinary tables and functions, `read` uses `FOR UPDATE SKIP LOCKED` and a lease | no function for it | no function for it | by id |

A message is written once and never changed, while an order has a status that people ask for and change. They deserve a benchmark of their
own, with its own questions: messages a second, the time from sending to taking, how many come twice.

**MongoDB** stores an order as one document of the shape of the Postgres row (`_id`, `version`,
timestamps, `payload` as a sub-document), with the indexes of the Postgres migration on the
paths inside the payload. Update is one `updateOne` filtered by id *and* the expected version.

**Firestore** runs the same code. The differences: its database and its indexes exist beforehand
(`infra/google/bootstrap.sh`: Google builds an index for minutes even in an empty database, and the
workflow's account may not create one); the ping is the command `hello`, because `ping` is not among
the commands that Google lists as supported; and a write that Firestore refuses because of contention
(error 112, nothing was written) is sent again, inside its measured time. The report says how many.
And its update is the same `updateOne` *in a transaction*. Alone, `updateOne` does not refuse a stale update when several
arrive at once: on 2026-12-28 up to 16 threads of 16 were told that they had won, and one change was stored. `findOneAndUpdate`
did the same. In a transaction exactly one won in each of 20 rounds, at the price of a second request (the commit):
35 ms instead of 22 for one update from a GitHub runner (`FirestoreUpdateRaceTest`).

**Spanner** has the shape of the Postgres row too, with the order as `JSON` and stored generated columns
for the searches (`infra/google/spanner.ddl`). Create is one commit, one round trip. Update
(`WHERE id = … AND version = …`) and delete are a statement and a commit, two round trips: no faster than
twice the ping. The ids grow with time, which Google advises against in Spanner; at this size there is
only one split, so there is no hot spot to avoid, and the ids stay the same as everywhere.

**S3** is a key-value store without indexes, so it takes part in the operations by id only.
Create is a PUT with `If-None-Match: *` (fails when the key exists), update a PUT with
`If-Match: <ETag>` (S3 refuses it when the object changed: the optimistic lock, one round trip
because the target remembers the ETag of the version it last read or wrote), delete one DELETE.
The body is `{"version": n, "order": …}`; the version and the timestamps are also the object's
metadata (`x-amz-meta-*`), for a HEAD.

**Why the version is inside the body.** The ETag of S3 Standard is the MD5 of the body; metadata
does not change it. When the version was only metadata, an update that wrote the same order
again (ACTIVE → ACTIVE) kept the ETag, and a second update from the old ETag won too: two winners
in 5 of 20 rounds of the race on 2026-12-06 (an ABA problem). S3 Express was not affected: its
ETags are not the MD5 of the body. `If-Match` is an optimistic lock only when every write
changes the bytes.

## Running it

- **Locally**, the local targets only (Java 21, Maven):
  ```
  mvn test                      # 10 000 orders, about a minute
  mvn test -Dbench.orders=1000
  ```
  A cloud target takes part when its variables are set: Aurora PostgreSQL with `BENCH_PG_URL`, `BENCH_PG_USER`,
  `BENCH_PG_PASSWORD`; Aurora MySQL with `BENCH_MYSQL_URL`, `BENCH_MYSQL_USER`, `BENCH_MYSQL_PASSWORD`; DynamoDB, S3 and
  S3 Express with `BENCH_DDB_TABLE`, `BENCH_S3_BUCKET`, `BENCH_S3X_BUCKET` and AWS credentials;
  MongoDB Atlas with `BENCH_MONGO_URL`; Firestore (`BENCH_FIRESTORE_URL`) and Spanner
  (`BENCH_SPANNER_DATABASE`, the full name `projects/…/instances/…/databases/…`) with Google's Application Default
  Credentials. `mvn test` also tries the Spanner code on Google's emulator in Docker, and the Firestore way of
  working on a `mongod` in Docker, and the pollers of S3 on a small stand-in for it: tests, not targets. The first local run downloads `mongod` once
  (about 100 MB): the only local target that needs the internet, and only that once.
- **Every push** (workflow **build**): the local targets with 1 000 orders. Free.
- **The full benchmark**: Actions → **aurora-benchmark** → *Run workflow*, by hand only. It
  creates the AWS databases when they are missing (`infra/aurora-benchmark.yaml`), starts a
  stopped cluster, opens Postgres and MySQL for the runner's IP only, asks Atlas for a cluster and deletes it at the end, creates a Spanner instance and
  deletes it at the end, runs the benchmark and puts `summary.md` on the summary page of the run. A cloud that is not
  set up, or not ticked, is left out. Setup: see the [README of the repository](../README.md).
- **The databases** without the benchmark: Actions → **aurora**: `status`, `up`, `start`, `stop`,
  `down` (deletes everything with the data; type `down` into *confirm*).
- **From this machine against the same AWS stack**: `scripts/bench-aws.sh`. It opens the ports for this machine's IP and closes them
  at the end; Atlas and Google Cloud take part only in the workflow.
- **After the databases were deleted**, or from nothing: [REBUILD.md](REBUILD.md) has every step for
  AWS, Atlas and Google Cloud.

## Cost

**Not free.** Every run of the matrix with a table of 10 000 orders costs about **$0.80**: **$0.45** in AWS, **$0.08** for the Atlas cluster, **$0.07–0.16** for Firestore and **$0.09** for Spanner
([2026-12-28](https://github.com/krm-demo/ai-benchmarks/actions/runs/52305879391): $0.78, 49 minutes). Deleting the AWS stack wakes Aurora once more, about $0.06, and the stack costs
about **$8 a month** while it exists, run or not. The report of each run works out what that run
cost from the operations it made (`BenchCost`). Prices: us-east-1, on demand, 2026-12-04/06.

**Which part of the run costs what.** The report splits the cost of every target into filling the table, the matrix, the race of the
updates, the race of the pollers, the clean-up and the rest; every line, with its units and its price, is below the table and in
`results.json` (`costs`).

- DynamoDB, S3, S3 Express and Firestore bill requests, so each part has the price of its own requests.
- Aurora bills its capacity by the second, so each part has the price of its measured time, between 0.5 and 2 ACU; the 15
  idle minutes until it pauses are in *the rest*.
- MongoDB Atlas and Spanner are paid while they exist, also when the other targets have their turn. A price for each race
  would be made up, so they stay one sum.

It is an estimate, not a bill. The counters of AWS (CloudWatch) for the run of 2026-12-07 say how good it is: DynamoDB counted
124,200 write units and 38,950 read units, the same to the unit; Aurora used 0.62 and 0.64 ACU-hours, about the upper end of the range. For the run of 2026-12-28: 125,336 write
units, 64,570 read units, 0.71 and 0.86 ACU-hours. The report itself says $0.75, because it does not see two things: the minutes
of Aurora between its creation and its first use, and the orders that a DynamoDB poller reads in vain.

The race of the pollers over 10 000 orders: about $0.02 each in DynamoDB and S3, $0.01 in Firestore and Aurora MySQL, less than half a cent in Aurora PostgreSQL and S3 Express.

| what | per run (a table of 10 000, threads up to 256) | while the stack exists |
|---|--:|--:|
| Aurora Serverless v2, PostgreSQL and MySQL each: 0.5–2 ACU × (the run + 15 idle minutes until it pauses) at $0.12 per ACU-hour, I/O $0.20 per million | ~$0.03–0.10 each ($0.09 and $0.10 on 2026-12-28) | storage $0.10 per GB-month (cents) |
| the public IPv4 address of each Aurora cluster, $0.005 an hour | — | ~$3.65 a month each |
| the password of each Aurora cluster in Secrets Manager | — | $0.40 a month each |
| DynamoDB on demand: ~42 000 writes × 3 write units (table + 2 indexes) at $0.625 per million; ~65 000 read units at $0.125 per million | ~$0.09 | nothing (the benchmark deletes its items) |
| S3: ~24 500 PUTs and ~3 000 LISTs at $0.005 per 1 000, ~26 000 GET/HEADs at $0.0004 per 1 000, DELETEs free | ~$0.15 | nothing (the bucket is emptied; leftovers expire after a day) |
| S3 Express One Zone: ~24 500 PUTs and ~3 000 LISTs at $0.00113 per 1 000, GETs at $0.00003 per 1 000, $0.0032 per GB uploaded | ~$0.03 | nothing (the same) |
| MongoDB Atlas M10 (3 nodes, 2 vCPU, 2 GB, AWS us-east-1) at $0.08 an hour, billed by the hour: created at the start of the job, deleted at its end (`.github/actions/atlas`), the job takes about an hour | ~$0.08–0.16 | nothing (no cluster between runs) |
| Firestore Enterprise: ~150 000 write units of 1 KiB at $0.26 per million (an order and its four index entries are five); 0.6–2.4 million read units of 4 KiB at $0.05 per million, most of them for the newest order of every user, which reads the whole table | ~$0.07–0.16 | nothing (the benchmark deletes its orders; an empty database is free) |
| Spanner Standard, 100 processing units at $0.09 an hour, one hour at least: created just before the tests, deleted after them (`.github/actions/google-cloud`) | ~$0.09–0.18 | nothing (no instance between runs) |
| data out of AWS to the runner: some tens of MB | ~$0 (first 100 GB a month are free) | — |

Most of it is the cells of many threads (each operation 20 × K times) and the PUTs of S3:
a shorter ladder (`-Dbench.threads`) or the `orders` input 1 000 costs less. The full matrix
(the ladder 1, 2, 4 … 256 on two sizes) cost $0.64 on 2026-12-07 for the five AWS targets alone, before the pollers. The workflow **aurora** → `down` deletes the stack and with it the monthly part; the workflow **atlas** → `status` / `down` shows and deletes an Atlas cluster that a broken run left behind (the next run deletes it too).

**When to run it.** The same code against the same AWS services gives about the same numbers
(only the runner's distance to AWS moves *ping*, and every cloud line with it). Run it again
when something changes: the code, the region, the capacity settings, an AWS release.

## Who gets in, and who does not (yet)

The same rule as in the [article](https://krm-demo.org/crud-benchmark.en.html). A cloud storage may take part when it
meets all six conditions:

1. **Managed.** It is a service: there is no server of ours to install and look after.
2. **Reachable.** A GitHub runner gets to it over the internet.
3. **Cheap.** A run costs cents, and between runs the storage costs little or can be deleted.
4. **Refuses a stale update itself.** The condition on the version travels with the write (the race checks it).
   Firestore passes only with its update in a transaction (see **Firestore** above).
5. **Open to publishing.** Its terms of use let us show the numbers.
6. **Adds a comparison.** It is a new kind of storage, another engine or storage class of a kind that is already here, or
   a direct rival from another cloud.

The local targets are not under this rule: each is the twin of a cloud one, and H2 is the simplest SQL database inside
the JVM.

| in | what it adds (condition 6) |
|---|---|
| Aurora PostgreSQL | the relational database, the one this benchmark began with |
| Aurora MySQL | another engine of that kind |
| DynamoDB | a new kind: key-value, billed per request |
| S3 | a new kind: objects by key |
| S3 Express One Zone | another storage class of that kind |
| MongoDB Atlas | a new kind: documents with a query language of their own |
| Firestore | Google's direct rival to DynamoDB, with the protocol of MongoDB |
| Spanner | a new kind: SQL over data spread over many machines |

| does not pass | condition |
|---|---|
| Amazon DocumentDB | 2: reachable only from inside a VPC |
| Oracle Database | 5: its terms do not let us publish the results, neither Oracle's own nor those for Oracle in Amazon RDS |
| Microsoft SQL Server on a server of our own | 1; and 5: its licence asks for Microsoft's approval before results are published |
| Apache Cassandra, Apache Ignite | 1: programs for one's own servers. Ignite as a service (GridGain Nebula) fails 3: about $2 an hour |

| passes, but is not here yet | |
|---|---|
| Cloud SQL for PostgreSQL | Google's plain counterpart of Aurora PostgreSQL, see below |
| Azure Cosmos DB | Microsoft's rival to DynamoDB |
| Azure SQL Database | SQL Server as a service |
| Azure Database for PostgreSQL, Azure Blob Storage | Microsoft's counterparts of Aurora PostgreSQL and S3 |
| Amazon Keyspaces | Cassandra as a service |
| Google AlloyDB Express | the closest rival to Aurora PostgreSQL, still a preview |
| Google Cloud Storage | a rival to S3, but it takes about one write a second to the same object: the race would measure that limit |

**Google against Amazon.** In this run Google's two are behind on updates and on the queue. The reasons are the second trip of their
transactions, the smallest size of Spanner (a tenth of a node) and the way they hand out orders (Spanner has no `SKIP LOCKED`; why so few pollers of Firestore
were at work at once was not found out). It is not the distance: the ping of
Firestore is the shortest of all. Reads are on a par, and the heavy query over the whole table is fastest in Firestore. They are also not direct
counterparts of Aurora.

**Cloud SQL for PostgreSQL** would run the code of `aurora-postgres` unchanged, with the same number of trips, so from afar the numbers
should be close. Not identical: Aurora keeps the upper half of PostgreSQL and replaces its storage, sending only the log to six copies in three zones, while Cloud SQL is an
ordinary PostgreSQL on a network disk. A forecast, not a measurement.

SQLite would be a local storage, and that place is taken by H2: H2 is Java itself, SQLite goes to its native library
through a JDBC driver.

The measurement is easy to repeat and to extend: one more target is one more class next to the others, and the
workflow runs on any GitHub account with its own cloud accounts (see the [README of the repository](../README.md)). If you
want one measured, you can do it yourself, or ask us to add it: we will gladly do it with the cloud bill of
those runs paid by whoever asks. This is not an advertisement, only a door left open.
