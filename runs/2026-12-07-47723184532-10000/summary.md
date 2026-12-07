## Что тебе снится, крейсер Аврора?

CRUD on `Order`, 10 orders per user: **one thread** on 500 orders, **in parallel** on 10,000 orders, **the race** of 20 × 16 updates. Cloud region: us-east-1. Written by `CrudBenchmarkTest` at 2026-12-07T01:00:57Z.

### 1. One thread: median (p50) of one operation, ms

Lower is better. *local*: on the runner, for tests and games only. *cloud*: the managed service, over the network from the GitHub runner.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.104 | 0.155 | 0.647 | 0.352 | 0.511 | 71.837 | 69.006 | 72.685 | 80.556 | 68.044 |
| create | 0.466 | 0.337 | 1.405 | 0.535 | 1.224 | 73.926 | 74.959 | 74.264 | 174.413 | 139.079 |
| load by id | 0.319 | 0.239 | 0.487 | 0.493 | 0.466 | 71.956 | 69.305 | 71.992 | 90.850 | 73.365 |
| update (version check) | 0.258 | 0.304 | 1.138 | 0.521 | 1.101 | 73.794 | 84.699 | 73.978 | 171.855 | 143.251 |
| search: lookup(user, type) | 0.237 | 0.263 | 1.530 | 0.500 | 0.550 | 71.976 | 72.687 | 73.544 | — | — |
| search: orders of a user | 0.927 | 0.662 | 1.468 | 0.765 | 0.704 | 72.218 | 72.882 | 73.352 | — | — |
| search: active orders of a user | 0.415 | 0.432 | 1.176 | 0.589 | 0.593 | 72.087 | 72.781 | 72.698 | — | — |
| search: orders of a DDA account | 0.898 | 0.670 | 1.434 | 0.776 | 0.691 | 72.179 | 72.822 | 73.399 | — | — |
| search: newest order per user | 4.445 | 1.367 | — | 1.952 | 1.699 | 73.094 | 73.581 | — | — | — |
| delete | 0.093 | 0.121 | 0.490 | 0.289 | 0.950 | 73.250 | 84.735 | 73.399 | 84.718 | 71.514 |

— : the target has no such query (DynamoDB has neither `DISTINCT ON` nor window functions; S3 and S3 Express have no search at all: they store and return objects by key).

### 2. In parallel: operations per second

Higher is better. Every step (all creates, then all loads, …) by all threads of the target at once, each thread with its own users and its own connection. One GitHub runner (4 vCPUs) makes the load: for the cloud targets this is the ceiling of *runner + network + database*, not of the database.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| *threads* | *8* | *16* | *8* | *16* | *16* | *64* | *50* | *100* | *100* | *100* |
| create | 13,173 | 10,226 | 2,140 | 6,288 | 3,524 | 800 | 613 | 1,265 | 571 | 662 |
| load by id | 21,485 | 16,400 | 6,457 | 6,870 | 8,433 | 887 | 691 | 1,323 | 1,042 | 1,378 |
| update (version check) | 17,005 | 11,588 | 2,569 | 6,730 | 4,473 | 804 | 620 | 1,329 | 540 | 696 |
| search: lookup(user, type) | 14,077 | 10,384 | 2,227 | 5,411 | 5,766 | 790 | 690 | 678 | — | — |
| search: orders of a user | 4,301 | 353 | 2,107 | 3,406 | 4,121 | 846 | 688 | 1,207 | — | — |
| search: active orders of a user | 10,302 | 2,738 | 2,098 | 6,732 | 5,331 | 882 | 682 | 986 | — | — |
| search: orders of a DDA account | 5,404 | 356 | 2,399 | 4,442 | 3,969 | 887 | 685 | 1,272 | — | — |
| delete | 47,062 | 35,977 | 3,863 | 15,274 | 4,446 | 827 | 627 | 1,352 | 1,086 | 1,193 |

#### Latency under that load: p50 / p99, ms

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| *threads* | *8* | *16* | *8* | *16* | *16* | *64* | *50* | *100* | *100* | *100* |
| create | 0.2 / 8.4 | 1.2 / 6.8 | 3.3 / 11.5 | 1.8 / 9.0 | 4.1 / 9.7 | 71.7 / 137.3 | 78.8 / 108.8 | 70.6 / 212.1 | 159.1 / 319.0 | 137.6 / 387.6 |
| load by id | 0.1 / 6.2 | 0.8 / 3.7 | 1.2 / 1.7 | 1.6 / 7.1 | 1.7 / 4.9 | 65.8 / 77.0 | 64.8 / 74.6 | 68.5 / 78.8 | 90.8 / 141.7 | 70.3 / 76.3 |
| update (version check) | 0.2 / 6.2 | 1.1 / 4.5 | 3.0 / 5.7 | 2.0 / 7.7 | 3.4 / 6.7 | 71.5 / 108.9 | 78.2 / 116.3 | 70.4 / 79.1 | 176.7 / 296.9 | 137.5 / 149.3 |
| search: lookup(user, type) | 0.1 / 8.3 | 0.9 / 5.3 | 3.4 / 7.4 | 1.7 / 15.9 | 2.3 / 7.1 | 66.1 / 152.0 | 64.9 / 123.7 | 73.8 / 151.6 | — | — |
| search: orders of a user | 0.6 / 7.7 | 41.7 / 62.3 | 3.4 / 8.5 | 4.0 / 13.1 | 3.1 / 18.9 | 66.2 / 83.6 | 65.0 / 72.6 | 73.0 / 105.1 | — | — |
| search: active orders of a user | 0.2 / 9.3 | 3.3 / 16.4 | 3.4 / 7.5 | 1.9 / 12.1 | 2.6 / 6.7 | 66.0 / 76.5 | 64.9 / 85.4 | 70.0 / 81.6 | — | — |
| search: orders of a DDA account | 0.5 / 8.7 | 42.2 / 73.0 | 3.2 / 6.1 | 2.7 / 11.0 | 3.5 / 9.2 | 66.2 / 75.8 | 65.2 / 72.7 | 71.7 / 98.0 | — | — |
| delete | 0.1 / 3.1 | 0.3 / 1.9 | 2.0 / 2.8 | 0.9 / 2.3 | 3.3 / 7.5 | 69.4 / 110.7 | 77.3 / 102.1 | 70.0 / 80.9 | 86.6 / 144.4 | 69.7 / 341.0 |

### 3. The race: 16 threads update the same order from the same version

Exactly one update may win a round, and the stored version must grow by exactly one. A check of the optimistic lock, not a measurement: the test fails when it does not hold.

| target | rounds with one winner | the others were refused with | |
|---|--:|---|---|
| h2 | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| embedded-postgres | 20 of 20 | `OptimisticLockingFailureException` × 300 | ✅ |
| embedded-dynamodb | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| embedded-mongo | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| docker-mysql | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| aurora-postgres | 20 of 20 | `OptimisticLockingFailureException` × 300 | ✅ |
| aurora-mysql | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| dynamodb | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| s3 | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| s3-express | 20 of 20 | `IllegalStateException` × 300 | ✅ |

<details><summary>What was measured and how to read it</summary>

**The scenario**, the same on every target, in phases 1 and 2:
0. *ping* (phase 1 only): the cheapest request (`SELECT 1`; in DynamoDB a read of a key that does not
   exist; in S3 and S3 Express a HEAD of a key that does not exist; in MongoDB the `ping` command):
   the round trip alone. Every other line minus *ping* is the database itself;
1. *create*: N new orders, ten per user, of random types;
2. *load by id*: each of them;
3. *update (version check)*: each of them, with optimistic locking (the stored version must match);
4. per user (not on S3): *lookup(user, type)* (the newest order of a type that is not cancelled),
   *orders of a user*, *active orders of a user*, *orders of a DDA account*;
5. *newest order per user* (phase 1 only): one query over all users, ten times: `DISTINCT ON` in
   Postgres, `ROW_NUMBER() OVER (PARTITION BY …)` in H2 and MySQL, which have no `DISTINCT ON`,
   `$sort` + `$group` with `$first` in MongoDB;
6. *delete*: each of them.

**Phase 1, one thread**: one operation at a time, the latency of a single request.
**Phase 2, in parallel**: each step by all threads of the target at once; *ops/s* is the count
divided by the time on the clock from the first to the last operation of the step. The threads
suit the target: 8–16 for the local ones (they share the runner's 4 vCPUs with the test), 64 for
Aurora PostgreSQL and MongoDB Atlas, 50 for Aurora MySQL (it allows about a hundred connections at
2 ACU), 100 for DynamoDB, S3 and S3 Express (only the network limits them). Each thread has its own
connection: a JDBC pool of that size, the driver's pool (MongoDB), the SDK's HTTP pool.
**Phase 3, the race**: a new order, then all threads at the same moment update it from version 1.

**S3** stores each order as one JSON object (`orders/<id>.json`): `{"version": n, "order": …}`,
the version and the timestamps also in its metadata. The version has to be *in the body*:
the ETag of S3 Standard is the MD5 of the body, and an update that writes the same order
again (ACTIVE → ACTIVE) would keep the ETag, so a second update from that ETag would win
too. The race of this benchmark found it, when the version was only metadata. *create* is a PUT with `If-None-Match: *`, *update* a PUT with
`If-Match: <ETag>` (S3 itself refuses it when the object changed: the optimistic lock),
*delete* one DELETE (S3 answers the same whether the key was there or not). Every
request is HTTPS to the S3 endpoint, and the SDK adds a checksum to every PUT.
**S3 Express** is the same code on a directory bucket in one availability zone: the
same requests, to a zonal endpoint, signed with a session that the SDK opens itself.

**MySQL** (Aurora MySQL; MySQL 8.0 in Docker as its local twin) has the shape of the
Postgres row: the envelope columns and the order as `JSON`. The searched paths of the
JSON are virtual generated columns with the indexes of the Postgres migration. On a
Mac, Docker runs in a VM, so the local MySQL pays a network hop that the others do not.

**MongoDB** stores each order as one document of the shape of the Postgres row
(`_id`, `version`, timestamps, `payload` as a sub-document), with the indexes of the
Postgres migration on the paths inside the payload. *update* is one `updateOne`
whose filter has both the id and the expected version (the optimistic lock).

**The columns**
- *count*: how many operations; *time, s*: on the clock (one thread: the operations added up);
- *ops/s*: count / time;
- *p50* (median): half of the operations were faster than this;
- *p95*: 95 of 100 were faster, 1 in 20 was slower; *p99*: 1 in 100 was slower;
- *max*: the slowest one, usually among the first (JIT warm-up, caches, a database waking up).

The cloud numbers include the round trip from the GitHub runner (Azure) to AWS. Where
the runner is changes from run to run, and with it *ping*: compare the cloud lines
with the *ping* of the same run. The local targets cost nothing and need no network, but
only the embedded Postgres runs the same code as Aurora (JSONB, the Flyway migrations);
H2 and DynamoDB need their own table and queries; MySQL and MongoDB keep the shape of
the Postgres row, with their own queries.

</details>

### What this run cost in AWS (estimate)

Worked out from the operations above, at us-east-1 on-demand prices of 2026-12-04 and 2026-12-06. The local targets cost nothing.

| target | what is paid | this run, $ |
|---|---|--:|
| aurora-postgres | 0.5–2 ACU × 19 min (the run, then 15 idle minutes until it pauses) at $0.12 per ACU-hour; I/O ($0.20 per million) adds a few cents at most | 0.02–0.08 |
| aurora-mysql | 0.5–2 ACU × 20 min (the run, then 15 idle minutes until it pauses) at $0.12 per ACU-hour; I/O ($0.20 per million) adds a few cents at most | 0.02–0.08 |
| dynamodb | 31,860 writes × 3 write units (table + 2 indexes) at $0.625 per million; 12,060 read units at $0.125 per million. Twice as much if an order is over 1 KB | 0.061 |
| s3 | 21,340 PUTs at $0.005 per 1 000; 11,020 GET/HEADs at $0.0004 per 1 000; DELETEs are free. PUTs are most of it: 10 000 orders ≈ $0.10 | 0.111 |
| s3-express | 21,340 PUTs at $0.00113 per 1 000; 11,020 GET/HEADs at $0.00003 per 1 000; $0.0032 per GB uploaded; DELETEs are free. About a quarter of S3 Standard | 0.024 |
| **total** | | **0.35** |

**Paid every month while the stack `aurora-benchmark` exists, with or without runs:** about $8.10 — for each of the two Aurora clusters (PostgreSQL, MySQL) its public IPv4 address ($0.005 an hour) and its password in Secrets Manager ($0.40), and Aurora storage ($0.10 per GB-month, a few cents here). DynamoDB and the two S3 buckets cost nothing idle: the benchmark deletes what it wrote. The workflow **aurora** → `down` deletes everything and stops these costs; the next run of **aurora-benchmark** creates it again (about 10 minutes).

A run of the same code against the same AWS services gives about the same numbers: run it again when something changes (the code, the region, instance sizes, an AWS release), not to see the same table twice.

### Local databases (on the runner)

#### h2

- H2 2.4.240 in memory, in the JVM of the test; its own table (columns + JSON), not the Postgres schema
- start / first connection: 0.8 s

One thread:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 500 | 0.07 | 7,258 | 0.104 | 0.162 | 0.219 | 14.132 |
| create | 500 | 0.32 | 1,553 | 0.466 | 0.917 | 1.169 | 59.490 |
| load by id | 500 | 0.23 | 2,144 | 0.319 | 0.691 | 0.907 | 55.498 |
| update (version check) | 500 | 0.14 | 3,647 | 0.258 | 0.342 | 0.472 | 4.336 |
| search: lookup(user, type) | 50 | 0.01 | 3,439 | 0.237 | 0.324 | 2.990 | 2.990 |
| search: orders of a user | 50 | 0.05 | 959 | 0.927 | 1.396 | 4.730 | 4.730 |
| search: active orders of a user | 50 | 0.02 | 2,200 | 0.415 | 0.691 | 1.816 | 1.816 |
| search: orders of a DDA account | 50 | 0.05 | 925 | 0.898 | 1.263 | 8.225 | 8.225 |
| search: newest order per user | 10 | 0.05 | 206 | 4.445 | 7.365 | 7.365 | 7.365 |
| delete | 500 | 0.05 | 9,992 | 0.093 | 0.138 | 0.170 | 1.021 |

In parallel, 8 threads:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| create | 10,000 | 0.76 | 13,173 | 0.169 | 3.196 | 8.370 | 28.399 |
| load by id | 10,000 | 0.47 | 21,485 | 0.129 | 0.200 | 6.160 | 18.419 |
| update (version check) | 10,000 | 0.59 | 17,005 | 0.158 | 3.089 | 6.210 | 16.963 |
| search: lookup(user, type) | 1,000 | 0.07 | 14,077 | 0.143 | 1.280 | 8.298 | 9.195 |
| search: orders of a user | 1,000 | 0.23 | 4,301 | 0.627 | 6.641 | 7.684 | 19.473 |
| search: active orders of a user | 1,000 | 0.10 | 10,302 | 0.237 | 3.291 | 9.315 | 12.249 |
| search: orders of a DDA account | 1,000 | 0.19 | 5,404 | 0.515 | 6.525 | 8.673 | 17.531 |
| delete | 10,000 | 0.21 | 47,062 | 0.056 | 0.083 | 3.117 | 17.255 |

#### embedded-postgres

- Zonky EmbeddedPostgres on the runner, PostgreSQL 17.6 on x86_64-pc-linux-gnu, compiled by gcc (Ubuntu 7.5.0-3ubuntu1~18.04) 7.5.0, 64-bit
- start / first connection: 2.5 s

One thread:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 500 | 0.09 | 5,643 | 0.155 | 0.238 | 0.894 | 2.275 |
| create | 500 | 0.21 | 2,432 | 0.337 | 0.826 | 1.479 | 8.450 |
| load by id | 500 | 0.15 | 3,339 | 0.239 | 0.409 | 1.328 | 8.247 |
| update (version check) | 500 | 0.17 | 2,979 | 0.304 | 0.468 | 1.024 | 2.432 |
| search: lookup(user, type) | 50 | 0.02 | 2,867 | 0.263 | 0.583 | 2.719 | 2.719 |
| search: orders of a user | 50 | 0.04 | 1,256 | 0.662 | 1.502 | 2.285 | 2.285 |
| search: active orders of a user | 50 | 0.02 | 2,058 | 0.432 | 0.754 | 1.106 | 1.106 |
| search: orders of a DDA account | 50 | 0.04 | 1,367 | 0.670 | 1.283 | 1.590 | 1.590 |
| search: newest order per user | 10 | 0.02 | 531 | 1.367 | 4.532 | 4.532 | 4.532 |
| delete | 500 | 0.07 | 7,636 | 0.121 | 0.156 | 0.369 | 0.814 |

In parallel, 16 threads:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| create | 10,000 | 0.98 | 10,226 | 1.179 | 3.836 | 6.793 | 14.510 |
| load by id | 10,000 | 0.61 | 16,400 | 0.777 | 1.479 | 3.735 | 21.041 |
| update (version check) | 10,000 | 0.86 | 11,588 | 1.143 | 3.037 | 4.510 | 8.245 |
| search: lookup(user, type) | 1,000 | 0.10 | 10,384 | 0.908 | 3.491 | 5.330 | 16.714 |
| search: orders of a user | 1,000 | 2.84 | 353 | 41.700 | 54.810 | 62.301 | 87.391 |
| search: active orders of a user | 1,000 | 0.37 | 2,738 | 3.298 | 12.116 | 16.429 | 22.427 |
| search: orders of a DDA account | 1,000 | 2.81 | 356 | 42.172 | 60.224 | 73.020 | 103.226 |
| delete | 10,000 | 0.28 | 35,977 | 0.322 | 0.735 | 1.914 | 5.637 |

#### embedded-dynamodb

- DynamoDB Local (in-process, in memory) on the runner

One thread:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 500 | 0.44 | 1,144 | 0.647 | 1.595 | 3.359 | 30.344 |
| create | 500 | 0.91 | 547 | 1.405 | 2.876 | 5.241 | 105.636 |
| load by id | 500 | 0.28 | 1,770 | 0.487 | 0.728 | 1.410 | 8.702 |
| update (version check) | 500 | 0.63 | 797 | 1.138 | 1.880 | 3.458 | 14.983 |
| search: lookup(user, type) | 50 | 0.11 | 469 | 1.530 | 2.919 | 27.996 | 27.996 |
| search: orders of a user | 50 | 0.08 | 611 | 1.468 | 2.742 | 4.176 | 4.176 |
| search: active orders of a user | 50 | 0.07 | 677 | 1.176 | 3.359 | 5.063 | 5.063 |
| search: orders of a DDA account | 50 | 0.10 | 508 | 1.434 | 6.552 | 12.321 | 12.321 |
| delete | 500 | 0.29 | 1,707 | 0.490 | 0.771 | 2.992 | 9.334 |

In parallel, 8 threads:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| create | 10,000 | 4.67 | 2,140 | 3.305 | 6.241 | 11.548 | 28.402 |
| load by id | 10,000 | 1.55 | 6,457 | 1.170 | 1.537 | 1.710 | 6.288 |
| update (version check) | 10,000 | 3.89 | 2,569 | 3.002 | 3.736 | 5.664 | 11.955 |
| search: lookup(user, type) | 1,000 | 0.45 | 2,227 | 3.441 | 4.712 | 7.372 | 10.042 |
| search: orders of a user | 1,000 | 0.47 | 2,107 | 3.415 | 6.065 | 8.488 | 9.632 |
| search: active orders of a user | 1,000 | 0.48 | 2,098 | 3.400 | 6.532 | 7.538 | 8.939 |
| search: orders of a DDA account | 1,000 | 0.42 | 2,399 | 3.204 | 4.549 | 6.130 | 9.553 |
| delete | 10,000 | 2.59 | 3,863 | 2.008 | 2.639 | 2.842 | 5.651 |

#### embedded-mongo

- mongod started by Flapdoodle on this machine, MongoDB 8.0.23, one document per order, the payload as a sub-document

One thread:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 500 | 0.19 | 2,623 | 0.352 | 0.548 | 0.607 | 1.177 |
| create | 500 | 0.32 | 1,544 | 0.535 | 1.008 | 1.769 | 17.077 |
| load by id | 500 | 0.31 | 1,599 | 0.493 | 1.057 | 2.149 | 18.852 |
| update (version check) | 500 | 0.30 | 1,678 | 0.521 | 0.906 | 2.128 | 4.773 |
| search: lookup(user, type) | 50 | 0.03 | 1,731 | 0.500 | 0.837 | 2.259 | 2.259 |
| search: orders of a user | 50 | 0.05 | 1,055 | 0.765 | 1.351 | 2.287 | 2.287 |
| search: active orders of a user | 50 | 0.03 | 1,483 | 0.589 | 1.033 | 1.241 | 1.241 |
| search: orders of a DDA account | 50 | 0.05 | 1,036 | 0.776 | 1.622 | 2.093 | 2.093 |
| search: newest order per user | 10 | 0.02 | 502 | 1.952 | 2.344 | 2.344 | 2.344 |
| delete | 500 | 0.15 | 3,354 | 0.289 | 0.356 | 0.468 | 2.767 |

In parallel, 16 threads:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| create | 10,000 | 1.59 | 6,288 | 1.752 | 6.558 | 8.960 | 26.061 |
| load by id | 10,000 | 1.46 | 6,870 | 1.627 | 6.206 | 7.056 | 20.648 |
| update (version check) | 10,000 | 1.49 | 6,730 | 1.966 | 6.401 | 7.711 | 24.358 |
| search: lookup(user, type) | 1,000 | 0.18 | 5,411 | 1.685 | 7.375 | 15.891 | 26.611 |
| search: orders of a user | 1,000 | 0.29 | 3,406 | 3.962 | 9.147 | 13.092 | 19.939 |
| search: active orders of a user | 1,000 | 0.15 | 6,732 | 1.881 | 4.957 | 12.058 | 16.408 |
| search: orders of a DDA account | 1,000 | 0.23 | 4,442 | 2.666 | 8.134 | 11.048 | 16.615 |
| delete | 10,000 | 0.65 | 15,274 | 0.943 | 1.691 | 2.303 | 12.488 |

#### docker-mysql

- MySQL in Docker (Testcontainers) on this machine, MySQL 8.0.46
- start / first connection: 17.0 s

One thread:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 500 | 0.32 | 1,564 | 0.511 | 1.432 | 2.706 | 3.505 |
| create | 500 | 0.76 | 657 | 1.224 | 3.214 | 4.769 | 10.035 |
| load by id | 500 | 0.25 | 1,995 | 0.466 | 0.664 | 0.986 | 8.592 |
| update (version check) | 500 | 0.59 | 851 | 1.101 | 1.589 | 2.713 | 3.798 |
| search: lookup(user, type) | 50 | 0.03 | 1,755 | 0.550 | 0.753 | 0.968 | 0.968 |
| search: orders of a user | 50 | 0.04 | 1,357 | 0.704 | 1.043 | 1.199 | 1.199 |
| search: active orders of a user | 50 | 0.03 | 1,641 | 0.593 | 0.784 | 0.853 | 0.853 |
| search: orders of a DDA account | 50 | 0.04 | 1,171 | 0.691 | 1.000 | 6.990 | 6.990 |
| search: newest order per user | 10 | 0.02 | 577 | 1.699 | 1.948 | 1.948 | 1.948 |
| delete | 500 | 0.52 | 965 | 0.950 | 1.328 | 2.359 | 11.568 |

In parallel, 16 threads:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| create | 10,000 | 2.84 | 3,524 | 4.141 | 7.135 | 9.705 | 110.392 |
| load by id | 10,000 | 1.19 | 8,433 | 1.661 | 3.563 | 4.944 | 25.654 |
| update (version check) | 10,000 | 2.24 | 4,473 | 3.385 | 5.202 | 6.652 | 15.714 |
| search: lookup(user, type) | 1,000 | 0.17 | 5,766 | 2.301 | 4.826 | 7.102 | 17.637 |
| search: orders of a user | 1,000 | 0.24 | 4,121 | 3.062 | 7.137 | 18.924 | 24.152 |
| search: active orders of a user | 1,000 | 0.19 | 5,331 | 2.633 | 5.099 | 6.663 | 11.374 |
| search: orders of a DDA account | 1,000 | 0.25 | 3,969 | 3.475 | 7.004 | 9.229 | 12.689 |
| delete | 10,000 | 2.25 | 4,446 | 3.314 | 5.695 | 7.475 | 19.378 |

### Cloud databases

#### aurora-postgres

- remote jdbc:postgresql://aurora-benchmark.cluster-cy5m4equeyfg.us-east-1.rds.amazonaws.com:5432/benchdb, PostgreSQL 17.6 on aarch64-unknown-linux-gnu, compiled by aarch64-unknown-linux-gnu-gcc (GCC) 10.5.0, 64-bit
- start / first connection: 12.8 s

One thread:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 500 | 35.96 | 14 | 71.837 | 72.020 | 73.551 | 80.869 |
| create | 500 | 37.23 | 13 | 73.926 | 77.405 | 83.679 | 100.442 |
| load by id | 500 | 36.09 | 14 | 71.956 | 72.255 | 79.904 | 96.418 |
| update (version check) | 500 | 37.07 | 13 | 73.794 | 74.867 | 88.332 | 99.624 |
| search: lookup(user, type) | 50 | 3.61 | 14 | 71.976 | 74.293 | 75.274 | 75.274 |
| search: orders of a user | 50 | 3.61 | 14 | 72.218 | 72.638 | 73.113 | 73.113 |
| search: active orders of a user | 50 | 3.61 | 14 | 72.087 | 72.300 | 72.574 | 72.574 |
| search: orders of a DDA account | 50 | 3.61 | 14 | 72.179 | 72.482 | 72.764 | 72.764 |
| search: newest order per user | 10 | 0.73 | 14 | 73.094 | 73.193 | 73.193 | 73.193 |
| delete | 500 | 36.72 | 14 | 73.250 | 74.169 | 78.755 | 84.768 |

In parallel, 64 threads:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| create | 10,000 | 12.50 | 800 | 71.707 | 90.782 | 137.315 | 171.727 |
| load by id | 10,000 | 11.27 | 887 | 65.796 | 71.394 | 76.964 | 153.338 |
| update (version check) | 10,000 | 12.44 | 804 | 71.529 | 91.293 | 108.931 | 233.460 |
| search: lookup(user, type) | 1,000 | 1.27 | 790 | 66.114 | 104.009 | 152.005 | 157.731 |
| search: orders of a user | 1,000 | 1.18 | 846 | 66.217 | 73.971 | 83.579 | 87.105 |
| search: active orders of a user | 1,000 | 1.13 | 882 | 66.044 | 71.998 | 76.468 | 88.874 |
| search: orders of a DDA account | 1,000 | 1.13 | 887 | 66.236 | 72.140 | 75.767 | 83.751 |
| delete | 10,000 | 12.10 | 827 | 69.448 | 90.375 | 110.686 | 161.704 |

#### aurora-mysql

- remote jdbc:mysql://aurora-benchmark-mysql.cluster-cy5m4equeyfg.us-east-1.rds.amazonaws.com:3306/benchdb, MySQL 8.0.42 (Aurora MySQL 3.10.3)
- start / first connection: 14.1 s

One thread:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 500 | 34.52 | 14 | 69.006 | 69.149 | 69.924 | 75.762 |
| create | 500 | 37.95 | 13 | 74.959 | 81.553 | 84.971 | 89.933 |
| load by id | 500 | 35.40 | 14 | 69.305 | 72.699 | 99.967 | 100.590 |
| update (version check) | 500 | 41.76 | 12 | 84.699 | 87.760 | 99.699 | 117.465 |
| search: lookup(user, type) | 50 | 3.64 | 14 | 72.687 | 72.851 | 73.983 | 73.983 |
| search: orders of a user | 50 | 3.66 | 14 | 72.882 | 73.067 | 85.779 | 85.779 |
| search: active orders of a user | 50 | 3.65 | 14 | 72.781 | 73.073 | 78.980 | 78.980 |
| search: orders of a DDA account | 50 | 3.65 | 14 | 72.822 | 73.041 | 77.816 | 77.816 |
| search: newest order per user | 10 | 0.74 | 14 | 73.581 | 73.769 | 73.769 | 73.769 |
| delete | 500 | 41.73 | 12 | 84.735 | 86.140 | 98.161 | 106.030 |

In parallel, 50 threads:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| create | 10,000 | 16.33 | 613 | 78.797 | 88.370 | 108.775 | 153.627 |
| load by id | 10,000 | 14.47 | 691 | 64.823 | 71.095 | 74.568 | 132.477 |
| update (version check) | 10,000 | 16.13 | 620 | 78.241 | 90.608 | 116.302 | 147.454 |
| search: lookup(user, type) | 1,000 | 1.45 | 690 | 64.921 | 71.203 | 123.669 | 124.298 |
| search: orders of a user | 1,000 | 1.45 | 688 | 64.974 | 70.966 | 72.582 | 73.236 |
| search: active orders of a user | 1,000 | 1.47 | 682 | 64.948 | 72.359 | 85.419 | 99.114 |
| search: orders of a DDA account | 1,000 | 1.46 | 685 | 65.160 | 71.216 | 72.665 | 79.612 |
| delete | 10,000 | 15.95 | 627 | 77.250 | 84.785 | 102.056 | 437.575 |

#### dynamodb

- table aurora-benchmark in us-east-1, on demand

One thread:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 500 | 37.52 | 13 | 72.685 | 74.078 | 89.663 | 701.036 |
| create | 500 | 37.86 | 13 | 74.264 | 75.442 | 88.090 | 670.752 |
| load by id | 500 | 36.20 | 14 | 71.992 | 73.234 | 91.317 | 103.245 |
| update (version check) | 500 | 37.05 | 13 | 73.978 | 74.782 | 78.352 | 93.005 |
| search: lookup(user, type) | 50 | 3.99 | 13 | 73.544 | 74.741 | 385.467 | 385.467 |
| search: orders of a user | 50 | 3.69 | 14 | 73.352 | 74.522 | 93.641 | 93.641 |
| search: active orders of a user | 50 | 3.65 | 14 | 72.698 | 74.190 | 82.003 | 82.003 |
| search: orders of a DDA account | 50 | 3.70 | 14 | 73.399 | 75.256 | 90.374 | 90.374 |
| delete | 500 | 36.72 | 14 | 73.399 | 74.068 | 75.330 | 94.599 |

In parallel, 100 threads:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| create | 10,000 | 7.91 | 1,265 | 70.631 | 76.391 | 212.064 | 567.095 |
| load by id | 10,000 | 7.56 | 1,323 | 68.542 | 73.881 | 78.752 | 600.075 |
| update (version check) | 10,000 | 7.53 | 1,329 | 70.393 | 75.867 | 79.120 | 426.137 |
| search: lookup(user, type) | 1,000 | 1.48 | 678 | 73.757 | 134.505 | 151.551 | 705.855 |
| search: orders of a user | 1,000 | 0.83 | 1,207 | 73.017 | 93.849 | 105.104 | 114.741 |
| search: active orders of a user | 1,000 | 1.01 | 986 | 70.027 | 75.615 | 81.650 | 370.922 |
| search: orders of a DDA account | 1,000 | 0.79 | 1,272 | 71.718 | 86.280 | 97.952 | 116.526 |
| delete | 10,000 | 7.39 | 1,352 | 69.976 | 75.426 | 80.929 | 374.056 |

#### s3

- bucket aurora-benchmark-560574854768-us-east-1 in us-east-1 (S3 Standard), one JSON object per order; no search

One thread:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 500 | 41.01 | 12 | 80.556 | 85.214 | 126.697 | 337.337 |
| create | 500 | 87.33 | 6 | 174.413 | 182.366 | 222.258 | 391.599 |
| load by id | 500 | 46.32 | 11 | 90.850 | 99.752 | 138.002 | 272.381 |
| update (version check) | 500 | 88.11 | 6 | 171.855 | 191.648 | 244.901 | 355.973 |
| delete | 500 | 43.50 | 11 | 84.718 | 91.626 | 123.861 | 284.392 |

In parallel, 100 threads:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| create | 10,000 | 17.50 | 571 | 159.081 | 172.641 | 318.997 | 1268.626 |
| load by id | 10,000 | 9.59 | 1,042 | 90.756 | 100.209 | 141.707 | 285.989 |
| update (version check) | 10,000 | 18.53 | 540 | 176.698 | 194.004 | 296.915 | 354.142 |
| delete | 10,000 | 9.21 | 1,086 | 86.571 | 94.197 | 144.419 | 250.991 |

#### s3-express

- bucket aurora-benchmark-560574854768--use1-az4--x-s3 in us-east-1 (S3 Express One Zone, one availability zone), one JSON object per order; no search

One thread:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 500 | 34.37 | 15 | 68.044 | 69.017 | 70.265 | 364.811 |
| create | 500 | 69.68 | 7 | 139.079 | 141.256 | 143.278 | 320.903 |
| load by id | 500 | 36.71 | 14 | 73.365 | 74.055 | 75.405 | 79.755 |
| update (version check) | 500 | 71.85 | 7 | 143.251 | 144.520 | 145.874 | 309.349 |
| delete | 500 | 35.64 | 14 | 71.514 | 73.429 | 74.215 | 79.512 |

In parallel, 100 threads:

| operation | count | time, s | ops/s | p50, ms | p95, ms | p99, ms | max, ms |
|---|--:|--:|--:|--:|--:|--:|--:|
| create | 10,000 | 15.10 | 662 | 137.634 | 149.915 | 387.633 | 690.853 |
| load by id | 10,000 | 7.26 | 1,378 | 70.327 | 75.751 | 76.295 | 97.995 |
| update (version check) | 10,000 | 14.36 | 696 | 137.481 | 148.346 | 149.293 | 166.975 |
| delete | 10,000 | 8.38 | 1,193 | 69.730 | 76.197 | 341.048 | 403.483 |

