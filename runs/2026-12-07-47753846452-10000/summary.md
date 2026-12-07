## Что тебе снится, крейсер Аврора?

CRUD on `Order` (10 orders per user) as a matrix of **table size × threads**: tables of 10,000 orders, threads 1, 4, 16, 64, 256 (as many as suit the target), each operation 100–5,120 times per cell; then **the race** of 20 × 16 updates. Cloud region: us-east-1. Written by `CrudBenchmarkTest` at 2026-12-07T06:40:31Z.

### 1. Latency: one thread, median (p50) of one operation, ms

Lower is better. The largest table of each target, K = 1. *local*: on the runner, for tests and games only. *cloud*: the managed service, over the network from the GitHub runner.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express | cloud: mongodb-atlas |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.013 | 0.059 | 0.155 | 0.125 | 0.158 | 56.131 | 60.563 | 58.970 | 66.127 | 58.810 | 56.794 |
| create | 0.059 | 0.194 | 0.523 | 0.247 | 0.716 | 57.948 | 64.778 | 60.126 | 142.449 | 118.300 | 59.437 |
| load by id | 0.055 | 0.141 | 0.221 | 0.249 | 0.259 | 56.308 | 60.343 | 58.454 | 80.995 | 61.059 | 56.975 |
| update (version check) | 0.088 | 0.222 | 0.615 | 0.358 | 0.848 | 58.056 | 74.030 | 60.340 | 155.527 | 118.312 | 59.599 |
| search: lookup(user, type) | 0.080 | 0.174 | 0.803 | 0.336 | 0.484 | 55.996 | 63.951 | 59.808 | — | — | 57.257 |
| search: orders of a user | 0.267 | 0.273 | 0.782 | 0.501 | 0.473 | 56.562 | 63.004 | 59.667 | — | — | 57.414 |
| search: active orders of a user | 0.217 | 0.278 | 0.625 | 0.514 | 0.488 | 56.382 | 63.009 | 59.922 | — | — | 57.385 |
| search: orders of a DDA account | 0.200 | 0.248 | 0.543 | 0.489 | 0.471 | 56.203 | 64.234 | 59.810 | — | — | 57.382 |
| search: newest order per user | 10.989 | 11.048 | — | 27.069 | 20.948 | 101.247 | 82.899 | — | — | — | 150.213 |
| delete | 0.044 | 0.074 | 0.277 | 0.210 | 0.639 | 57.410 | 64.884 | 59.889 | 76.610 | 60.108 | 59.447 |

— : the target has no such query (DynamoDB has neither `DISTINCT ON` nor window functions; S3 and S3 Express have no search at all: they store and return objects by key).

#### The same above the ping: what the database itself adds, ms

p50 of the operation minus p50 of *ping* of the same cell: the round trip taken out. Different runs see different networks; this line compares across them.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express | cloud: mongodb-atlas |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| create | +0.0 | +0.1 | +0.4 | +0.1 | +0.6 | +1.8 | +4.2 | +1.2 | +76.3 | +59.5 | +2.6 |
| load by id | +0.0 | +0.1 | +0.1 | +0.1 | +0.1 | +0.2 | -0.2 | -0.5 | +14.9 | +2.2 | +0.2 |
| update (version check) | +0.1 | +0.2 | +0.5 | +0.2 | +0.7 | +1.9 | +13.5 | +1.4 | +89.4 | +59.5 | +2.8 |
| search: lookup(user, type) | +0.1 | +0.1 | +0.6 | +0.2 | +0.3 | -0.1 | +3.4 | +0.8 | — | — | +0.5 |
| search: orders of a user | +0.3 | +0.2 | +0.6 | +0.4 | +0.3 | +0.4 | +2.4 | +0.7 | — | — | +0.6 |
| search: active orders of a user | +0.2 | +0.2 | +0.5 | +0.4 | +0.3 | +0.3 | +2.4 | +1.0 | — | — | +0.6 |
| search: orders of a DDA account | +0.2 | +0.2 | +0.4 | +0.4 | +0.3 | +0.1 | +3.7 | +0.8 | — | — | +0.6 |
| search: newest order per user | +11.0 | +11.0 | — | +26.9 | +20.8 | +45.1 | +22.3 | — | — | — | +93.4 |
| delete | +0.0 | +0.0 | +0.1 | +0.1 | +0.5 | +1.3 | +4.3 | +0.9 | +10.5 | +1.3 | +2.7 |

### 2. Throughput: the most operations per second, at how many threads, and the speedup

Higher is better. The largest table of each target; *ops/s @K (S×)*: the best cell of the row, its threads K, and its speedup S = ops/s(K) ÷ ops/s(1). S close to K: the target served the threads in parallel as if each were alone. The *ping* row is the ceiling that the network alone allows.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express | cloud: mongodb-atlas |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 123,262 @16 (2×) | 51,617 @32 (4×) | 12,852 @16 (2×) | 12,245 @32 (2×) | 20,440 @32 (3×) | 2,132 @128 (120×) | 934 @64 (57×) | 3,694 @256 (220×) | 3,046 @256 (205×) | 2,232 @256 (131×) | 1,759 @100 (100×) |
| create | 20,585 @32 (2×) | 13,556 @16 (3×) | 3,284 @32 (2×) | 7,273 @32 (2×) | 6,764 @32 (5×) | 1,543 @128 (91×) | 836 @64 (55×) | 3,904 @256 (235×) | 1,687 @256 (246×) | 2,017 @256 (239×) | 1,469 @100 (87×) |
| load by id | 38,489 @32 (3×) | 21,206 @32 (3×) | 9,484 @32 (2×) | 7,268 @32 (2×) | 14,200 @32 (4×) | 2,197 @128 (125×) | 969 @64 (59×) | 4,189 @256 (246×) | 2,994 @256 (246×) | 3,619 @256 (221×) | 1,762 @100 (101×) |
| update (version check) | 19,888 @32 (3×) | 12,940 @32 (3×) | 3,704 @32 (2×) | 6,050 @32 (2×) | 7,118 @32 (8×) | 1,425 @128 (84×) | 842 @64 (60×) | 3,882 @256 (236×) | 1,574 @256 (248×) | 2,015 @256 (239×) | 1,281 @100 (76×) |
| search: lookup(user, type) | 35,556 @32 (4×) | 18,519 @32 (4×) | 3,584 @16 (3×) | 7,621 @32 (3×) | 9,396 @16 (5×) | 2,133 @128 (121×) | 978 @64 (63×) | 3,372 @256 (202×) | — | — | 1,740 @100 (100×) |
| search: orders of a user | 8,789 @32 (3×) | 9,405 @32 (3×) | 3,630 @16 (3×) | 4,690 @32 (2×) | 6,253 @32 (3×) | 2,187 @128 (125×) | 955 @64 (61×) | 3,872 @256 (233×) | — | — | 1,618 @100 (93×) |
| search: active orders of a user | 10,959 @32 (3×) | 8,101 @32 (3×) | 3,459 @16 (2×) | 5,438 @32 (3×) | 6,400 @16 (3×) | 2,176 @128 (124×) | 975 @64 (70×) | 3,792 @256 (229×) | — | — | 1,470 @100 (85×) |
| search: orders of a DDA account | 9,400 @32 (2×) | 8,529 @32 (2×) | 3,070 @16 (2×) | 5,065 @32 (3×) | 7,041 @16 (3×) | 2,184 @128 (124×) | 970 @64 (67×) | 3,884 @256 (235×) | — | — | 1,701 @100 (98×) |
| search: newest order per user | 187 @32 (2×) | 196 @32 (2×) | — | 85 @32 (2×) | 110 @4 (2×) | 27 @128 (3×) | 38 @64 (4×) | — | — | — | 38 @64 (6×) |
| delete | 54,532 @32 (6×) | 35,579 @32 (3×) | 5,638 @16 (2×) | 14,777 @32 (3×) | 6,769 @32 (5×) | 1,707 @128 (100×) | 786 @64 (53×) | 4,112 @256 (247×) | 2,938 @256 (231×) | 4,164 @256 (251×) | 1,434 @100 (85×) |

### 3. Each target: operations per second by threads (speedup)

The largest table. A row that stops growing has met its limit: the database, the connections, or the runner (4 vCPUs) that makes the load.

#### h2 — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 52,920 | 52,052 (1.0×) | 123,262 (2.3×) | 116,946 (2.2×) |
| create | 12,026 | 9,693 (0.8×) | 17,329 (1.4×) | 20,585 (1.7×) |
| load by id | 13,127 | 17,752 (1.4×) | 20,613 (1.6×) | 38,489 (2.9×) |
| update (version check) | 6,885 | 10,194 (1.5×) | 13,429 (2.0×) | 19,888 (2.9×) |
| search: lookup(user, type) | 9,914 | 12,064 (1.2×) | 19,440 (2.0×) | 35,556 (3.6×) |
| search: orders of a user | 3,293 | 4,156 (1.3×) | 6,738 (2.0×) | 8,789 (2.7×) |
| search: active orders of a user | 3,612 | 4,145 (1.1×) | 8,312 (2.3×) | 10,959 (3.0×) |
| search: orders of a DDA account | 4,624 | 6,019 (1.3×) | 6,912 (1.5×) | 9,400 (2.0×) |
| search: newest order per user | 87 | 99 (1.1×) | 158 (1.8×) | 187 (2.1×) |
| delete | 8,856 | 22,097 (2.5×) | 46,075 (5.2×) | 54,532 (6.2×) |

#### embedded-postgres — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 12,400 | 32,411 (2.6×) | 25,315 (2.0×) | 51,617 (4.2×) |
| create | 4,709 | 8,853 (1.9×) | 13,556 (2.9×) | 12,027 (2.6×) |
| load by id | 6,683 | 13,094 (2.0×) | 16,838 (2.5×) | 21,206 (3.2×) |
| update (version check) | 4,032 | 7,929 (2.0×) | 11,926 (3.0×) | 12,940 (3.2×) |
| search: lookup(user, type) | 5,078 | 7,270 (1.4×) | 11,858 (2.3×) | 18,519 (3.6×) |
| search: orders of a user | 3,334 | 5,522 (1.7×) | 6,652 (2.0×) | 9,405 (2.8×) |
| search: active orders of a user | 2,922 | 5,418 (1.9×) | 7,331 (2.5×) | 8,101 (2.8×) |
| search: orders of a DDA account | 3,742 | 4,985 (1.3×) | 7,460 (2.0×) | 8,529 (2.3×) |
| search: newest order per user | 82 | 130 (1.6×) | 164 (2.0×) | 196 (2.4×) |
| delete | 12,571 | 14,632 (1.2×) | 26,656 (2.1×) | 35,579 (2.8×) |

#### embedded-dynamodb — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 5,363 | 10,797 (2.0×) | 12,852 (2.4×) | 12,603 (2.4×) |
| create | 1,743 | 3,183 (1.8×) | 2,621 (1.5×) | 3,284 (1.9×) |
| load by id | 3,865 | 8,387 (2.2×) | 9,014 (2.3×) | 9,484 (2.5×) |
| update (version check) | 1,550 | 2,805 (1.8×) | 3,109 (2.0×) | 3,704 (2.4×) |
| search: lookup(user, type) | 1,224 | 1,314 (1.1×) | 3,584 (2.9×) | 3,477 (2.8×) |
| search: orders of a user | 1,241 | 2,376 (1.9×) | 3,630 (2.9×) | 3,173 (2.6×) |
| search: active orders of a user | 1,446 | 2,151 (1.5×) | 3,459 (2.4×) | 2,295 (1.6×) |
| search: orders of a DDA account | 1,590 | 2,533 (1.6×) | 3,070 (1.9×) | 2,393 (1.5×) |
| delete | 3,184 | 4,290 (1.3×) | 5,638 (1.8×) | 4,996 (1.6×) |

#### embedded-mongo — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 7,125 | 11,870 (1.7×) | 9,678 (1.4×) | 12,245 (1.7×) |
| create | 3,859 | 4,681 (1.2×) | 5,455 (1.4×) | 7,273 (1.9×) |
| load by id | 3,733 | 6,373 (1.7×) | 4,660 (1.2×) | 7,268 (1.9×) |
| update (version check) | 2,621 | 2,940 (1.1×) | 3,829 (1.5×) | 6,050 (2.3×) |
| search: lookup(user, type) | 2,874 | 3,100 (1.1×) | 4,201 (1.5×) | 7,621 (2.7×) |
| search: orders of a user | 1,963 | 1,897 (1.0×) | 3,024 (1.5×) | 4,690 (2.4×) |
| search: active orders of a user | 1,731 | 1,803 (1.0×) | 2,812 (1.6×) | 5,438 (3.1×) |
| search: orders of a DDA account | 1,977 | 2,017 (1.0×) | 4,042 (2.0×) | 5,065 (2.6×) |
| search: newest order per user | 37 | 58 (1.6×) | 73 (2.0×) | 85 (2.3×) |
| delete | 4,427 | 4,605 (1.0×) | 6,813 (1.5×) | 14,777 (3.3×) |

#### docker-mysql — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 5,842 | 13,423 (2.3×) | 18,561 (3.2×) | 20,440 (3.5×) |
| create | 1,238 | 803 (0.6×) | 4,633 (3.7×) | 6,764 (5.5×) |
| load by id | 3,593 | 7,663 (2.1×) | 12,569 (3.5×) | 14,200 (4.0×) |
| update (version check) | 928 | 1,699 (1.8×) | 5,539 (6.0×) | 7,118 (7.7×) |
| search: lookup(user, type) | 2,066 | 4,769 (2.3×) | 9,396 (4.5×) | 8,235 (4.0×) |
| search: orders of a user | 2,083 | 2,808 (1.3×) | 6,184 (3.0×) | 6,253 (3.0×) |
| search: active orders of a user | 2,035 | 3,988 (2.0×) | 6,400 (3.1×) | 5,691 (2.8×) |
| search: orders of a DDA account | 2,075 | 5,463 (2.6×) | 7,041 (3.4×) | 6,253 (3.0×) |
| search: newest order per user | 47 | 110 (2.3×) | 103 (2.2×) | 105 (2.2×) |
| delete | 1,271 | 3,143 (2.5×) | 5,804 (4.6×) | 6,769 (5.3×) |

#### aurora-postgres — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 18 | 68 (3.9×) | 272 (15.3×) | 1,038 (58.4×) | 2,132 (120.0×) |
| create | 17 | 65 (3.9×) | 262 (15.5×) | 938 (55.4×) | 1,543 (91.2×) |
| load by id | 18 | 67 (3.8×) | 285 (16.3×) | 1,121 (63.9×) | 2,197 (125.3×) |
| update (version check) | 17 | 66 (3.9×) | 266 (15.7×) | 846 (50.0×) | 1,425 (84.2×) |
| search: lookup(user, type) | 18 | 68 (3.8×) | 266 (15.1×) | 1,109 (62.9×) | 2,133 (120.9×) |
| search: orders of a user | 17 | 68 (3.9×) | 268 (15.3×) | 1,118 (64.0×) | 2,187 (125.1×) |
| search: active orders of a user | 18 | 68 (3.9×) | 261 (14.9×) | 1,071 (61.1×) | 2,176 (124.2×) |
| search: orders of a DDA account | 18 | 68 (3.9×) | 269 (15.3×) | 1,099 (62.5×) | 2,184 (124.1×) |
| search: newest order per user | 9 | 19 (2.3×) | 25 (2.9×) | 26 (3.0×) | 27 (3.1×) |
| delete | 17 | 67 (3.9×) | 273 (16.0×) | 950 (55.7×) | 1,707 (100.1×) |

#### aurora-mysql — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 16 | 62 (3.8×) | 233 (14.2×) | 934 (56.6×) |
| create | 15 | 53 (3.5×) | 204 (13.5×) | 836 (55.4×) |
| load by id | 16 | 64 (3.9×) | 233 (14.2×) | 969 (59.1×) |
| update (version check) | 14 | 51 (3.6×) | 214 (15.2×) | 842 (59.7×) |
| search: lookup(user, type) | 15 | 57 (3.7×) | 232 (15.0×) | 978 (63.2×) |
| search: orders of a user | 16 | 60 (3.8×) | 239 (15.2×) | 955 (60.9×) |
| search: active orders of a user | 14 | 59 (4.3×) | 230 (16.5×) | 975 (70.1×) |
| search: orders of a DDA account | 15 | 61 (4.2×) | 237 (16.3×) | 970 (66.6×) |
| search: newest order per user | 10 | 27 (2.6×) | 33 (3.1×) | 38 (3.7×) |
| delete | 15 | 52 (3.5×) | 207 (13.8×) | 786 (52.6×) |

#### dynamodb — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 17 | 68 (4.1×) | 238 (14.2×) | 966 (57.5×) | 3,694 (220.0×) |
| create | 17 | 66 (4.0×) | 259 (15.6×) | 1,033 (62.3×) | 3,904 (235.3×) |
| load by id | 17 | 68 (4.0×) | 272 (15.9×) | 1,074 (63.0×) | 4,189 (245.7×) |
| update (version check) | 16 | 65 (4.0×) | 261 (15.9×) | 1,023 (62.2×) | 3,882 (236.1×) |
| search: lookup(user, type) | 17 | 66 (4.0×) | 260 (15.6×) | 1,032 (61.8×) | 3,372 (202.0×) |
| search: orders of a user | 17 | 67 (4.0×) | 264 (15.9×) | 1,034 (62.2×) | 3,872 (232.8×) |
| search: active orders of a user | 17 | 66 (4.0×) | 263 (15.9×) | 1,039 (62.7×) | 3,792 (229.0×) |
| search: orders of a DDA account | 17 | 66 (4.0×) | 262 (15.9×) | 1,036 (62.6×) | 3,884 (234.7×) |
| delete | 17 | 66 (4.0×) | 263 (15.8×) | 1,045 (62.8×) | 4,112 (247.1×) |

#### s3 — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 15 | 52 (3.5×) | 216 (14.6×) | 818 (55.1×) | 3,046 (205.3×) |
| create | 7 | 28 (4.0×) | 107 (15.6×) | 429 (62.4×) | 1,687 (245.6×) |
| load by id | 12 | 50 (4.1×) | 192 (15.8×) | 761 (62.6×) | 2,994 (246.3×) |
| update (version check) | 6 | 25 (4.0×) | 95 (15.0×) | 383 (60.5×) | 1,574 (248.3×) |
| delete | 13 | 48 (3.8×) | 189 (14.8×) | 745 (58.6×) | 2,938 (230.9×) |

#### s3-express — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 17 | 60 (3.6×) | 244 (14.4×) | 945 (55.6×) | 2,232 (131.3×) |
| create | 8 | 34 (4.0×) | 135 (15.9×) | 539 (63.9×) | 2,017 (238.9×) |
| load by id | 16 | 66 (4.0×) | 262 (16.0×) | 1,042 (63.6×) | 3,619 (220.9×) |
| update (version check) | 8 | 34 (4.0×) | 135 (16.0×) | 539 (63.8×) | 2,015 (238.7×) |
| delete | 17 | 66 (4.0×) | 264 (15.9×) | 1,058 (63.7×) | 4,164 (250.6×) |

#### mongodb-atlas — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 18 | 71 (4.0×) | 284 (16.1×) | 1,131 (64.3×) | 1,759 (100.0×) |
| create | 17 | 68 (4.0×) | 268 (16.0×) | 947 (56.4×) | 1,469 (87.5×) |
| load by id | 17 | 71 (4.0×) | 283 (16.2×) | 1,131 (64.6×) | 1,762 (100.7×) |
| update (version check) | 17 | 67 (4.0×) | 258 (15.4×) | 898 (53.6×) | 1,281 (76.4×) |
| search: lookup(user, type) | 17 | 70 (4.0×) | 265 (15.2×) | 1,111 (63.7×) | 1,740 (99.7×) |
| search: orders of a user | 17 | 70 (4.0×) | 275 (15.8×) | 1,104 (63.5×) | 1,618 (93.1×) |
| search: active orders of a user | 17 | 70 (4.0×) | 280 (16.1×) | 1,102 (63.4×) | 1,470 (84.5×) |
| search: orders of a DDA account | 17 | 70 (4.0×) | 281 (16.1×) | 1,103 (63.3×) | 1,701 (97.6×) |
| search: newest order per user | 7 | 20 (3.0×) | 27 (4.1×) | 38 (5.8×) | 38 (5.7×) |
| delete | 17 | 68 (4.0×) | 264 (15.7×) | 957 (57.0×) | 1,434 (85.3×) |

### 4. The race: 16 threads update the same order from the same version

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
| mongodb-atlas | 20 of 20 | `IllegalStateException` × 300 | ✅ |

<details><summary>What was measured and how to read it</summary>

**The scenario**, the same on every target. The table is filled to each size in turn (ten
orders per user), then `ANALYZE` brings the statistics of the query planner up to date (the
SQL targets; autovacuum would do it a little later by itself). Then a **cell** for every number
of threads K, each operation as one step of K threads that start together:
0. *ping*: the cheapest request (`SELECT 1`; in DynamoDB a read of a key that does not exist;
   in S3 and S3 Express a HEAD of a key that does not exist; in MongoDB the `ping` command):
   the round trip alone. Every other line minus *ping* is the database itself;
1. *create*: new orders, ten per user, of random types (the cell's own users);
2. *load by id*: random orders of the table;
3. *update (version check)*: the orders that this cell created, with optimistic locking
   (the stored version must match);
4. random users of the table (not on S3): *lookup(user, type)* (the newest order of a type
   that is not cancelled), *orders of a user*, *active orders of a user*, *orders of a DDA account*;
5. *newest order per user*: one query over all users of the table, ten times per cell:
   `DISTINCT ON` in Postgres, `ROW_NUMBER() OVER (PARTITION BY …)` in H2 and MySQL,
   `$sort` + `$group` with `$first` in MongoDB;
6. *delete*: the orders that this cell created, so the table keeps its size.

**Warm-up**: before the first cell, one cell of 8 threads that is not counted (JIT, connection
pools, caches, a database that has just woken up).
**How many**: each operation max(100, 20 × K) times per cell, shared out evenly among the K
threads (*newest order per user*: ten). **Threads**: up to 32 for the local targets (they share
the runner's 4 vCPUs with the test), 128 for Aurora PostgreSQL, 64 for Aurora MySQL (about a
hundred connections at 2 ACU), 100 for MongoDB Atlas, 256 for DynamoDB, S3 and S3 Express (only
the network limits them). Each thread has its own connection: a JDBC pool of that size, the
driver's pool (MongoDB), the SDK's HTTP pool.

**Latency and throughput.** K = 1 gives the latency of one request; *ops/s* is the count of a
step divided by its time on the clock, from the first operation to the last. *Speedup*
S(K) = ops/s(K) ÷ ops/s(1); *parallel efficiency* S(K) ÷ K. While the database keeps up,
K threads that each wait a round trip T give K ÷ T operations per second (Little's law), the
latency stays as it was and S ≈ K. Where S stops growing and p99 goes up, the target, its
connections, or the runner that makes the load has reached its limit.

**The race**: a new order, then 16 threads at the same moment update it from version 1.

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

**The numbers**
- *p50* (median): half of the operations were faster than this;
- *p99*: 1 in 100 was slower; the first cells also carry the warm-up (JIT, caches, a database waking up);
- *ops/s*: the operations of a step / its time on the clock.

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
| aurora-postgres | 0.5–2 ACU × 17 min (the run, then 15 idle minutes until it pauses) at $0.12 per ACU-hour; I/O ($0.20 per million) adds a few cents at most | 0.02–0.07 |
| aurora-mysql | 0.5–2 ACU × 17 min (the run, then 15 idle minutes until it pauses) at $0.12 per ACU-hour; I/O ($0.20 per million) adds a few cents at most | 0.02–0.07 |
| dynamodb | 31,120 writes × 3 write units (table + 2 indexes) at $0.625 per million; 51,910 read units at $0.125 per million. Twice as much if an order is over 1 KB | 0.065 |
| s3 | 24,180 PUTs at $0.005 per 1 000; 13,860 GET/HEADs at $0.0004 per 1 000; DELETEs are free. PUTs are most of it: 10 000 orders ≈ $0.10 | 0.126 |
| s3-express | 24,180 PUTs at $0.00113 per 1 000; 13,860 GET/HEADs at $0.00003 per 1 000; $0.0032 per GB uploaded; DELETEs are free. About a quarter of S3 Standard | 0.028 |
| mongodb-atlas | an M10 (3 nodes, 2 vCPU, 2 GB) at $0.08 an hour, from about 10 minutes before the run until the end of the job, when it is deleted; nothing between runs | 0.02–0.08 |
| **total** | | **0.44** |

**Paid every month while the stack `aurora-benchmark` exists, with or without runs:** about $8.10 — for each of the two Aurora clusters (PostgreSQL, MySQL) its public IPv4 address ($0.005 an hour) and its password in Secrets Manager ($0.40), and Aurora storage ($0.10 per GB-month, a few cents here). DynamoDB and the two S3 buckets cost nothing idle: the benchmark deletes what it wrote. The workflow **aurora** → `down` deletes everything and stops these costs; the next run of **aurora-benchmark** creates it again (about 10 minutes).

A run of the same code against the same AWS services gives about the same numbers: run it again when something changes (the code, the region, instance sizes, an AWS release), not to see the same table twice.

### Local databases (on the runner)

#### h2

- H2 2.4.240 in memory, in the JVM of the test; its own table (columns + JSON), not the Postgres schema
- start / first connection: 0.7 s
- filled to 10,000 orders: 10,000 creates in 1.0 s, 10,092 ops/s with 32 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 52,920 | 52,052 (1.0×) | 123,262 (2.3×) | 116,946 (2.2×) |
| create | 12,026 | 9,693 (0.8×) | 17,329 (1.4×) | 20,585 (1.7×) |
| load by id | 13,127 | 17,752 (1.4×) | 20,613 (1.6×) | 38,489 (2.9×) |
| update (version check) | 6,885 | 10,194 (1.5×) | 13,429 (2.0×) | 19,888 (2.9×) |
| search: lookup(user, type) | 9,914 | 12,064 (1.2×) | 19,440 (2.0×) | 35,556 (3.6×) |
| search: orders of a user | 3,293 | 4,156 (1.3×) | 6,738 (2.0×) | 8,789 (2.7×) |
| search: active orders of a user | 3,612 | 4,145 (1.1×) | 8,312 (2.3×) | 10,959 (3.0×) |
| search: orders of a DDA account | 4,624 | 6,019 (1.3×) | 6,912 (1.5×) | 9,400 (2.0×) |
| search: newest order per user | 87 | 99 (1.1×) | 158 (1.8×) | 187 (2.1×) |
| delete | 8,856 | 22,097 (2.5×) | 46,075 (5.2×) | 54,532 (6.2×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 0.0 / 0.0 | 0.0 / 0.2 | 0.0 / 0.2 | 0.0 / 0.1 |
| create | 0.1 / 0.2 | 0.1 / 4.1 | 0.1 / 3.9 | 0.1 / 5.0 |
| load by id | 0.1 / 0.2 | 0.1 / 0.4 | 0.1 / 6.1 | 0.1 / 0.9 |
| update (version check) | 0.1 / 1.2 | 0.1 / 3.2 | 0.1 / 6.9 | 0.1 / 9.1 |
| search: lookup(user, type) | 0.1 / 0.1 | 0.1 / 3.3 | 0.1 / 3.2 | 0.1 / 0.7 |
| search: orders of a user | 0.3 / 0.5 | 0.3 / 6.4 | 0.3 / 13.5 | 0.3 / 20.4 |
| search: active orders of a user | 0.2 / 0.5 | 0.4 / 5.4 | 0.3 / 9.3 | 0.3 / 12.4 |
| search: orders of a DDA account | 0.2 / 0.3 | 0.3 / 2.7 | 0.3 / 19.5 | 0.3 / 19.3 |
| search: newest order per user | 11.0 / 14.2 | 38.4 / 44.9 | 70.2 / 98.4 | 103.7 / 160.5 |
| delete | 0.0 / 2.1 | 0.0 / 0.1 | 0.0 / 1.8 | 0.0 / 2.2 |

#### embedded-postgres

- Zonky EmbeddedPostgres on the runner, PostgreSQL 17.6 on x86_64-pc-linux-gnu, compiled by gcc (Ubuntu 7.5.0-3ubuntu1~18.04) 7.5.0, 64-bit
- start / first connection: 2.4 s
- filled to 10,000 orders: 10,000 creates in 0.9 s, 10,660 ops/s with 32 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 12,400 | 32,411 (2.6×) | 25,315 (2.0×) | 51,617 (4.2×) |
| create | 4,709 | 8,853 (1.9×) | 13,556 (2.9×) | 12,027 (2.6×) |
| load by id | 6,683 | 13,094 (2.0×) | 16,838 (2.5×) | 21,206 (3.2×) |
| update (version check) | 4,032 | 7,929 (2.0×) | 11,926 (3.0×) | 12,940 (3.2×) |
| search: lookup(user, type) | 5,078 | 7,270 (1.4×) | 11,858 (2.3×) | 18,519 (3.6×) |
| search: orders of a user | 3,334 | 5,522 (1.7×) | 6,652 (2.0×) | 9,405 (2.8×) |
| search: active orders of a user | 2,922 | 5,418 (1.9×) | 7,331 (2.5×) | 8,101 (2.8×) |
| search: orders of a DDA account | 3,742 | 4,985 (1.3×) | 7,460 (2.0×) | 8,529 (2.3×) |
| search: newest order per user | 82 | 130 (1.6×) | 164 (2.0×) | 196 (2.4×) |
| delete | 12,571 | 14,632 (1.2×) | 26,656 (2.1×) | 35,579 (2.8×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 0.1 / 0.3 | 0.0 / 0.3 | 0.2 / 1.4 | 0.1 / 2.3 |
| create | 0.2 / 0.3 | 0.2 / 1.9 | 0.7 / 3.6 | 0.6 / 11.0 |
| load by id | 0.1 / 0.2 | 0.2 / 0.8 | 0.4 / 3.8 | 0.7 / 3.8 |
| update (version check) | 0.2 / 0.8 | 0.3 / 1.1 | 0.9 / 4.1 | 0.8 / 10.6 |
| search: lookup(user, type) | 0.2 / 0.5 | 0.2 / 2.3 | 0.4 / 2.8 | 1.0 / 5.8 |
| search: orders of a user | 0.3 / 0.5 | 0.6 / 1.4 | 1.3 / 9.8 | 1.8 / 5.7 |
| search: active orders of a user | 0.3 / 0.7 | 0.6 / 3.2 | 1.5 / 4.4 | 2.2 / 16.0 |
| search: orders of a DDA account | 0.2 / 0.4 | 0.3 / 2.9 | 1.4 / 4.2 | 2.0 / 11.0 |
| search: newest order per user | 11.0 / 18.2 | 23.1 / 35.3 | 60.3 / 73.1 | 91.6 / 118.8 |
| delete | 0.1 / 0.1 | 0.2 / 0.6 | 0.2 / 1.3 | 0.4 / 3.3 |

#### embedded-dynamodb

- DynamoDB Local (in-process, in memory) on the runner
- filled to 10,000 orders: 10,000 creates in 4.5 s, 2,226 ops/s with 32 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 5,363 | 10,797 (2.0×) | 12,852 (2.4×) | 12,603 (2.4×) |
| create | 1,743 | 3,183 (1.8×) | 2,621 (1.5×) | 3,284 (1.9×) |
| load by id | 3,865 | 8,387 (2.2×) | 9,014 (2.3×) | 9,484 (2.5×) |
| update (version check) | 1,550 | 2,805 (1.8×) | 3,109 (2.0×) | 3,704 (2.4×) |
| search: lookup(user, type) | 1,224 | 1,314 (1.1×) | 3,584 (2.9×) | 3,477 (2.8×) |
| search: orders of a user | 1,241 | 2,376 (1.9×) | 3,630 (2.9×) | 3,173 (2.6×) |
| search: active orders of a user | 1,446 | 2,151 (1.5×) | 3,459 (2.4×) | 2,295 (1.6×) |
| search: orders of a DDA account | 1,590 | 2,533 (1.6×) | 3,070 (1.9×) | 2,393 (1.5×) |
| delete | 3,184 | 4,290 (1.3×) | 5,638 (1.8×) | 4,996 (1.6×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 0.2 / 0.5 | 0.3 / 0.6 | 1.2 / 1.3 | 2.8 / 3.1 |
| create | 0.5 / 1.3 | 1.2 / 1.8 | 6.0 / 7.1 | 8.7 / 21.9 |
| load by id | 0.2 / 1.0 | 0.5 / 0.5 | 1.3 / 6.4 | 3.5 / 3.8 |
| update (version check) | 0.6 / 1.1 | 1.4 / 1.7 | 4.7 / 7.3 | 8.3 / 11.1 |
| search: lookup(user, type) | 0.8 / 1.4 | 2.3 / 7.5 | 4.2 / 6.8 | 9.0 / 13.0 |
| search: orders of a user | 0.8 / 0.9 | 1.2 / 4.0 | 4.1 / 7.0 | 9.8 / 13.4 |
| search: active orders of a user | 0.6 / 1.1 | 1.5 / 5.9 | 4.4 / 6.5 | 13.5 / 20.5 |
| search: orders of a DDA account | 0.5 / 2.4 | 1.4 / 2.4 | 4.2 / 9.5 | 13.1 / 17.9 |
| delete | 0.3 / 0.9 | 0.8 / 1.8 | 2.8 / 3.2 | 6.4 / 6.9 |

#### embedded-mongo

- mongod started by Flapdoodle on this machine, MongoDB 8.0.23, one document per order, the payload as a sub-document
- filled to 10,000 orders: 10,000 creates in 1.4 s, 6,902 ops/s with 32 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 7,125 | 11,870 (1.7×) | 9,678 (1.4×) | 12,245 (1.7×) |
| create | 3,859 | 4,681 (1.2×) | 5,455 (1.4×) | 7,273 (1.9×) |
| load by id | 3,733 | 6,373 (1.7×) | 4,660 (1.2×) | 7,268 (1.9×) |
| update (version check) | 2,621 | 2,940 (1.1×) | 3,829 (1.5×) | 6,050 (2.3×) |
| search: lookup(user, type) | 2,874 | 3,100 (1.1×) | 4,201 (1.5×) | 7,621 (2.7×) |
| search: orders of a user | 1,963 | 1,897 (1.0×) | 3,024 (1.5×) | 4,690 (2.4×) |
| search: active orders of a user | 1,731 | 1,803 (1.0×) | 2,812 (1.6×) | 5,438 (3.1×) |
| search: orders of a DDA account | 1,977 | 2,017 (1.0×) | 4,042 (2.0×) | 5,065 (2.6×) |
| search: newest order per user | 37 | 58 (1.6×) | 73 (2.0×) | 85 (2.3×) |
| delete | 4,427 | 4,605 (1.0×) | 6,813 (1.5×) | 14,777 (3.3×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 0.1 / 0.2 | 0.1 / 1.5 | 0.2 / 6.0 | 0.3 / 6.3 |
| create | 0.2 / 0.3 | 0.3 / 5.3 | 0.7 / 6.9 | 1.9 / 8.5 |
| load by id | 0.2 / 0.5 | 0.5 / 1.0 | 1.6 / 7.8 | 2.8 / 7.9 |
| update (version check) | 0.4 / 0.7 | 1.1 / 5.1 | 1.8 / 9.2 | 3.7 / 9.4 |
| search: lookup(user, type) | 0.3 / 0.5 | 1.0 / 5.0 | 2.6 / 9.6 | 2.9 / 9.1 |
| search: orders of a user | 0.5 / 0.6 | 1.2 / 6.2 | 4.2 / 8.7 | 5.5 / 18.9 |
| search: active orders of a user | 0.5 / 0.9 | 1.2 / 6.8 | 3.8 / 17.6 | 4.8 / 13.3 |
| search: orders of a DDA account | 0.5 / 0.8 | 1.4 / 6.9 | 2.9 / 9.7 | 4.5 / 20.2 |
| search: newest order per user | 27.1 / 28.3 | 65.1 / 94.7 | 180.1 / 214.3 | 320.3 / 367.6 |
| delete | 0.2 / 0.5 | 0.4 / 6.2 | 0.5 / 6.6 | 1.5 / 6.4 |

#### docker-mysql

- MySQL in Docker (Testcontainers) on this machine, MySQL 8.0.46
- start / first connection: 18.9 s
- filled to 10,000 orders: 10,000 creates in 2.7 s, 3,755 ops/s with 32 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 5,842 | 13,423 (2.3×) | 18,561 (3.2×) | 20,440 (3.5×) |
| create | 1,238 | 803 (0.6×) | 4,633 (3.7×) | 6,764 (5.5×) |
| load by id | 3,593 | 7,663 (2.1×) | 12,569 (3.5×) | 14,200 (4.0×) |
| update (version check) | 928 | 1,699 (1.8×) | 5,539 (6.0×) | 7,118 (7.7×) |
| search: lookup(user, type) | 2,066 | 4,769 (2.3×) | 9,396 (4.5×) | 8,235 (4.0×) |
| search: orders of a user | 2,083 | 2,808 (1.3×) | 6,184 (3.0×) | 6,253 (3.0×) |
| search: active orders of a user | 2,035 | 3,988 (2.0×) | 6,400 (3.1×) | 5,691 (2.8×) |
| search: orders of a DDA account | 2,075 | 5,463 (2.6×) | 7,041 (3.4×) | 6,253 (3.0×) |
| search: newest order per user | 47 | 110 (2.3×) | 103 (2.2×) | 105 (2.2×) |
| delete | 1,271 | 3,143 (2.5×) | 5,804 (4.6×) | 6,769 (5.3×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 0.2 / 0.4 | 0.2 / 1.0 | 0.5 / 2.3 | 1.0 / 5.0 |
| create | 0.7 / 3.5 | 2.0 / 64.0 | 2.8 / 11.6 | 4.3 / 8.9 |
| load by id | 0.3 / 0.7 | 0.4 / 1.5 | 0.8 / 3.0 | 1.8 / 4.6 |
| update (version check) | 0.8 / 5.5 | 1.8 / 6.9 | 2.8 / 4.5 | 4.2 / 7.7 |
| search: lookup(user, type) | 0.5 / 1.1 | 0.6 / 2.2 | 1.3 / 4.3 | 3.1 / 9.2 |
| search: orders of a user | 0.5 / 0.6 | 1.0 / 4.7 | 1.8 / 8.0 | 3.4 / 14.9 |
| search: active orders of a user | 0.5 / 0.5 | 0.9 / 2.0 | 2.0 / 6.3 | 4.6 / 10.5 |
| search: orders of a DDA account | 0.5 / 0.7 | 0.6 / 1.2 | 1.8 / 5.0 | 3.6 / 11.1 |
| search: newest order per user | 20.9 / 22.0 | 35.9 / 37.6 | 137.3 / 155.8 | 277.0 / 297.0 |
| delete | 0.6 / 5.3 | 1.1 / 2.6 | 2.5 / 5.3 | 4.0 / 12.4 |

### Cloud databases

#### aurora-postgres

- remote jdbc:postgresql://aurora-benchmark.cluster-cy5m4equeyfg.us-east-1.rds.amazonaws.com:5432/benchdb, PostgreSQL 17.6 on aarch64-unknown-linux-gnu, compiled by aarch64-unknown-linux-gnu-gcc (GCC) 10.5.0, 64-bit
- start / first connection: 13.1 s
- filled to 10,000 orders: 10,000 creates in 22.3 s, 449 ops/s with 128 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 18 | 68 (3.9×) | 272 (15.3×) | 1,038 (58.4×) | 2,132 (120.0×) |
| create | 17 | 65 (3.9×) | 262 (15.5×) | 938 (55.4×) | 1,543 (91.2×) |
| load by id | 18 | 67 (3.8×) | 285 (16.3×) | 1,121 (63.9×) | 2,197 (125.3×) |
| update (version check) | 17 | 66 (3.9×) | 266 (15.7×) | 846 (50.0×) | 1,425 (84.2×) |
| search: lookup(user, type) | 18 | 68 (3.8×) | 266 (15.1×) | 1,109 (62.9×) | 2,133 (120.9×) |
| search: orders of a user | 17 | 68 (3.9×) | 268 (15.3×) | 1,118 (64.0×) | 2,187 (125.1×) |
| search: active orders of a user | 18 | 68 (3.9×) | 261 (14.9×) | 1,071 (61.1×) | 2,176 (124.2×) |
| search: orders of a DDA account | 18 | 68 (3.9×) | 269 (15.3×) | 1,099 (62.5×) | 2,184 (124.1×) |
| search: newest order per user | 9 | 19 (2.3×) | 25 (2.9×) | 26 (3.0×) | 27 (3.1×) |
| delete | 17 | 67 (3.9×) | 273 (16.0×) | 950 (55.7×) | 1,707 (100.1×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 56.1 / 59.4 | 55.9 / 112.0 | 55.7 / 111.9 | 55.8 / 114.9 | 55.8 / 114.5 |
| create | 57.9 / 67.3 | 57.9 / 115.0 | 59.9 / 69.5 | 62.8 / 93.6 | 75.0 / 129.2 |
| load by id | 56.3 / 60.0 | 56.2 / 114.0 | 55.8 / 57.9 | 55.9 / 63.2 | 55.9 / 83.1 |
| update (version check) | 58.1 / 69.1 | 58.2 / 117.5 | 58.3 / 71.4 | 66.7 / 112.7 | 80.5 / 140.5 |
| search: lookup(user, type) | 56.0 / 58.5 | 56.2 / 114.0 | 55.8 / 66.8 | 55.9 / 78.4 | 55.9 / 104.1 |
| search: orders of a user | 56.6 / 58.7 | 56.1 / 114.7 | 56.1 / 119.9 | 56.1 / 66.2 | 56.1 / 78.0 |
| search: active orders of a user | 56.4 / 61.5 | 56.2 / 114.5 | 56.1 / 117.2 | 56.4 / 82.9 | 56.2 / 73.8 |
| search: orders of a DDA account | 56.2 / 57.0 | 56.1 / 116.2 | 56.1 / 117.6 | 56.2 / 69.0 | 56.2 / 68.1 |
| search: newest order per user | 101.2 / 265.9 | 126.5 / 329.9 | 537.5 / 648.9 | 2225.0 / 2470.7 | 4530.6 / 4821.5 |
| delete | 57.4 / 85.0 | 57.3 / 115.2 | 57.4 / 65.9 | 62.1 / 96.3 | 63.3 / 120.6 |

#### aurora-mysql

- remote jdbc:mysql://aurora-benchmark-mysql.cluster-cy5m4equeyfg.us-east-1.rds.amazonaws.com:3306/benchdb, MySQL 8.0.42 (Aurora MySQL 3.10.3)
- start / first connection: 11.9 s
- filled to 10,000 orders: 10,000 creates in 31.6 s, 316 ops/s with 64 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 16 | 62 (3.8×) | 233 (14.2×) | 934 (56.6×) |
| create | 15 | 53 (3.5×) | 204 (13.5×) | 836 (55.4×) |
| load by id | 16 | 64 (3.9×) | 233 (14.2×) | 969 (59.1×) |
| update (version check) | 14 | 51 (3.6×) | 214 (15.2×) | 842 (59.7×) |
| search: lookup(user, type) | 15 | 57 (3.7×) | 232 (15.0×) | 978 (63.2×) |
| search: orders of a user | 16 | 60 (3.8×) | 239 (15.2×) | 955 (60.9×) |
| search: active orders of a user | 14 | 59 (4.3×) | 230 (16.5×) | 975 (70.1×) |
| search: orders of a DDA account | 15 | 61 (4.2×) | 237 (16.3×) | 970 (66.6×) |
| search: newest order per user | 10 | 27 (2.6×) | 33 (3.1×) | 38 (3.7×) |
| delete | 15 | 52 (3.5×) | 207 (13.8×) | 786 (52.6×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 60.6 / 62.9 | 60.4 / 120.8 | 61.8 / 126.0 | 60.5 / 124.3 |
| create | 64.8 / 74.8 | 71.2 / 126.5 | 71.8 / 132.0 | 75.5 / 87.4 |
| load by id | 60.3 / 62.7 | 60.4 / 120.8 | 61.9 / 124.4 | 61.7 / 100.0 |
| update (version check) | 74.0 / 76.1 | 71.2 / 130.7 | 71.3 / 134.8 | 75.2 / 87.0 |
| search: lookup(user, type) | 64.0 / 66.6 | 62.4 / 124.1 | 62.1 / 123.7 | 60.9 / 65.5 |
| search: orders of a user | 63.0 / 70.9 | 62.3 / 124.4 | 60.8 / 121.3 | 62.1 / 90.2 |
| search: active orders of a user | 63.0 / 127.0 | 61.2 / 121.7 | 62.1 / 124.7 | 61.0 / 65.7 |
| search: orders of a DDA account | 64.2 / 100.4 | 62.6 / 124.8 | 62.4 / 126.3 | 61.1 / 69.3 |
| search: newest order per user | 82.9 / 202.6 | 92.1 / 264.1 | 339.4 / 490.9 | 869.5 / 1684.9 |
| delete | 64.9 / 81.0 | 74.2 / 133.1 | 74.9 / 141.4 | 76.3 / 139.0 |

#### dynamodb

- table aurora-benchmark in us-east-1, on demand
- filled to 10,000 orders: 10,000 creates in 3.6 s, 2,742 ops/s with 256 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 17 | 68 (4.1×) | 238 (14.2×) | 966 (57.5×) | 3,694 (220.0×) |
| create | 17 | 66 (4.0×) | 259 (15.6×) | 1,033 (62.3×) | 3,904 (235.3×) |
| load by id | 17 | 68 (4.0×) | 272 (15.9×) | 1,074 (63.0×) | 4,189 (245.7×) |
| update (version check) | 16 | 65 (4.0×) | 261 (15.9×) | 1,023 (62.2×) | 3,882 (236.1×) |
| search: lookup(user, type) | 17 | 66 (4.0×) | 260 (15.6×) | 1,032 (61.8×) | 3,372 (202.0×) |
| search: orders of a user | 17 | 67 (4.0×) | 264 (15.9×) | 1,034 (62.2×) | 3,872 (232.8×) |
| search: active orders of a user | 17 | 66 (4.0×) | 263 (15.9×) | 1,039 (62.7×) | 3,792 (229.0×) |
| search: orders of a DDA account | 17 | 66 (4.0×) | 262 (15.9×) | 1,036 (62.6×) | 3,884 (234.7×) |
| delete | 17 | 66 (4.0×) | 263 (15.8×) | 1,045 (62.8×) | 4,112 (247.1×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 59.0 / 80.2 | 58.5 / 59.6 | 58.2 / 226.6 | 58.1 / 199.0 | 58.2 / 220.9 |
| create | 60.1 / 61.7 | 59.7 / 67.1 | 60.3 / 70.3 | 60.2 / 66.1 | 60.3 / 70.9 |
| load by id | 58.5 / 62.2 | 57.9 / 60.3 | 58.1 / 61.2 | 58.1 / 64.4 | 58.2 / 72.8 |
| update (version check) | 60.3 / 63.1 | 60.0 / 63.1 | 60.2 / 68.7 | 60.3 / 69.7 | 60.5 / 74.4 |
| search: lookup(user, type) | 59.8 / 60.8 | 59.3 / 61.7 | 59.7 / 66.4 | 59.9 / 70.6 | 63.1 / 130.4 |
| search: orders of a user | 59.7 / 74.3 | 59.3 / 61.6 | 59.7 / 65.5 | 59.9 / 69.6 | 61.4 / 95.7 |
| search: active orders of a user | 59.9 / 78.4 | 59.5 / 67.2 | 59.8 / 69.3 | 60.0 / 70.3 | 61.2 / 97.5 |
| search: orders of a DDA account | 59.8 / 66.7 | 59.3 / 75.9 | 59.7 / 64.9 | 59.9 / 73.9 | 61.3 / 101.0 |
| delete | 59.9 / 62.6 | 59.5 / 61.5 | 59.8 / 64.0 | 59.8 / 64.7 | 60.0 / 70.0 |

#### s3

- bucket aurora-benchmark-560574854768-us-east-1 in us-east-1 (S3 Standard), one JSON object per order; no search
- filled to 10,000 orders: 10,000 creates in 6.3 s, 1,600 ops/s with 256 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 15 | 52 (3.5×) | 216 (14.6×) | 818 (55.1×) | 3,046 (205.3×) |
| create | 7 | 28 (4.0×) | 107 (15.6×) | 429 (62.4×) | 1,687 (245.6×) |
| load by id | 12 | 50 (4.1×) | 192 (15.8×) | 761 (62.6×) | 2,994 (246.3×) |
| update (version check) | 6 | 25 (4.0×) | 95 (15.0×) | 383 (60.5×) | 1,574 (248.3×) |
| delete | 13 | 48 (3.8×) | 189 (14.8×) | 745 (58.6×) | 2,938 (230.9×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 66.1 / 78.9 | 65.5 / 203.5 | 66.0 / 200.0 | 65.9 / 225.9 | 65.3 / 352.5 |
| create | 142.4 / 204.3 | 143.1 / 160.5 | 143.9 / 167.8 | 143.8 / 173.5 | 142.1 / 177.3 |
| load by id | 81.0 / 107.4 | 79.3 / 92.2 | 80.1 / 100.6 | 80.0 / 107.4 | 79.7 / 106.2 |
| update (version check) | 155.5 / 192.6 | 155.8 / 193.2 | 156.5 / 204.3 | 157.2 / 191.6 | 154.2 / 188.8 |
| delete | 76.6 / 131.7 | 77.2 / 202.9 | 76.8 / 97.8 | 77.1 / 137.3 | 76.9 / 198.1 |

#### s3-express

- bucket aurora-benchmark-560574854768--use1-az4--x-s3 in us-east-1 (S3 Express One Zone, one availability zone), one JSON object per order; no search
- filled to 10,000 orders: 10,000 creates in 7.0 s, 1,420 ops/s with 256 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 17 | 60 (3.6×) | 244 (14.4×) | 945 (55.6×) | 2,232 (131.3×) |
| create | 8 | 34 (4.0×) | 135 (15.9×) | 539 (63.9×) | 2,017 (238.9×) |
| load by id | 16 | 66 (4.0×) | 262 (16.0×) | 1,042 (63.6×) | 3,619 (220.9×) |
| update (version check) | 8 | 34 (4.0×) | 135 (16.0×) | 539 (63.8×) | 2,015 (238.7×) |
| delete | 17 | 66 (4.0×) | 264 (15.9×) | 1,058 (63.7×) | 4,164 (250.6×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 58.8 / 61.2 | 58.3 / 246.6 | 58.0 / 191.4 | 57.8 / 215.0 | 58.0 / 1064.5 |
| create | 118.3 / 119.9 | 117.8 / 120.9 | 117.6 / 122.1 | 117.4 / 120.9 | 117.5 / 132.2 |
| load by id | 61.1 / 61.6 | 60.5 / 62.9 | 60.5 / 64.4 | 60.4 / 64.4 | 61.6 / 119.0 |
| update (version check) | 118.3 / 120.1 | 117.9 / 122.4 | 117.6 / 119.9 | 117.5 / 121.8 | 118.1 / 135.0 |
| delete | 60.1 / 61.4 | 59.8 / 63.0 | 59.6 / 62.1 | 59.6 / 62.7 | 59.6 / 63.3 |

#### mongodb-atlas

- bench-47753846452.vrooaa.mongodb.net, MongoDB 9.0.9, one document per order, the payload as a sub-document
- filled to 10,000 orders: 10,000 creates in 12.5 s, 797 ops/s with 100 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 18 | 71 (4.0×) | 284 (16.1×) | 1,131 (64.3×) | 1,759 (100.0×) |
| create | 17 | 68 (4.0×) | 268 (16.0×) | 947 (56.4×) | 1,469 (87.5×) |
| load by id | 17 | 71 (4.0×) | 283 (16.2×) | 1,131 (64.6×) | 1,762 (100.7×) |
| update (version check) | 17 | 67 (4.0×) | 258 (15.4×) | 898 (53.6×) | 1,281 (76.4×) |
| search: lookup(user, type) | 17 | 70 (4.0×) | 265 (15.2×) | 1,111 (63.7×) | 1,740 (99.7×) |
| search: orders of a user | 17 | 70 (4.0×) | 275 (15.8×) | 1,104 (63.5×) | 1,618 (93.1×) |
| search: active orders of a user | 17 | 70 (4.0×) | 280 (16.1×) | 1,102 (63.4×) | 1,470 (84.5×) |
| search: orders of a DDA account | 17 | 70 (4.0×) | 281 (16.1×) | 1,103 (63.3×) | 1,701 (97.6×) |
| search: newest order per user | 7 | 20 (3.0×) | 27 (4.1×) | 38 (5.8×) | 38 (5.7×) |
| delete | 17 | 68 (4.0×) | 264 (15.7×) | 957 (57.0×) | 1,434 (85.3×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 56.8 / 57.6 | 56.4 / 60.8 | 56.0 / 59.3 | 55.9 / 56.7 | 55.9 / 59.1 |
| create | 59.4 / 60.3 | 59.0 / 60.8 | 59.2 / 62.1 | 66.8 / 82.3 | 65.7 / 76.2 |
| load by id | 57.0 / 63.2 | 56.6 / 58.6 | 56.2 / 57.5 | 56.1 / 59.8 | 56.0 / 60.0 |
| update (version check) | 59.6 / 59.9 | 59.4 / 61.4 | 62.0 / 64.4 | 71.1 / 75.5 | 77.6 / 86.0 |
| search: lookup(user, type) | 57.3 / 58.3 | 56.8 / 57.6 | 56.6 / 100.1 | 56.3 / 63.4 | 56.3 / 67.0 |
| search: orders of a user | 57.4 / 58.1 | 57.0 / 59.7 | 56.8 / 71.2 | 56.7 / 64.6 | 56.6 / 69.7 |
| search: active orders of a user | 57.4 / 60.2 | 57.1 / 58.9 | 56.8 / 60.2 | 56.7 / 68.7 | 56.7 / 69.8 |
| search: orders of a DDA account | 57.4 / 57.5 | 57.1 / 57.5 | 56.8 / 58.7 | 56.7 / 64.5 | 56.6 / 70.3 |
| search: newest order per user | 150.2 / 151.9 | 149.8 / 305.0 | 551.4 / 593.6 | 1531.1 / 1664.5 | 2400.6 / 2614.8 |
| delete | 59.4 / 60.3 | 58.9 / 60.1 | 60.4 / 62.7 | 66.4 / 72.7 | 68.7 / 76.9 |

