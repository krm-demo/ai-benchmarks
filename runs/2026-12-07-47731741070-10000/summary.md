## Что тебе снится, крейсер Аврора?

CRUD on `Order` (10 orders per user) as a matrix of **table size × threads**: tables of 1,000 and 10,000 orders, threads 1, 2, 4, 8, 16, 32, 64, 128, 256 (as many as suit the target), each operation 100–5,120 times per cell; then **the race** of 20 × 16 updates. Cloud region: us-east-1. Written by `CrudBenchmarkTest` at 2026-12-07T02:44:55Z.

### 1. Latency: one thread, median (p50) of one operation, ms

Lower is better. The largest table of each target, K = 1. *local*: on the runner, for tests and games only. *cloud*: the managed service, over the network from the GitHub runner.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.004 | 0.030 | 0.067 | 0.030 | 0.071 | 24.010 | 24.823 | 41.342 | 42.612 | 25.428 |
| create | 0.028 | 0.107 | 0.177 | 0.060 | 0.756 | 25.885 | 35.420 | 43.323 | 105.369 | 52.843 |
| load by id | 0.024 | 0.071 | 0.086 | 0.087 | 0.127 | 24.104 | 25.154 | 41.260 | 60.768 | 27.979 |
| update (version check) | 0.051 | 0.125 | 0.216 | 0.139 | 0.779 | 25.947 | 35.558 | 43.312 | 117.642 | 52.720 |
| search: lookup(user, type) | 0.036 | 0.062 | 0.313 | 0.129 | 0.214 | 24.119 | 25.398 | 42.226 | — | — |
| search: orders of a user | 0.118 | 0.151 | 0.314 | 0.346 | 0.318 | 24.175 | 25.350 | 42.225 | — | — |
| search: active orders of a user | 0.117 | 0.177 | 0.439 | 0.327 | 0.332 | 24.240 | 25.473 | 42.387 | — | — |
| search: orders of a DDA account | 0.114 | 0.167 | 0.315 | 0.282 | 0.261 | 24.433 | 25.409 | 42.288 | — | — |
| search: newest order per user | 11.512 | 7.104 | — | 14.064 | 16.729 | 51.935 | 46.668 | — | — | — |
| delete | 0.017 | 0.030 | 0.155 | 0.083 | 0.605 | 27.310 | 35.409 | 43.160 | 57.667 | 27.262 |

— : the target has no such query (DynamoDB has neither `DISTINCT ON` nor window functions; S3 and S3 Express have no search at all: they store and return objects by key).

#### The same above the ping: what the database itself adds, ms

p50 of the operation minus p50 of *ping* of the same cell: the round trip taken out. Different runs see different networks; this line compares across them.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| create | +0.0 | +0.1 | +0.1 | +0.0 | +0.7 | +1.9 | +10.6 | +2.0 | +62.8 | +27.4 |
| load by id | +0.0 | +0.0 | +0.0 | +0.1 | +0.1 | +0.1 | +0.3 | -0.1 | +18.2 | +2.6 |
| update (version check) | +0.0 | +0.1 | +0.1 | +0.1 | +0.7 | +1.9 | +10.7 | +2.0 | +75.0 | +27.3 |
| search: lookup(user, type) | +0.0 | +0.0 | +0.2 | +0.1 | +0.1 | +0.1 | +0.6 | +0.9 | — | — |
| search: orders of a user | +0.1 | +0.1 | +0.2 | +0.3 | +0.2 | +0.2 | +0.5 | +0.9 | — | — |
| search: active orders of a user | +0.1 | +0.1 | +0.4 | +0.3 | +0.3 | +0.2 | +0.7 | +1.0 | — | — |
| search: orders of a DDA account | +0.1 | +0.1 | +0.2 | +0.3 | +0.2 | +0.4 | +0.6 | +0.9 | — | — |
| search: newest order per user | +11.5 | +7.1 | — | +14.0 | +16.7 | +27.9 | +21.8 | — | — | — |
| delete | +0.0 | +0.0 | +0.1 | +0.1 | +0.5 | +3.3 | +10.6 | +1.8 | +15.1 | +1.8 |

### 2. Throughput: the most operations per second, at how many threads, and the speedup

Higher is better. The largest table of each target; *ops/s @K (S×)*: the best cell of the row, its threads K, and its speedup S = ops/s(K) ÷ ops/s(1). S close to K: the target served the threads in parallel as if each were alone. The *ping* row is the ceiling that the network alone allows.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 407,334 @32 (3×) | 70,673 @32 (2×) | 23,644 @4 (2×) | 56,265 @16 (2×) | 43,828 @32 (3×) | 2,818 @128 (69×) | 1,696 @64 (43×) | 4,320 @256 (180×) | 4,763 @256 (207×) | 5,789 @256 (148×) |
| create | 47,677 @32 (2×) | 25,728 @32 (3×) | 6,753 @4 (1×) | 33,399 @8 (2×) | 7,487 @32 (6×) | 2,119 @128 (56×) | 1,408 @64 (49×) | 4,486 @256 (195×) | 2,403 @256 (258×) | 3,159 @256 (168×) |
| load by id | 94,071 @16 (3×) | 50,757 @32 (4×) | 20,289 @8 (2×) | 25,161 @8 (2×) | 21,519 @16 (3×) | 2,859 @128 (70×) | 1,738 @64 (44×) | 5,932 @256 (247×) | 4,145 @256 (257×) | 6,114 @256 (172×) |
| update (version check) | 37,012 @32 (2×) | 27,692 @32 (4×) | 6,506 @8 (1×) | 11,255 @32 (2×) | 7,055 @32 (6×) | 1,776 @128 (47×) | 1,475 @64 (54×) | 6,337 @256 (275×) | 1,982 @256 (240×) | 3,182 @256 (168×) |
| search: lookup(user, type) | 82,553 @16 (4×) | 47,401 @8 (4×) | 5,624 @32 (2×) | 10,917 @32 (1×) | 13,765 @32 (3×) | 2,884 @128 (71×) | 1,653 @64 (42×) | 5,862 @256 (250×) | — | — |
| search: orders of a user | 22,694 @8 (3×) | 19,958 @8 (3×) | 5,951 @8 (2×) | 7,474 @16 (2×) | 10,857 @16 (4×) | 3,026 @128 (75×) | 1,765 @64 (45×) | 5,961 @256 (254×) | — | — |
| search: active orders of a user | 21,694 @16 (3×) | 15,893 @8 (3×) | 5,730 @32 (2×) | 8,332 @32 (3×) | 9,766 @32 (3×) | 3,164 @128 (78×) | 1,761 @64 (46×) | 6,101 @256 (261×) | — | — |
| search: orders of a DDA account | 28,881 @32 (5×) | 16,779 @32 (3×) | 5,760 @16 (2×) | 9,451 @32 (3×) | 11,715 @32 (3×) | 2,932 @128 (72×) | 1,763 @64 (45×) | 5,121 @256 (218×) | — | — |
| search: newest order per user | 244 @32 (3×) | 309 @8 (2×) | — | 158 @4 (3×) | 130 @16 (2×) | 32 @128 (2×) | 44 @16 (2×) | — | — | — |
| delete | 130,588 @32 (4×) | 80,025 @4 (3×) | 9,240 @32 (1×) | 36,615 @8 (4×) | 7,590 @32 (5×) | 2,379 @128 (66×) | 1,361 @64 (47×) | 6,208 @256 (269×) | 4,114 @256 (240×) | 6,228 @256 (171×) |

### 3. Each target: operations per second by threads (speedup)

The largest table. A row that stops growing has met its limit: the database, the connections, or the runner (4 vCPUs) that makes the load.

#### h2 — 10,000 orders

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 160,960 | 163,290 (1.0×) | 91,828 (0.6×) | 215,082 (1.3×) | 190,130 (1.2×) | 407,334 (2.5×) |
| create | 23,798 | 24,136 (1.0×) | 18,022 (0.8×) | 21,663 (0.9×) | 36,643 (1.5×) | 47,677 (2.0×) |
| load by id | 34,636 | 45,263 (1.3×) | 24,425 (0.7×) | 72,192 (2.1×) | 94,071 (2.7×) | 88,334 (2.6×) |
| update (version check) | 17,342 | 20,706 (1.2×) | 16,877 (1.0×) | 35,114 (2.0×) | 27,045 (1.6×) | 37,012 (2.1×) |
| search: lookup(user, type) | 21,183 | 37,060 (1.7×) | 47,915 (2.3×) | 52,831 (2.5×) | 82,553 (3.9×) | 69,237 (3.3×) |
| search: orders of a user | 8,229 | 14,656 (1.8×) | 10,648 (1.3×) | 22,694 (2.8×) | 18,531 (2.3×) | 15,062 (1.8×) |
| search: active orders of a user | 8,178 | 15,720 (1.9×) | 10,258 (1.3×) | 21,267 (2.6×) | 21,694 (2.7×) | 18,101 (2.2×) |
| search: orders of a DDA account | 5,722 | 11,714 (2.0×) | 11,494 (2.0×) | 18,110 (3.2×) | 21,165 (3.7×) | 28,881 (5.0×) |
| search: newest order per user | 85 | 138 (1.6×) | 160 (1.9×) | 244 (2.9×) | 156 (1.8×) | 244 (2.9×) |
| delete | 36,802 | 54,765 (1.5×) | 39,479 (1.1×) | 15,998 (0.4×) | 114,192 (3.1×) | 130,588 (3.5×) |

#### embedded-postgres — 10,000 orders

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 30,573 | 36,207 (1.2×) | 27,955 (0.9×) | 53,690 (1.8×) | 51,386 (1.7×) | 70,673 (2.3×) |
| create | 8,740 | 14,146 (1.6×) | 13,867 (1.6×) | 15,527 (1.8×) | 24,041 (2.8×) | 25,728 (2.9×) |
| load by id | 12,829 | 28,021 (2.2×) | 28,631 (2.2×) | 23,891 (1.9×) | 38,482 (3.0×) | 50,757 (4.0×) |
| update (version check) | 7,209 | 13,967 (1.9×) | 15,046 (2.1×) | 24,163 (3.4×) | 19,963 (2.8×) | 27,692 (3.8×) |
| search: lookup(user, type) | 12,408 | 25,452 (2.1×) | 21,488 (1.7×) | 47,401 (3.8×) | 26,282 (2.1×) | 43,452 (3.5×) |
| search: orders of a user | 6,404 | 10,226 (1.6×) | 11,056 (1.7×) | 19,958 (3.1×) | 9,120 (1.4×) | 19,521 (3.0×) |
| search: active orders of a user | 5,281 | 9,091 (1.7×) | 5,794 (1.1×) | 15,893 (3.0×) | 14,958 (2.8×) | 15,892 (3.0×) |
| search: orders of a DDA account | 5,510 | 8,730 (1.6×) | 8,910 (1.6×) | 16,623 (3.0×) | 15,352 (2.8×) | 16,779 (3.0×) |
| search: newest order per user | 130 | 169 (1.3×) | 302 (2.3×) | 309 (2.4×) | 238 (1.8×) | 297 (2.3×) |
| delete | 28,831 | 41,339 (1.4×) | 80,025 (2.8×) | 59,814 (2.1×) | 38,428 (1.3×) | 73,015 (2.5×) |

#### embedded-dynamodb — 10,000 orders

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 14,142 | 20,083 (1.4×) | 23,644 (1.7×) | 16,407 (1.2×) | 17,056 (1.2×) | 23,365 (1.7×) |
| create | 5,387 | 6,284 (1.2×) | 6,753 (1.3×) | 5,691 (1.1×) | 6,661 (1.2×) | 6,486 (1.2×) |
| load by id | 11,082 | 15,557 (1.4×) | 15,119 (1.4×) | 20,289 (1.8×) | 17,701 (1.6×) | 16,102 (1.5×) |
| update (version check) | 4,408 | 6,069 (1.4×) | 6,049 (1.4×) | 6,506 (1.5×) | 6,380 (1.4×) | 6,108 (1.4×) |
| search: lookup(user, type) | 3,098 | 4,691 (1.5×) | 5,372 (1.7×) | 5,351 (1.7×) | 5,226 (1.7×) | 5,624 (1.8×) |
| search: orders of a user | 3,004 | 4,784 (1.6×) | 5,419 (1.8×) | 5,951 (2.0×) | 4,867 (1.6×) | 5,752 (1.9×) |
| search: active orders of a user | 2,358 | 4,625 (2.0×) | 4,371 (1.9×) | 5,552 (2.4×) | 5,565 (2.4×) | 5,730 (2.4×) |
| search: orders of a DDA account | 2,988 | 4,850 (1.6×) | 4,783 (1.6×) | 5,382 (1.8×) | 5,760 (1.9×) | 4,858 (1.6×) |
| delete | 6,283 | 8,670 (1.4×) | 7,005 (1.1×) | 8,792 (1.4×) | 8,399 (1.3×) | 9,240 (1.5×) |

#### embedded-mongo — 10,000 orders

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 26,968 | 38,294 (1.4×) | 44,168 (1.6×) | 55,357 (2.1×) | 56,265 (2.1×) | 32,430 (1.2×) |
| create | 15,381 | 15,354 (1.0×) | 23,490 (1.5×) | 33,399 (2.2×) | 18,664 (1.2×) | 25,464 (1.7×) |
| load by id | 10,555 | 10,362 (1.0×) | 16,387 (1.6×) | 25,161 (2.4×) | 14,019 (1.3×) | 21,290 (2.0×) |
| update (version check) | 6,560 | 7,119 (1.1×) | 6,836 (1.0×) | 10,889 (1.7×) | 10,326 (1.6×) | 11,255 (1.7×) |
| search: lookup(user, type) | 7,353 | 9,273 (1.3×) | 6,970 (0.9×) | 10,751 (1.5×) | 9,265 (1.3×) | 10,917 (1.5×) |
| search: orders of a user | 3,025 | 4,666 (1.5×) | 4,460 (1.5×) | 6,344 (2.1×) | 7,474 (2.5×) | 6,842 (2.3×) |
| search: active orders of a user | 2,685 | 4,381 (1.6×) | 4,146 (1.5×) | 7,951 (3.0×) | 7,365 (2.7×) | 8,332 (3.1×) |
| search: orders of a DDA account | 3,321 | 3,882 (1.2×) | 3,937 (1.2×) | 8,139 (2.5×) | 6,317 (1.9×) | 9,451 (2.8×) |
| search: newest order per user | 62 | 97 (1.6×) | 158 (2.6×) | 145 (2.4×) | 119 (1.9×) | 141 (2.3×) |
| delete | 10,360 | 18,624 (1.8×) | 28,947 (2.8×) | 36,615 (3.5×) | 32,341 (3.1×) | 25,265 (2.4×) |

#### docker-mysql — 10,000 orders

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 13,341 | 17,771 (1.3×) | 26,906 (2.0×) | 19,743 (1.5×) | 26,042 (2.0×) | 43,828 (3.3×) |
| create | 1,164 | 2,158 (1.9×) | 2,833 (2.4×) | 3,991 (3.4×) | 5,591 (4.8×) | 7,487 (6.4×) |
| load by id | 7,123 | 12,445 (1.7×) | 17,389 (2.4×) | 18,876 (2.7×) | 21,519 (3.0×) | 20,692 (2.9×) |
| update (version check) | 1,142 | 2,221 (1.9×) | 2,929 (2.6×) | 3,514 (3.1×) | 5,143 (4.5×) | 7,055 (6.2×) |
| search: lookup(user, type) | 4,480 | 7,721 (1.7×) | 11,182 (2.5×) | 10,831 (2.4×) | 13,146 (2.9×) | 13,765 (3.1×) |
| search: orders of a user | 2,867 | 5,247 (1.8×) | 8,694 (3.0×) | 8,847 (3.1×) | 10,857 (3.8×) | 10,783 (3.8×) |
| search: active orders of a user | 2,908 | 6,008 (2.1×) | 8,299 (2.9×) | 8,533 (2.9×) | 9,233 (3.2×) | 9,766 (3.4×) |
| search: orders of a DDA account | 3,781 | 5,966 (1.6×) | 8,921 (2.4×) | 9,643 (2.6×) | 9,738 (2.6×) | 11,715 (3.1×) |
| search: newest order per user | 57 | 113 (2.0×) | 114 (2.0×) | 123 (2.1×) | 130 (2.3×) | 126 (2.2×) |
| delete | 1,587 | 2,672 (1.7×) | 1,613 (1.0×) | 3,445 (2.2×) | 6,302 (4.0×) | 7,590 (4.8×) |

#### aurora-postgres — 10,000 orders

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 41 | 79 (1.9×) | 138 (3.4×) | 207 (5.0×) | 493 (12.0×) | 829 (20.2×) | 1,543 (37.5×) | 2,818 (68.5×) |
| create | 38 | 67 (1.8×) | 124 (3.3×) | 197 (5.2×) | 404 (10.7×) | 700 (18.4×) | 1,217 (32.1×) | 2,119 (55.8×) |
| load by id | 41 | 73 (1.8×) | 124 (3.0×) | 209 (5.1×) | 447 (10.9×) | 770 (18.9×) | 1,522 (37.3×) | 2,859 (70.0×) |
| update (version check) | 38 | 69 (1.8×) | 118 (3.1×) | 186 (4.9×) | 394 (10.5×) | 773 (20.5×) | 1,267 (33.6×) | 1,776 (47.2×) |
| search: lookup(user, type) | 41 | 73 (1.8×) | 118 (2.9×) | 193 (4.7×) | 388 (9.5×) | 834 (20.5×) | 1,538 (37.8×) | 2,884 (71.0×) |
| search: orders of a user | 40 | 71 (1.8×) | 128 (3.2×) | 204 (5.1×) | 383 (9.5×) | 768 (19.1×) | 1,533 (38.2×) | 3,026 (75.4×) |
| search: active orders of a user | 41 | 69 (1.7×) | 114 (2.8×) | 192 (4.7×) | 384 (9.4×) | 766 (18.8×) | 1,525 (37.5×) | 3,164 (77.8×) |
| search: orders of a DDA account | 40 | 68 (1.7×) | 116 (2.9×) | 189 (4.7×) | 551 (13.6×) | 888 (21.9×) | 1,370 (33.8×) | 2,932 (72.4×) |
| search: newest order per user | 17 | 25 (1.5×) | 28 (1.6×) | 29 (1.7×) | 25 (1.5×) | 26 (1.5×) | 32 (1.9×) | 32 (1.9×) |
| delete | 36 | 67 (1.9×) | 111 (3.1×) | 267 (7.5×) | 432 (12.0×) | 722 (20.1×) | 1,262 (35.2×) | 2,379 (66.3×) |

#### aurora-mysql — 10,000 orders

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 40 | 71 (1.8×) | 124 (3.1×) | 276 (6.9×) | 492 (12.3×) | 847 (21.3×) | 1,696 (42.6×) |
| create | 29 | 54 (1.9×) | 111 (3.8×) | 227 (7.9×) | 371 (12.9×) | 744 (25.9×) | 1,408 (49.0×) |
| load by id | 39 | 70 (1.8×) | 122 (3.1×) | 251 (6.4×) | 415 (10.6×) | 842 (21.4×) | 1,738 (44.2×) |
| update (version check) | 27 | 59 (2.2×) | 103 (3.8×) | 208 (7.6×) | 429 (15.8×) | 750 (27.6×) | 1,475 (54.2×) |
| search: lookup(user, type) | 39 | 71 (1.8×) | 118 (3.0×) | 242 (6.2×) | 490 (12.6×) | 841 (21.6×) | 1,653 (42.4×) |
| search: orders of a user | 39 | 70 (1.8×) | 111 (2.8×) | 221 (5.7×) | 442 (11.3×) | 887 (22.7×) | 1,765 (45.2×) |
| search: active orders of a user | 39 | 64 (1.7×) | 109 (2.8×) | 164 (4.3×) | 418 (10.8×) | 733 (19.0×) | 1,761 (45.7×) |
| search: orders of a DDA account | 39 | 64 (1.6×) | 110 (2.8×) | 195 (5.0×) | 534 (13.7×) | 882 (22.6×) | 1,763 (45.3×) |
| search: newest order per user | 19 | 26 (1.3×) | 41 (2.1×) | 38 (2.0×) | 44 (2.3×) | 35 (1.8×) | 28 (1.5×) |
| delete | 29 | 54 (1.9×) | 110 (3.8×) | 219 (7.6×) | 370 (12.8×) | 733 (25.5×) | 1,361 (47.3×) |

#### dynamodb — 10,000 orders

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 24 | 53 (2.2×) | 96 (4.0×) | 176 (7.3×) | 373 (15.5×) | 699 (29.1×) | 1,446 (60.1×) | 2,984 (124.1×) | 4,320 (179.6×) |
| create | 23 | 46 (2.0×) | 93 (4.0×) | 185 (8.0×) | 370 (16.1×) | 777 (33.8×) | 1,593 (69.4×) | 3,208 (139.7×) | 4,486 (195.4×) |
| load by id | 24 | 48 (2.0×) | 100 (4.2×) | 191 (8.0×) | 409 (17.0×) | 786 (32.7×) | 1,611 (67.0×) | 3,296 (137.1×) | 5,932 (246.8×) |
| update (version check) | 23 | 46 (2.0×) | 92 (4.0×) | 183 (7.9×) | 370 (16.0×) | 747 (32.4×) | 1,577 (68.4×) | 3,247 (140.9×) | 6,337 (275.1×) |
| search: lookup(user, type) | 23 | 49 (2.1×) | 103 (4.4×) | 200 (8.5×) | 419 (17.9×) | 841 (35.9×) | 1,681 (71.8×) | 3,341 (142.6×) | 5,862 (250.3×) |
| search: orders of a user | 23 | 49 (2.1×) | 95 (4.0×) | 193 (8.2×) | 422 (18.0×) | 799 (34.0×) | 1,635 (69.6×) | 3,349 (142.7×) | 5,961 (254.0×) |
| search: active orders of a user | 23 | 51 (2.2×) | 101 (4.3×) | 202 (8.6×) | 419 (17.9×) | 834 (35.6×) | 1,608 (68.7×) | 3,279 (140.1×) | 6,101 (260.5×) |
| search: orders of a DDA account | 23 | 51 (2.2×) | 95 (4.0×) | 210 (9.0×) | 420 (17.9×) | 795 (33.9×) | 1,702 (72.6×) | 3,226 (137.6×) | 5,121 (218.4×) |
| delete | 23 | 47 (2.0×) | 92 (4.0×) | 186 (8.0×) | 399 (17.3×) | 745 (32.3×) | 1,501 (65.0×) | 3,098 (134.1×) | 6,208 (268.7×) |

#### s3 — 10,000 orders

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 23 | 46 (2.0×) | 87 (3.8×) | 168 (7.3×) | 318 (13.8×) | 633 (27.4×) | 1,205 (52.3×) | 2,455 (106.5×) | 4,763 (206.6×) |
| create | 9 | 20 (2.2×) | 42 (4.5×) | 82 (8.8×) | 153 (16.5×) | 297 (31.8×) | 606 (65.0×) | 1,216 (130.5×) | 2,403 (257.9×) |
| load by id | 16 | 33 (2.1×) | 72 (4.5×) | 137 (8.5×) | 268 (16.6×) | 508 (31.5×) | 1,015 (62.9×) | 2,063 (127.8×) | 4,145 (256.8×) |
| update (version check) | 8 | 17 (2.1×) | 35 (4.2×) | 69 (8.4×) | 132 (16.0×) | 270 (32.6×) | 543 (65.6×) | 1,004 (121.4×) | 1,982 (239.6×) |
| delete | 17 | 35 (2.1×) | 71 (4.1×) | 147 (8.6×) | 262 (15.3×) | 556 (32.5×) | 1,048 (61.2×) | 2,004 (117.1×) | 4,114 (240.4×) |

#### s3-express — 10,000 orders

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 39 | 45 (1.2×) | 98 (2.5×) | 195 (5.0×) | 351 (8.9×) | 708 (18.0×) | 1,513 (38.6×) | 2,749 (70.1×) | 5,789 (147.6×) |
| create | 19 | 24 (1.3×) | 48 (2.5×) | 95 (5.0×) | 189 (10.0×) | 382 (20.3×) | 760 (40.3×) | 1,565 (83.0×) | 3,159 (167.5×) |
| load by id | 36 | 46 (1.3×) | 92 (2.6×) | 183 (5.1×) | 366 (10.3×) | 741 (20.8×) | 1,550 (43.5×) | 3,012 (84.6×) | 6,114 (171.7×) |
| update (version check) | 19 | 24 (1.3×) | 48 (2.5×) | 95 (5.0×) | 192 (10.1×) | 383 (20.3×) | 760 (40.2×) | 1,609 (85.0×) | 3,182 (168.2×) |
| delete | 37 | 56 (1.5×) | 94 (2.6×) | 188 (5.1×) | 371 (10.2×) | 783 (21.4×) | 1,475 (40.4×) | 2,957 (81.0×) | 6,228 (170.5×) |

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
| aurora-postgres | 0.5–2 ACU × 18 min (the run, then 15 idle minutes until it pauses) at $0.12 per ACU-hour; I/O ($0.20 per million) adds a few cents at most | 0.02–0.07 |
| aurora-mysql | 0.5–2 ACU × 18 min (the run, then 15 idle minutes until it pauses) at $0.12 per ACU-hour; I/O ($0.20 per million) adds a few cents at most | 0.02–0.07 |
| dynamodb | 72,640 writes × 3 write units (table + 2 indexes) at $0.625 per million; 155,710 read units at $0.125 per million. Twice as much if an order is over 1 KB | 0.156 |
| s3 | 51,860 PUTs at $0.005 per 1 000; 41,540 GET/HEADs at $0.0004 per 1 000; DELETEs are free. PUTs are most of it: 10 000 orders ≈ $0.10 | 0.276 |
| s3-express | 51,860 PUTs at $0.00113 per 1 000; 41,540 GET/HEADs at $0.00003 per 1 000; $0.0032 per GB uploaded; DELETEs are free. About a quarter of S3 Standard | 0.060 |
| **total** | | **0.64** |

**Paid every month while the stack `aurora-benchmark` exists, with or without runs:** about $8.10 — for each of the two Aurora clusters (PostgreSQL, MySQL) its public IPv4 address ($0.005 an hour) and its password in Secrets Manager ($0.40), and Aurora storage ($0.10 per GB-month, a few cents here). DynamoDB and the two S3 buckets cost nothing idle: the benchmark deletes what it wrote. The workflow **aurora** → `down` deletes everything and stops these costs; the next run of **aurora-benchmark** creates it again (about 10 minutes).

A run of the same code against the same AWS services gives about the same numbers: run it again when something changes (the code, the region, instance sizes, an AWS release), not to see the same table twice.

### Local databases (on the runner)

#### h2

- H2 2.4.240 in memory, in the JVM of the test; its own table (columns + JSON), not the Postgres schema
- start / first connection: 0.6 s
- filled to 1,000 orders: 1,000 creates in 0.3 s, 3,566 ops/s with 32 threads
- filled to 10,000 orders: 9,000 creates in 0.3 s, 31,850 ops/s with 32 threads

1,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 71,873 | 82,463 (1.1×) | 57,846 (0.8×) | 62,823 (0.9×) | 45,472 (0.6×) | 167,730 (2.3×) |
| create | 7,101 | 6,882 (1.0×) | 12,059 (1.7×) | 15,464 (2.2×) | 29,035 (4.1×) | 26,165 (3.7×) |
| load by id | 8,109 | 25,007 (3.1×) | 36,994 (4.6×) | 25,827 (3.2×) | 28,563 (3.5×) | 42,775 (5.3×) |
| update (version check) | 4,822 | 7,467 (1.5×) | 10,871 (2.3×) | 16,273 (3.4×) | 16,617 (3.4×) | 20,552 (4.3×) |
| search: lookup(user, type) | 7,893 | 14,508 (1.8×) | 20,860 (2.6×) | 20,281 (2.6×) | 38,445 (4.9×) | 41,426 (5.2×) |
| search: orders of a user | 3,412 | 8,467 (2.5×) | 8,695 (2.5×) | 9,517 (2.8×) | 12,286 (3.6×) | 19,523 (5.7×) |
| search: active orders of a user | 4,767 | 7,786 (1.6×) | 7,342 (1.5×) | 12,362 (2.6×) | 11,172 (2.3×) | 17,149 (3.6×) |
| search: orders of a DDA account | 5,308 | 8,878 (1.7×) | 7,579 (1.4×) | 10,799 (2.0×) | 15,035 (2.8×) | 12,738 (2.4×) |
| search: newest order per user | 317 | 617 (1.9×) | 625 (2.0×) | 1,313 (4.1×) | 1,005 (3.2×) | 1,226 (3.9×) |
| delete | 14,320 | 39,921 (2.8×) | 41,275 (2.9×) | 34,912 (2.4×) | 37,667 (2.6×) | 58,476 (4.1×) |

1,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.0 / 0.0 | 0.0 / 0.1 | 0.0 / 0.1 | 0.0 / 1.0 | 0.0 / 2.0 | 0.0 / 0.0 |
| create | 0.1 / 0.2 | 0.1 / 2.5 | 0.1 / 0.6 | 0.1 / 1.7 | 0.1 / 5.0 | 0.1 / 4.3 |
| load by id | 0.1 / 0.2 | 0.1 / 0.4 | 0.0 / 0.2 | 0.0 / 0.9 | 0.0 / 0.5 | 0.0 / 0.1 |
| update (version check) | 0.2 / 0.4 | 0.1 / 2.2 | 0.1 / 3.7 | 0.1 / 3.1 | 0.1 / 7.7 | 0.1 / 10.3 |
| search: lookup(user, type) | 0.1 / 0.2 | 0.1 / 0.9 | 0.0 / 0.4 | 0.0 / 1.2 | 0.0 / 2.1 | 0.0 / 0.2 |
| search: orders of a user | 0.3 / 0.5 | 0.2 / 0.5 | 0.2 / 4.2 | 0.2 / 6.2 | 0.1 / 9.0 | 0.1 / 6.2 |
| search: active orders of a user | 0.2 / 0.3 | 0.2 / 1.2 | 0.2 / 5.3 | 0.2 / 5.5 | 0.1 / 6.2 | 0.1 / 19.6 |
| search: orders of a DDA account | 0.2 / 0.3 | 0.2 / 0.4 | 0.2 / 4.3 | 0.2 / 5.2 | 0.1 / 5.5 | 0.1 / 13.1 |
| search: newest order per user | 2.7 / 6.7 | 2.4 / 4.0 | 1.9 / 10.5 | 1.8 / 8.1 | 1.9 / 9.5 | 4.7 / 10.7 |
| delete | 0.0 / 0.4 | 0.0 / 0.1 | 0.0 / 0.1 | 0.0 / 2.7 | 0.0 / 0.1 | 0.0 / 0.1 |

10,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 160,960 | 163,290 (1.0×) | 91,828 (0.6×) | 215,082 (1.3×) | 190,130 (1.2×) | 407,334 (2.5×) |
| create | 23,798 | 24,136 (1.0×) | 18,022 (0.8×) | 21,663 (0.9×) | 36,643 (1.5×) | 47,677 (2.0×) |
| load by id | 34,636 | 45,263 (1.3×) | 24,425 (0.7×) | 72,192 (2.1×) | 94,071 (2.7×) | 88,334 (2.6×) |
| update (version check) | 17,342 | 20,706 (1.2×) | 16,877 (1.0×) | 35,114 (2.0×) | 27,045 (1.6×) | 37,012 (2.1×) |
| search: lookup(user, type) | 21,183 | 37,060 (1.7×) | 47,915 (2.3×) | 52,831 (2.5×) | 82,553 (3.9×) | 69,237 (3.3×) |
| search: orders of a user | 8,229 | 14,656 (1.8×) | 10,648 (1.3×) | 22,694 (2.8×) | 18,531 (2.3×) | 15,062 (1.8×) |
| search: active orders of a user | 8,178 | 15,720 (1.9×) | 10,258 (1.3×) | 21,267 (2.6×) | 21,694 (2.7×) | 18,101 (2.2×) |
| search: orders of a DDA account | 5,722 | 11,714 (2.0×) | 11,494 (2.0×) | 18,110 (3.2×) | 21,165 (3.7×) | 28,881 (5.0×) |
| search: newest order per user | 85 | 138 (1.6×) | 160 (1.9×) | 244 (2.9×) | 156 (1.8×) | 244 (2.9×) |
| delete | 36,802 | 54,765 (1.5×) | 39,479 (1.1×) | 15,998 (0.4×) | 114,192 (3.1×) | 130,588 (3.5×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.0 / 0.0 | 0.0 / 0.0 | 0.0 / 0.2 | 0.0 / 0.0 | 0.0 / 0.0 | 0.0 / 0.0 |
| create | 0.0 / 0.1 | 0.0 / 0.4 | 0.1 / 1.5 | 0.0 / 1.0 | 0.0 / 3.8 | 0.0 / 0.5 |
| load by id | 0.0 / 0.1 | 0.0 / 0.3 | 0.0 / 0.1 | 0.0 / 0.1 | 0.0 / 0.1 | 0.0 / 0.0 |
| update (version check) | 0.1 / 0.1 | 0.1 / 0.2 | 0.1 / 3.0 | 0.0 / 0.1 | 0.0 / 3.1 | 0.0 / 0.1 |
| search: lookup(user, type) | 0.0 / 0.1 | 0.0 / 0.4 | 0.0 / 0.3 | 0.0 / 0.3 | 0.0 / 0.1 | 0.0 / 0.2 |
| search: orders of a user | 0.1 / 0.1 | 0.1 / 0.2 | 0.1 / 1.2 | 0.1 / 0.5 | 0.1 / 5.9 | 0.1 / 8.3 |
| search: active orders of a user | 0.1 / 0.2 | 0.1 / 0.5 | 0.1 / 2.2 | 0.1 / 2.0 | 0.1 / 3.2 | 0.1 / 11.4 |
| search: orders of a DDA account | 0.1 / 0.6 | 0.1 / 0.2 | 0.1 / 0.2 | 0.1 / 2.1 | 0.1 / 3.1 | 0.1 / 5.8 |
| search: newest order per user | 11.5 / 14.9 | 13.2 / 18.8 | 17.8 / 28.8 | 23.6 / 38.0 | 63.5 / 85.3 | 73.7 / 91.3 |
| delete | 0.0 / 0.1 | 0.0 / 0.2 | 0.0 / 0.3 | 0.0 / 7.2 | 0.0 / 0.1 | 0.0 / 1.0 |

#### embedded-postgres

- Zonky EmbeddedPostgres on the runner, PostgreSQL 17.6 on x86_64-pc-linux-gnu, compiled by gcc (Ubuntu 7.5.0-3ubuntu1~18.04) 7.5.0, 64-bit
- start / first connection: 2.1 s
- filled to 1,000 orders: 1,000 creates in 0.1 s, 8,100 ops/s with 32 threads
- filled to 10,000 orders: 9,000 creates in 0.4 s, 25,686 ops/s with 32 threads

1,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 17,954 | 32,676 (1.8×) | 38,266 (2.1×) | 53,277 (3.0×) | 30,651 (1.7×) | 57,635 (3.2×) |
| create | 6,573 | 10,982 (1.7×) | 9,972 (1.5×) | 17,548 (2.7×) | 15,036 (2.3×) | 17,059 (2.6×) |
| load by id | 12,111 | 17,374 (1.4×) | 16,269 (1.3×) | 22,328 (1.8×) | 25,100 (2.1×) | 34,706 (2.9×) |
| update (version check) | 5,442 | 11,338 (2.1×) | 10,088 (1.9×) | 10,037 (1.8×) | 16,153 (3.0×) | 17,564 (3.2×) |
| search: lookup(user, type) | 10,174 | 12,072 (1.2×) | 16,479 (1.6×) | 13,895 (1.4×) | 22,524 (2.2×) | 29,111 (2.9×) |
| search: orders of a user | 1,460 | 2,692 (1.8×) | 2,902 (2.0×) | 3,633 (2.5×) | 4,639 (3.2×) | 4,403 (3.0×) |
| search: active orders of a user | 1,608 | 2,376 (1.5×) | 3,117 (1.9×) | 3,044 (1.9×) | 4,356 (2.7×) | 4,794 (3.0×) |
| search: orders of a DDA account | 4,529 | 8,608 (1.9×) | 7,282 (1.6×) | 9,418 (2.1×) | 8,336 (1.8×) | 14,349 (3.2×) |
| search: newest order per user | 628 | 1,248 (2.0×) | 1,190 (1.9×) | 1,489 (2.4×) | 1,244 (2.0×) | 1,676 (2.7×) |
| delete | 15,315 | 25,162 (1.6×) | 29,903 (2.0×) | 33,719 (2.2×) | 51,120 (3.3×) | 60,456 (3.9×) |

1,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.0 / 0.8 | 0.0 / 0.3 | 0.1 / 1.0 | 0.1 / 0.5 | 0.1 / 1.8 | 0.1 / 1.4 |
| create | 0.1 / 0.3 | 0.2 / 0.5 | 0.2 / 1.5 | 0.3 / 2.8 | 0.3 / 6.3 | 0.5 / 10.8 |
| load by id | 0.1 / 0.2 | 0.1 / 0.6 | 0.2 / 0.8 | 0.1 / 2.7 | 0.2 / 3.3 | 0.3 / 3.3 |
| update (version check) | 0.2 / 0.6 | 0.1 / 0.3 | 0.3 / 1.3 | 0.5 / 1.8 | 0.5 / 3.5 | 0.7 / 7.1 |
| search: lookup(user, type) | 0.1 / 0.2 | 0.1 / 0.6 | 0.2 / 0.5 | 0.3 / 4.8 | 0.2 / 2.5 | 0.3 / 3.1 |
| search: orders of a user | 0.6 / 1.6 | 0.7 / 1.4 | 1.2 / 2.6 | 1.3 / 6.4 | 2.6 / 9.4 | 4.4 / 20.3 |
| search: active orders of a user | 0.6 / 0.9 | 0.6 / 4.9 | 1.1 / 3.2 | 2.0 / 5.9 | 2.7 / 8.4 | 5.2 / 19.6 |
| search: orders of a DDA account | 0.2 / 0.4 | 0.2 / 0.4 | 0.5 / 1.1 | 0.6 / 3.3 | 1.0 / 12.0 | 1.0 / 7.0 |
| search: newest order per user | 1.2 / 3.3 | 1.2 / 3.3 | 1.7 / 3.8 | 1.6 / 6.0 | 2.7 / 10.4 | 3.1 / 9.5 |
| delete | 0.0 / 0.5 | 0.0 / 0.3 | 0.0 / 1.0 | 0.1 / 2.1 | 0.1 / 1.0 | 0.2 / 1.7 |

10,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 30,573 | 36,207 (1.2×) | 27,955 (0.9×) | 53,690 (1.8×) | 51,386 (1.7×) | 70,673 (2.3×) |
| create | 8,740 | 14,146 (1.6×) | 13,867 (1.6×) | 15,527 (1.8×) | 24,041 (2.8×) | 25,728 (2.9×) |
| load by id | 12,829 | 28,021 (2.2×) | 28,631 (2.2×) | 23,891 (1.9×) | 38,482 (3.0×) | 50,757 (4.0×) |
| update (version check) | 7,209 | 13,967 (1.9×) | 15,046 (2.1×) | 24,163 (3.4×) | 19,963 (2.8×) | 27,692 (3.8×) |
| search: lookup(user, type) | 12,408 | 25,452 (2.1×) | 21,488 (1.7×) | 47,401 (3.8×) | 26,282 (2.1×) | 43,452 (3.5×) |
| search: orders of a user | 6,404 | 10,226 (1.6×) | 11,056 (1.7×) | 19,958 (3.1×) | 9,120 (1.4×) | 19,521 (3.0×) |
| search: active orders of a user | 5,281 | 9,091 (1.7×) | 5,794 (1.1×) | 15,893 (3.0×) | 14,958 (2.8×) | 15,892 (3.0×) |
| search: orders of a DDA account | 5,510 | 8,730 (1.6×) | 8,910 (1.6×) | 16,623 (3.0×) | 15,352 (2.8×) | 16,779 (3.0×) |
| search: newest order per user | 130 | 169 (1.3×) | 302 (2.3×) | 309 (2.4×) | 238 (1.8×) | 297 (2.3×) |
| delete | 28,831 | 41,339 (1.4×) | 80,025 (2.8×) | 59,814 (2.1×) | 38,428 (1.3×) | 73,015 (2.5×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.0 / 0.1 | 0.0 / 0.4 | 0.0 / 0.3 | 0.1 / 0.8 | 0.0 / 1.0 | 0.1 / 3.1 |
| create | 0.1 / 0.3 | 0.1 / 0.4 | 0.2 / 0.9 | 0.4 / 1.6 | 0.2 / 3.4 | 0.2 / 9.2 |
| load by id | 0.1 / 0.1 | 0.0 / 0.5 | 0.1 / 0.5 | 0.1 / 2.0 | 0.1 / 2.4 | 0.1 / 3.0 |
| update (version check) | 0.1 / 0.2 | 0.1 / 0.5 | 0.2 / 0.7 | 0.1 / 1.2 | 0.3 / 3.0 | 0.3 / 6.5 |
| search: lookup(user, type) | 0.1 / 0.1 | 0.1 / 0.6 | 0.1 / 0.6 | 0.1 / 0.9 | 0.2 / 2.4 | 0.3 / 3.2 |
| search: orders of a user | 0.2 / 0.3 | 0.2 / 0.4 | 0.2 / 0.6 | 0.2 / 1.1 | 1.0 / 11.0 | 1.0 / 4.0 |
| search: active orders of a user | 0.2 / 0.3 | 0.2 / 0.7 | 0.4 / 4.4 | 0.3 / 2.6 | 0.5 / 3.2 | 0.7 / 10.9 |
| search: orders of a DDA account | 0.2 / 0.2 | 0.2 / 1.3 | 0.3 / 1.1 | 0.2 / 1.5 | 0.6 / 3.0 | 0.9 / 5.1 |
| search: newest order per user | 7.1 / 10.3 | 11.9 / 16.1 | 11.0 / 18.7 | 21.6 / 35.0 | 40.4 / 47.2 | 58.5 / 73.8 |
| delete | 0.0 / 0.1 | 0.0 / 0.6 | 0.0 / 0.3 | 0.1 / 0.4 | 0.2 / 2.0 | 0.1 / 2.9 |

#### embedded-dynamodb

- DynamoDB Local (in-process, in memory) on the runner
- filled to 1,000 orders: 1,000 creates in 0.9 s, 1,127 ops/s with 32 threads
- filled to 10,000 orders: 9,000 creates in 1.7 s, 5,374 ops/s with 32 threads

1,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 8,078 | 4,996 (0.6×) | 12,432 (1.5×) | 10,954 (1.4×) | 14,260 (1.8×) | 16,757 (2.1×) |
| create | 2,846 | 2,843 (1.0×) | 2,469 (0.9×) | 3,129 (1.1×) | 3,618 (1.3×) | 2,400 (0.8×) |
| load by id | 5,577 | 9,774 (1.8×) | 8,067 (1.4×) | 11,735 (2.1×) | 13,117 (2.4×) | 14,645 (2.6×) |
| update (version check) | 2,502 | 2,878 (1.2×) | 1,753 (0.7×) | 3,125 (1.2×) | 3,513 (1.4×) | 4,988 (2.0×) |
| search: lookup(user, type) | 2,401 | 2,490 (1.0×) | 2,647 (1.1×) | 3,986 (1.7×) | 4,310 (1.8×) | 5,343 (2.2×) |
| search: orders of a user | 1,658 | 2,000 (1.2×) | 1,519 (0.9×) | 3,059 (1.8×) | 4,487 (2.7×) | 5,332 (3.2×) |
| search: active orders of a user | 1,351 | 2,174 (1.6×) | 2,543 (1.9×) | 3,564 (2.6×) | 3,192 (2.4×) | 4,797 (3.6×) |
| search: orders of a DDA account | 2,253 | 2,337 (1.0×) | 3,244 (1.4×) | 3,228 (1.4×) | 3,585 (1.6×) | 5,727 (2.5×) |
| delete | 4,461 | 4,737 (1.1×) | 4,263 (1.0×) | 5,434 (1.2×) | 7,232 (1.6×) | 8,417 (1.9×) |

1,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.1 / 0.5 | 0.1 / 2.0 | 0.3 / 0.6 | 0.6 / 3.0 | 1.0 / 2.2 | 2.0 / 3.4 |
| create | 0.3 / 0.9 | 0.7 / 2.3 | 1.6 / 2.4 | 2.4 / 3.4 | 3.9 / 9.4 | 11.7 / 32.8 |
| load by id | 0.1 / 1.3 | 0.2 / 0.3 | 0.4 / 2.1 | 0.5 / 2.4 | 1.2 / 1.3 | 2.2 / 2.3 |
| update (version check) | 0.4 / 0.8 | 0.7 / 0.9 | 1.7 / 7.3 | 2.5 / 2.9 | 4.4 / 5.4 | 5.8 / 10.6 |
| search: lookup(user, type) | 0.4 / 0.9 | 0.8 / 1.1 | 1.3 / 5.3 | 1.8 / 3.6 | 3.5 / 6.4 | 5.6 / 9.4 |
| search: orders of a user | 0.4 / 1.4 | 0.8 / 7.6 | 2.5 / 4.4 | 2.0 / 9.1 | 3.1 / 8.2 | 5.5 / 9.2 |
| search: active orders of a user | 0.8 / 0.9 | 0.8 / 1.7 | 1.2 / 3.3 | 2.0 / 4.8 | 3.6 / 21.4 | 6.1 / 14.2 |
| search: orders of a DDA account | 0.4 / 1.2 | 0.7 / 5.1 | 1.2 / 2.0 | 2.2 / 4.2 | 4.3 / 6.9 | 5.3 / 7.9 |
| delete | 0.2 / 0.4 | 0.4 / 0.7 | 0.6 / 5.3 | 1.4 / 3.6 | 1.8 / 4.0 | 3.4 / 5.3 |

10,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 14,142 | 20,083 (1.4×) | 23,644 (1.7×) | 16,407 (1.2×) | 17,056 (1.2×) | 23,365 (1.7×) |
| create | 5,387 | 6,284 (1.2×) | 6,753 (1.3×) | 5,691 (1.1×) | 6,661 (1.2×) | 6,486 (1.2×) |
| load by id | 11,082 | 15,557 (1.4×) | 15,119 (1.4×) | 20,289 (1.8×) | 17,701 (1.6×) | 16,102 (1.5×) |
| update (version check) | 4,408 | 6,069 (1.4×) | 6,049 (1.4×) | 6,506 (1.5×) | 6,380 (1.4×) | 6,108 (1.4×) |
| search: lookup(user, type) | 3,098 | 4,691 (1.5×) | 5,372 (1.7×) | 5,351 (1.7×) | 5,226 (1.7×) | 5,624 (1.8×) |
| search: orders of a user | 3,004 | 4,784 (1.6×) | 5,419 (1.8×) | 5,951 (2.0×) | 4,867 (1.6×) | 5,752 (1.9×) |
| search: active orders of a user | 2,358 | 4,625 (2.0×) | 4,371 (1.9×) | 5,552 (2.4×) | 5,565 (2.4×) | 5,730 (2.4×) |
| search: orders of a DDA account | 2,988 | 4,850 (1.6×) | 4,783 (1.6×) | 5,382 (1.8×) | 5,760 (1.9×) | 4,858 (1.6×) |
| delete | 6,283 | 8,670 (1.4×) | 7,005 (1.1×) | 8,792 (1.4×) | 8,399 (1.3×) | 9,240 (1.5×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.1 / 0.1 | 0.1 / 0.2 | 0.2 / 0.3 | 0.4 / 1.6 | 0.7 / 1.7 | 1.3 / 1.3 |
| create | 0.2 / 0.2 | 0.3 / 0.5 | 0.6 / 0.7 | 1.4 / 1.7 | 2.4 / 2.5 | 4.7 / 7.6 |
| load by id | 0.1 / 0.1 | 0.1 / 0.2 | 0.2 / 0.3 | 0.4 / 0.4 | 0.9 / 1.0 | 2.0 / 2.1 |
| update (version check) | 0.2 / 0.4 | 0.3 / 2.1 | 0.6 / 1.0 | 1.2 / 1.4 | 2.4 / 4.6 | 5.1 / 6.2 |
| search: lookup(user, type) | 0.3 / 0.5 | 0.4 / 0.5 | 0.6 / 1.8 | 1.4 / 3.6 | 2.8 / 5.0 | 5.4 / 7.6 |
| search: orders of a user | 0.3 / 0.4 | 0.4 / 0.5 | 0.7 / 0.9 | 1.3 / 1.4 | 3.2 / 5.8 | 5.4 / 7.7 |
| search: active orders of a user | 0.4 / 0.5 | 0.4 / 0.5 | 0.8 / 2.8 | 1.4 / 2.1 | 2.7 / 4.7 | 5.4 / 7.4 |
| search: orders of a DDA account | 0.3 / 0.5 | 0.4 / 2.1 | 0.8 / 0.9 | 1.4 / 3.4 | 2.7 / 4.5 | 5.3 / 11.3 |
| delete | 0.2 / 0.2 | 0.2 / 0.3 | 0.6 / 0.7 | 0.9 / 0.9 | 1.8 / 2.3 | 3.5 / 5.1 |

#### embedded-mongo

- mongod started by Flapdoodle on this machine, MongoDB 8.0.23, one document per order, the payload as a sub-document
- filled to 1,000 orders: 1,000 creates in 0.3 s, 3,954 ops/s with 32 threads
- filled to 10,000 orders: 9,000 creates in 0.5 s, 19,044 ops/s with 32 threads

1,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 9,547 | 22,346 (2.3×) | 8,084 (0.8×) | 18,265 (1.9×) | 18,392 (1.9×) | 25,029 (2.6×) |
| create | 4,337 | 8,280 (1.9×) | 8,239 (1.9×) | 10,095 (2.3×) | 11,514 (2.7×) | 11,611 (2.7×) |
| load by id | 4,662 | 8,870 (1.9×) | 8,599 (1.8×) | 9,839 (2.1×) | 8,959 (1.9×) | 15,024 (3.2×) |
| update (version check) | 2,460 | 4,683 (1.9×) | 4,329 (1.8×) | 5,966 (2.4×) | 4,788 (1.9×) | 7,033 (2.9×) |
| search: lookup(user, type) | 2,751 | 6,340 (2.3×) | 6,633 (2.4×) | 8,820 (3.2×) | 7,557 (2.7×) | 10,854 (3.9×) |
| search: orders of a user | 1,909 | 4,166 (2.2×) | 3,895 (2.0×) | 8,295 (4.3×) | 5,241 (2.7×) | 7,288 (3.8×) |
| search: active orders of a user | 2,150 | 3,965 (1.8×) | 4,601 (2.1×) | 7,585 (3.5×) | 5,099 (2.4×) | 6,121 (2.8×) |
| search: orders of a DDA account | 2,319 | 2,895 (1.2×) | 5,503 (2.4×) | 7,732 (3.3×) | 5,157 (2.2×) | 6,700 (2.9×) |
| search: newest order per user | 515 | 551 (1.1×) | 1,153 (2.2×) | 1,292 (2.5×) | 989 (1.9×) | 947 (1.8×) |
| delete | 6,618 | 4,449 (0.7×) | 15,174 (2.3×) | 13,728 (2.1×) | 14,079 (2.1×) | 17,145 (2.6×) |

1,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.1 / 0.5 | 0.1 / 0.5 | 0.1 / 5.0 | 0.1 / 3.8 | 0.2 / 4.4 | 0.5 / 5.8 |
| create | 0.2 / 0.6 | 0.2 / 0.8 | 0.3 / 1.8 | 0.5 / 4.9 | 0.4 / 6.1 | 1.9 / 6.9 |
| load by id | 0.2 / 0.4 | 0.2 / 0.5 | 0.2 / 0.8 | 0.6 / 4.0 | 0.7 / 6.1 | 1.3 / 6.2 |
| update (version check) | 0.4 / 0.6 | 0.4 / 1.3 | 0.4 / 4.3 | 1.0 / 5.5 | 2.7 / 8.1 | 3.1 / 11.2 |
| search: lookup(user, type) | 0.3 / 0.7 | 0.3 / 0.6 | 0.6 / 0.9 | 0.6 / 4.8 | 1.7 / 6.6 | 2.4 / 7.3 |
| search: orders of a user | 0.5 / 0.7 | 0.4 / 1.3 | 0.6 / 2.4 | 0.8 / 2.0 | 2.1 / 8.6 | 3.4 / 13.4 |
| search: active orders of a user | 0.5 / 0.6 | 0.5 / 0.6 | 0.6 / 3.1 | 0.9 / 1.9 | 2.4 / 10.8 | 4.1 / 10.5 |
| search: orders of a DDA account | 0.4 / 0.6 | 0.6 / 2.3 | 0.5 / 1.7 | 0.7 / 4.0 | 2.7 / 7.2 | 3.7 / 11.4 |
| search: newest order per user | 1.7 / 3.0 | 2.7 / 4.7 | 2.7 / 4.6 | 4.7 / 8.0 | 9.3 / 13.4 | 21.2 / 31.4 |
| delete | 0.1 / 0.5 | 0.2 / 3.1 | 0.2 / 1.0 | 0.3 / 4.0 | 0.6 / 5.9 | 1.0 / 8.0 |

10,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 26,968 | 38,294 (1.4×) | 44,168 (1.6×) | 55,357 (2.1×) | 56,265 (2.1×) | 32,430 (1.2×) |
| create | 15,381 | 15,354 (1.0×) | 23,490 (1.5×) | 33,399 (2.2×) | 18,664 (1.2×) | 25,464 (1.7×) |
| load by id | 10,555 | 10,362 (1.0×) | 16,387 (1.6×) | 25,161 (2.4×) | 14,019 (1.3×) | 21,290 (2.0×) |
| update (version check) | 6,560 | 7,119 (1.1×) | 6,836 (1.0×) | 10,889 (1.7×) | 10,326 (1.6×) | 11,255 (1.7×) |
| search: lookup(user, type) | 7,353 | 9,273 (1.3×) | 6,970 (0.9×) | 10,751 (1.5×) | 9,265 (1.3×) | 10,917 (1.5×) |
| search: orders of a user | 3,025 | 4,666 (1.5×) | 4,460 (1.5×) | 6,344 (2.1×) | 7,474 (2.5×) | 6,842 (2.3×) |
| search: active orders of a user | 2,685 | 4,381 (1.6×) | 4,146 (1.5×) | 7,951 (3.0×) | 7,365 (2.7×) | 8,332 (3.1×) |
| search: orders of a DDA account | 3,321 | 3,882 (1.2×) | 3,937 (1.2×) | 8,139 (2.5×) | 6,317 (1.9×) | 9,451 (2.8×) |
| search: newest order per user | 62 | 97 (1.6×) | 158 (2.6×) | 145 (2.4×) | 119 (1.9×) | 141 (2.3×) |
| delete | 10,360 | 18,624 (1.8×) | 28,947 (2.8×) | 36,615 (3.5×) | 32,341 (3.1×) | 25,265 (2.4×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.0 / 0.2 | 0.0 / 0.3 | 0.1 / 0.2 | 0.1 / 0.8 | 0.1 / 2.0 | 0.3 / 5.4 |
| create | 0.1 / 0.1 | 0.1 / 0.4 | 0.1 / 0.4 | 0.2 / 0.5 | 0.3 / 5.3 | 0.9 / 4.3 |
| load by id | 0.1 / 0.2 | 0.2 / 0.8 | 0.1 / 0.9 | 0.2 / 0.9 | 1.0 / 3.0 | 0.7 / 7.4 |
| update (version check) | 0.1 / 0.3 | 0.2 / 0.9 | 0.4 / 1.3 | 0.4 / 3.8 | 0.9 / 8.3 | 1.8 / 7.6 |
| search: lookup(user, type) | 0.1 / 0.3 | 0.2 / 0.4 | 0.3 / 3.0 | 0.5 / 4.3 | 1.2 / 6.1 | 2.0 / 7.2 |
| search: orders of a user | 0.3 / 0.4 | 0.4 / 1.0 | 0.6 / 2.5 | 0.7 / 4.3 | 1.5 / 7.0 | 2.9 / 20.2 |
| search: active orders of a user | 0.3 / 1.0 | 0.4 / 1.0 | 0.7 / 1.7 | 0.8 / 2.2 | 1.7 / 6.6 | 3.2 / 9.3 |
| search: orders of a DDA account | 0.3 / 0.4 | 0.5 / 0.8 | 0.7 / 4.0 | 0.8 / 3.7 | 1.6 / 7.7 | 3.0 / 7.3 |
| search: newest order per user | 14.1 / 29.8 | 18.0 / 28.4 | 24.5 / 27.6 | 42.9 / 76.3 | 101.0 / 128.7 | 201.2 / 225.9 |
| delete | 0.1 / 0.2 | 0.1 / 0.4 | 0.1 / 0.4 | 0.2 / 0.7 | 0.3 / 1.5 | 0.5 / 10.3 |

#### docker-mysql

- MySQL in Docker (Testcontainers) on this machine, MySQL 8.0.46
- start / first connection: 17.2 s
- filled to 1,000 orders: 1,000 creates in 0.9 s, 1,171 ops/s with 32 threads
- filled to 10,000 orders: 9,000 creates in 1.1 s, 7,890 ops/s with 32 threads

1,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 6,015 | 11,482 (1.9×) | 10,190 (1.7×) | 13,571 (2.3×) | 17,111 (2.8×) | 35,369 (5.9×) |
| create | 1,079 | 2,150 (2.0×) | 3,172 (2.9×) | 3,195 (3.0×) | 6,115 (5.7×) | 7,130 (6.6×) |
| load by id | 3,957 | 6,591 (1.7×) | 7,459 (1.9×) | 8,586 (2.2×) | 10,347 (2.6×) | 16,844 (4.3×) |
| update (version check) | 1,102 | 1,945 (1.8×) | 2,115 (1.9×) | 3,918 (3.6×) | 4,466 (4.1×) | 7,244 (6.6×) |
| search: lookup(user, type) | 2,953 | 4,718 (1.6×) | 7,915 (2.7×) | 8,416 (2.9×) | 9,959 (3.4×) | 10,814 (3.7×) |
| search: orders of a user | 2,540 | 2,750 (1.1×) | 5,613 (2.2×) | 5,860 (2.3×) | 7,298 (2.9×) | 10,912 (4.3×) |
| search: active orders of a user | 2,175 | 3,508 (1.6×) | 6,856 (3.2×) | 6,163 (2.8×) | 8,583 (3.9×) | 8,727 (4.0×) |
| search: orders of a DDA account | 2,752 | 5,262 (1.9×) | 5,185 (1.9×) | 6,337 (2.3×) | 9,520 (3.5×) | 9,895 (3.6×) |
| search: newest order per user | 504 | 744 (1.5×) | 1,204 (2.4×) | 889 (1.8×) | 728 (1.4×) | 997 (2.0×) |
| delete | 1,403 | 2,589 (1.8×) | 4,105 (2.9×) | 3,430 (2.4×) | 7,968 (5.7×) | 7,640 (5.4×) |

1,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.2 / 0.4 | 0.1 / 1.2 | 0.2 / 2.7 | 0.4 / 1.3 | 0.4 / 2.6 | 0.6 / 2.5 |
| create | 0.9 / 1.6 | 0.9 / 1.7 | 1.2 / 2.1 | 2.1 / 6.2 | 2.3 / 5.3 | 4.0 / 8.1 |
| load by id | 0.2 / 0.8 | 0.2 / 0.8 | 0.4 / 1.2 | 0.6 / 2.1 | 1.0 / 6.9 | 1.0 / 3.7 |
| update (version check) | 0.9 / 1.3 | 1.0 / 1.6 | 1.5 / 8.0 | 1.8 / 3.5 | 3.3 / 6.1 | 3.9 / 7.4 |
| search: lookup(user, type) | 0.3 / 1.0 | 0.4 / 0.8 | 0.4 / 1.3 | 0.6 / 2.8 | 1.3 / 3.2 | 1.7 / 7.6 |
| search: orders of a user | 0.4 / 0.5 | 0.5 / 9.0 | 0.5 / 1.2 | 1.0 / 4.2 | 1.6 / 4.8 | 2.1 / 6.6 |
| search: active orders of a user | 0.4 / 1.4 | 0.5 / 1.0 | 0.5 / 0.8 | 1.2 / 3.2 | 1.3 / 5.5 | 2.3 / 13.5 |
| search: orders of a DDA account | 0.4 / 0.4 | 0.3 / 0.7 | 0.6 / 1.7 | 0.9 / 2.4 | 1.0 / 7.6 | 2.4 / 8.5 |
| search: newest order per user | 1.7 / 3.3 | 2.6 / 2.9 | 2.7 / 5.6 | 5.7 / 11.8 | 12.3 / 20.6 | 21.9 / 27.9 |
| delete | 0.7 / 1.5 | 0.7 / 1.3 | 0.9 / 1.4 | 2.0 / 4.2 | 1.8 / 4.0 | 3.9 / 6.9 |

10,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 13,341 | 17,771 (1.3×) | 26,906 (2.0×) | 19,743 (1.5×) | 26,042 (2.0×) | 43,828 (3.3×) |
| create | 1,164 | 2,158 (1.9×) | 2,833 (2.4×) | 3,991 (3.4×) | 5,591 (4.8×) | 7,487 (6.4×) |
| load by id | 7,123 | 12,445 (1.7×) | 17,389 (2.4×) | 18,876 (2.7×) | 21,519 (3.0×) | 20,692 (2.9×) |
| update (version check) | 1,142 | 2,221 (1.9×) | 2,929 (2.6×) | 3,514 (3.1×) | 5,143 (4.5×) | 7,055 (6.2×) |
| search: lookup(user, type) | 4,480 | 7,721 (1.7×) | 11,182 (2.5×) | 10,831 (2.4×) | 13,146 (2.9×) | 13,765 (3.1×) |
| search: orders of a user | 2,867 | 5,247 (1.8×) | 8,694 (3.0×) | 8,847 (3.1×) | 10,857 (3.8×) | 10,783 (3.8×) |
| search: active orders of a user | 2,908 | 6,008 (2.1×) | 8,299 (2.9×) | 8,533 (2.9×) | 9,233 (3.2×) | 9,766 (3.4×) |
| search: orders of a DDA account | 3,781 | 5,966 (1.6×) | 8,921 (2.4×) | 9,643 (2.6×) | 9,738 (2.6×) | 11,715 (3.1×) |
| search: newest order per user | 57 | 113 (2.0×) | 114 (2.0×) | 123 (2.1×) | 130 (2.3×) | 126 (2.2×) |
| delete | 1,587 | 2,672 (1.7×) | 1,613 (1.0×) | 3,445 (2.2×) | 6,302 (4.0×) | 7,590 (4.8×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 |
|---|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.1 / 0.1 | 0.1 / 0.6 | 0.1 / 0.6 | 0.2 / 1.0 | 0.4 / 1.3 | 0.5 / 2.1 |
| create | 0.8 / 1.8 | 0.8 / 2.1 | 1.2 / 3.2 | 1.8 / 3.7 | 2.6 / 5.1 | 3.7 / 9.1 |
| load by id | 0.1 / 0.5 | 0.1 / 0.7 | 0.2 / 0.5 | 0.3 / 0.8 | 0.5 / 2.0 | 1.0 / 3.0 |
| update (version check) | 0.8 / 1.9 | 0.8 / 1.5 | 1.3 / 2.1 | 2.1 / 4.0 | 2.9 / 4.7 | 3.7 / 12.4 |
| search: lookup(user, type) | 0.2 / 0.4 | 0.2 / 0.6 | 0.3 / 0.5 | 0.5 / 2.5 | 0.8 / 2.8 | 1.4 / 9.7 |
| search: orders of a user | 0.3 / 0.5 | 0.3 / 2.9 | 0.4 / 0.7 | 0.8 / 1.8 | 1.2 / 3.1 | 2.3 / 6.8 |
| search: active orders of a user | 0.3 / 0.5 | 0.3 / 0.6 | 0.4 / 0.8 | 0.8 / 1.7 | 1.3 / 4.5 | 2.4 / 10.0 |
| search: orders of a DDA account | 0.3 / 0.4 | 0.3 / 0.5 | 0.4 / 0.7 | 0.6 / 1.5 | 1.2 / 3.5 | 2.1 / 5.4 |
| search: newest order per user | 16.7 / 22.9 | 17.0 / 22.5 | 26.5 / 51.2 | 54.4 / 71.1 | 96.9 / 118.6 | 225.8 / 253.3 |
| delete | 0.6 / 1.1 | 0.7 / 1.3 | 1.3 / 29.0 | 2.1 / 4.4 | 2.1 / 4.9 | 3.7 / 9.3 |

### Cloud databases

#### aurora-postgres

- remote jdbc:postgresql://aurora-benchmark.cluster-cy5m4equeyfg.us-east-1.rds.amazonaws.com:5432/benchdb, PostgreSQL 17.6 on aarch64-unknown-linux-gnu, compiled by aarch64-unknown-linux-gnu-gcc (GCC) 10.5.0, 64-bit
- start / first connection: 15.0 s
- filled to 1,000 orders: 1,000 creates in 3.2 s, 314 ops/s with 128 threads
- filled to 10,000 orders: 9,000 creates in 4.8 s, 1,860 ops/s with 128 threads

1,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 37 | 73 (2.0×) | 117 (3.2×) | 207 (5.6×) | 418 (11.3×) | 768 (20.8×) | 1,526 (41.3×) | 3,072 (83.1×) |
| create | 33 | 66 (2.0×) | 95 (2.8×) | 184 (5.5×) | 377 (11.3×) | 671 (20.2×) | 1,075 (32.3×) | 2,123 (63.8×) |
| load by id | 37 | 74 (2.0×) | 96 (2.6×) | 217 (5.9×) | 435 (11.8×) | 801 (21.8×) | 1,563 (42.5×) | 3,038 (82.5×) |
| update (version check) | 33 | 68 (2.0×) | 91 (2.7×) | 183 (5.5×) | 369 (11.0×) | 685 (20.5×) | 1,025 (30.6×) | 2,158 (64.5×) |
| search: lookup(user, type) | 37 | 74 (2.0×) | 144 (3.9×) | 216 (5.9×) | 426 (11.6×) | 785 (21.4×) | 1,456 (39.7×) | 2,985 (81.4×) |
| search: orders of a user | 36 | 74 (2.0×) | 115 (3.2×) | 215 (5.9×) | 433 (11.9×) | 781 (21.5×) | 1,526 (41.9×) | 2,921 (80.2×) |
| search: active orders of a user | 36 | 73 (2.0×) | 103 (2.8×) | 216 (5.9×) | 426 (11.7×) | 800 (22.0×) | 1,560 (42.8×) | 2,636 (72.4×) |
| search: orders of a DDA account | 37 | 73 (2.0×) | 116 (3.2×) | 216 (5.9×) | 432 (11.8×) | 764 (20.9×) | 1,520 (41.6×) | 3,006 (82.3×) |
| search: newest order per user | 34 | 65 (1.9×) | 77 (2.3×) | 173 (5.2×) | 186 (5.5×) | 255 (7.6×) | 501 (14.9×) | 259 (7.7×) |
| delete | 35 | 69 (2.0×) | 108 (3.1×) | 199 (5.7×) | 382 (11.0×) | 708 (20.3×) | 1,394 (40.0×) | 2,296 (65.8×) |

1,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 26.9 / 29.0 | 26.8 / 33.5 | 27.8 / 65.5 | 32.4 / 65.8 | 32.6 / 66.8 | 32.6 / 66.3 | 32.6 / 66.0 | 32.6 / 66.2 |
| create | 29.2 / 38.2 | 29.0 / 54.7 | 34.7 / 68.1 | 35.0 / 59.8 | 36.0 / 61.7 | 38.6 / 68.9 | 53.4 / 95.3 | 50.9 / 97.5 |
| load by id | 27.0 / 30.3 | 26.9 / 27.2 | 36.3 / 80.1 | 29.0 / 36.9 | 32.6 / 39.9 | 32.6 / 40.4 | 32.6 / 55.6 | 32.7 / 56.0 |
| update (version check) | 29.1 / 40.4 | 28.9 / 36.3 | 34.8 / 68.5 | 35.1 / 60.1 | 35.3 / 59.9 | 37.2 / 66.8 | 45.7 / 123.1 | 49.4 / 110.6 |
| search: lookup(user, type) | 27.1 / 31.2 | 27.0 / 27.7 | 26.4 / 53.3 | 31.2 / 38.9 | 32.7 / 49.3 | 32.7 / 43.1 | 33.0 / 63.3 | 32.8 / 73.2 |
| search: orders of a user | 27.4 / 29.3 | 27.1 / 28.0 | 32.7 / 65.5 | 30.6 / 38.9 | 32.8 / 37.5 | 32.8 / 45.3 | 32.9 / 47.7 | 32.9 / 61.4 |
| search: active orders of a user | 27.3 / 28.1 | 27.0 / 29.7 | 33.1 / 69.2 | 30.7 / 37.5 | 32.8 / 43.1 | 32.9 / 42.1 | 32.8 / 51.7 | 33.1 / 102.1 |
| search: orders of a DDA account | 27.3 / 29.9 | 27.0 / 28.8 | 32.7 / 65.4 | 28.1 / 37.3 | 32.8 / 37.5 | 32.9 / 55.6 | 32.8 / 47.6 | 33.0 / 64.6 |
| search: newest order per user | 29.7 / 30.0 | 29.4 / 33.8 | 38.0 / 76.0 | 41.8 / 56.0 | 40.0 / 85.7 | 58.3 / 125.1 | 98.9 / 127.1 | 405.2 / 490.6 |
| delete | 28.5 / 31.4 | 28.2 / 38.0 | 33.7 / 51.3 | 34.0 / 54.1 | 34.4 / 66.5 | 37.7 / 68.5 | 36.0 / 65.9 | 41.3 / 88.1 |

10,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 41 | 79 (1.9×) | 138 (3.4×) | 207 (5.0×) | 493 (12.0×) | 829 (20.2×) | 1,543 (37.5×) | 2,818 (68.5×) |
| create | 38 | 67 (1.8×) | 124 (3.3×) | 197 (5.2×) | 404 (10.7×) | 700 (18.4×) | 1,217 (32.1×) | 2,119 (55.8×) |
| load by id | 41 | 73 (1.8×) | 124 (3.0×) | 209 (5.1×) | 447 (10.9×) | 770 (18.9×) | 1,522 (37.3×) | 2,859 (70.0×) |
| update (version check) | 38 | 69 (1.8×) | 118 (3.1×) | 186 (4.9×) | 394 (10.5×) | 773 (20.5×) | 1,267 (33.6×) | 1,776 (47.2×) |
| search: lookup(user, type) | 41 | 73 (1.8×) | 118 (2.9×) | 193 (4.7×) | 388 (9.5×) | 834 (20.5×) | 1,538 (37.8×) | 2,884 (71.0×) |
| search: orders of a user | 40 | 71 (1.8×) | 128 (3.2×) | 204 (5.1×) | 383 (9.5×) | 768 (19.1×) | 1,533 (38.2×) | 3,026 (75.4×) |
| search: active orders of a user | 41 | 69 (1.7×) | 114 (2.8×) | 192 (4.7×) | 384 (9.4×) | 766 (18.8×) | 1,525 (37.5×) | 3,164 (77.8×) |
| search: orders of a DDA account | 40 | 68 (1.7×) | 116 (2.9×) | 189 (4.7×) | 551 (13.6×) | 888 (21.9×) | 1,370 (33.8×) | 2,932 (72.4×) |
| search: newest order per user | 17 | 25 (1.5×) | 28 (1.6×) | 29 (1.7×) | 25 (1.5×) | 26 (1.5×) | 32 (1.9×) | 32 (1.9×) |
| delete | 36 | 67 (1.9×) | 111 (3.1×) | 267 (7.5×) | 432 (12.0×) | 722 (20.1×) | 1,262 (35.2×) | 2,379 (66.3×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 24.0 / 26.1 | 24.8 / 49.2 | 26.7 / 53.8 | 32.7 / 70.1 | 27.1 / 56.9 | 32.6 / 65.9 | 27.6 / 65.1 | 32.9 / 95.4 |
| create | 25.9 / 33.2 | 28.4 / 55.6 | 29.4 / 57.6 | 35.1 / 73.8 | 32.5 / 66.9 | 38.9 / 89.8 | 41.9 / 85.1 | 50.9 / 115.8 |
| load by id | 24.1 / 36.5 | 26.6 / 52.3 | 29.7 / 60.9 | 32.9 / 66.9 | 32.7 / 66.3 | 26.4 / 74.0 | 28.0 / 65.1 | 32.9 / 78.1 |
| update (version check) | 25.9 / 35.7 | 27.9 / 50.6 | 31.9 / 63.5 | 37.0 / 76.5 | 35.4 / 76.7 | 32.5 / 72.6 | 43.4 / 82.5 | 56.6 / 133.6 |
| search: lookup(user, type) | 24.1 / 36.3 | 26.7 / 52.6 | 30.7 / 61.8 | 35.6 / 73.6 | 33.0 / 71.5 | 32.7 / 67.5 | 27.8 / 65.2 | 33.0 / 76.1 |
| search: orders of a user | 24.2 / 48.6 | 26.9 / 52.6 | 29.4 / 59.0 | 36.8 / 79.0 | 36.6 / 74.3 | 35.6 / 74.0 | 33.2 / 74.4 | 32.9 / 49.4 |
| search: active orders of a user | 24.2 / 31.5 | 27.8 / 48.3 | 30.4 / 61.4 | 36.7 / 74.5 | 36.6 / 74.2 | 26.6 / 73.3 | 27.9 / 65.7 | 32.8 / 45.4 |
| search: orders of a DDA account | 24.4 / 25.3 | 28.6 / 53.9 | 32.8 / 66.0 | 24.2 / 73.9 | 26.2 / 53.8 | 28.7 / 62.2 | 35.8 / 74.0 | 33.2 / 66.4 |
| search: newest order per user | 51.9 / 123.7 | 56.4 / 163.5 | 123.3 / 193.5 | 266.9 / 341.9 | 581.5 / 642.8 | 1159.5 / 1229.3 | 1830.8 / 2026.9 | 3657.5 / 4000.6 |
| delete | 27.3 / 40.4 | 28.8 / 55.7 | 34.3 / 72.9 | 27.9 / 55.5 | 31.3 / 63.7 | 37.7 / 86.3 | 39.1 / 82.8 | 41.6 / 82.7 |

#### aurora-mysql

- remote jdbc:mysql://aurora-benchmark-mysql.cluster-cy5m4equeyfg.us-east-1.rds.amazonaws.com:3306/benchdb, MySQL 8.0.42 (Aurora MySQL 3.10.3)
- start / first connection: 12.4 s
- filled to 1,000 orders: 1,000 creates in 5.1 s, 197 ops/s with 64 threads
- filled to 10,000 orders: 9,000 creates in 7.2 s, 1,253 ops/s with 64 threads

1,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 40 | 67 (1.7×) | 107 (2.7×) | 211 (5.3×) | 445 (11.1×) | 879 (21.9×) | 1,692 (42.1×) |
| create | 28 | 46 (1.6×) | 94 (3.3×) | 174 (6.2×) | 342 (12.1×) | 566 (20.1×) | 1,429 (50.7×) |
| load by id | 36 | 54 (1.5×) | 106 (3.0×) | 222 (6.2×) | 442 (12.4×) | 757 (21.2×) | 1,774 (49.7×) |
| update (version check) | 27 | 54 (2.0×) | 101 (3.7×) | 177 (6.5×) | 326 (12.0×) | 709 (26.1×) | 1,410 (52.0×) |
| search: lookup(user, type) | 31 | 66 (2.1×) | 106 (3.4×) | 221 (7.1×) | 442 (14.2×) | 885 (28.5×) | 1,772 (57.2×) |
| search: orders of a user | 28 | 56 (2.0×) | 110 (3.9×) | 218 (7.7×) | 440 (15.4×) | 854 (30.0×) | 1,747 (61.4×) |
| search: active orders of a user | 28 | 53 (1.9×) | 110 (3.9×) | 219 (7.8×) | 438 (15.5×) | 801 (28.4×) | 1,762 (62.5×) |
| search: orders of a DDA account | 27 | 72 (2.6×) | 116 (4.3×) | 220 (8.1×) | 430 (15.9×) | 875 (32.4×) | 1,717 (63.5×) |
| search: newest order per user | 33 | 52 (1.6×) | 79 (2.4×) | 189 (5.7×) | 323 (9.7×) | 287 (8.6×) | 243 (7.3×) |
| delete | 27 | 42 (1.5×) | 93 (3.4×) | 164 (6.0×) | 347 (12.8×) | 619 (22.7×) | 1,417 (52.1×) |

1,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 24.9 / 25.7 | 29.3 / 55.1 | 34.4 / 69.0 | 31.3 / 69.0 | 29.3 / 58.7 | 29.2 / 60.0 | 30.3 / 62.6 |
| create | 35.4 / 42.5 | 41.7 / 65.6 | 39.5 / 67.5 | 41.8 / 65.4 | 41.3 / 60.9 | 45.5 / 94.7 | 44.2 / 56.9 |
| load by id | 27.7 / 30.5 | 36.1 / 69.7 | 34.6 / 69.3 | 31.2 / 36.4 | 29.3 / 36.1 | 31.3 / 69.2 | 30.0 / 37.2 |
| update (version check) | 35.9 / 46.3 | 35.8 / 55.2 | 35.7 / 63.1 | 41.5 / 71.0 | 41.6 / 61.7 | 43.0 / 54.9 | 44.1 / 56.1 |
| search: lookup(user, type) | 31.9 / 33.7 | 29.5 / 59.2 | 27.8 / 63.3 | 29.4 / 58.8 | 29.5 / 36.4 | 29.5 / 36.2 | 30.0 / 36.1 |
| search: orders of a user | 34.7 / 38.3 | 34.4 / 63.8 | 31.6 / 50.3 | 31.7 / 63.5 | 29.6 / 36.4 | 30.1 / 51.5 | 30.6 / 41.8 |
| search: active orders of a user | 35.1 / 36.0 | 36.3 / 70.0 | 32.8 / 68.5 | 30.1 / 37.3 | 29.7 / 36.9 | 31.3 / 65.2 | 30.1 / 36.3 |
| search: orders of a DDA account | 36.6 / 39.0 | 27.1 / 50.4 | 31.6 / 54.9 | 31.6 / 36.6 | 29.7 / 40.3 | 29.5 / 38.6 | 30.2 / 37.3 |
| search: newest order per user | 27.3 / 52.2 | 31.5 / 60.9 | 36.9 / 74.4 | 38.4 / 50.3 | 36.6 / 49.3 | 71.6 / 110.8 | 102.1 / 258.8 |
| delete | 35.7 / 49.1 | 44.6 / 66.1 | 40.1 / 60.4 | 42.5 / 60.3 | 40.6 / 57.3 | 44.8 / 87.2 | 40.6 / 52.1 |

10,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 40 | 71 (1.8×) | 124 (3.1×) | 276 (6.9×) | 492 (12.3×) | 847 (21.3×) | 1,696 (42.6×) |
| create | 29 | 54 (1.9×) | 111 (3.8×) | 227 (7.9×) | 371 (12.9×) | 744 (25.9×) | 1,408 (49.0×) |
| load by id | 39 | 70 (1.8×) | 122 (3.1×) | 251 (6.4×) | 415 (10.6×) | 842 (21.4×) | 1,738 (44.2×) |
| update (version check) | 27 | 59 (2.2×) | 103 (3.8×) | 208 (7.6×) | 429 (15.8×) | 750 (27.6×) | 1,475 (54.2×) |
| search: lookup(user, type) | 39 | 71 (1.8×) | 118 (3.0×) | 242 (6.2×) | 490 (12.6×) | 841 (21.6×) | 1,653 (42.4×) |
| search: orders of a user | 39 | 70 (1.8×) | 111 (2.8×) | 221 (5.7×) | 442 (11.3×) | 887 (22.7×) | 1,765 (45.2×) |
| search: active orders of a user | 39 | 64 (1.7×) | 109 (2.8×) | 164 (4.3×) | 418 (10.8×) | 733 (19.0×) | 1,761 (45.7×) |
| search: orders of a DDA account | 39 | 64 (1.6×) | 110 (2.8×) | 195 (5.0×) | 534 (13.7×) | 882 (22.6×) | 1,763 (45.3×) |
| search: newest order per user | 19 | 26 (1.3×) | 41 (2.1×) | 38 (2.0×) | 44 (2.3×) | 35 (1.8×) | 28 (1.5×) |
| delete | 29 | 54 (1.9×) | 110 (3.8×) | 219 (7.6×) | 370 (12.8×) | 733 (25.5×) | 1,361 (47.3×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 |
|---|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 24.8 / 27.0 | 27.2 / 50.0 | 29.2 / 58.5 | 24.8 / 54.7 | 29.2 / 60.0 | 27.2 / 62.9 | 29.2 / 55.0 |
| create | 35.4 / 45.9 | 35.6 / 58.1 | 34.5 / 62.1 | 33.5 / 60.9 | 38.9 / 70.5 | 39.1 / 74.6 | 39.8 / 69.6 |
| load by id | 25.2 / 26.1 | 27.6 / 53.9 | 30.2 / 60.5 | 29.4 / 60.5 | 31.4 / 70.7 | 27.3 / 62.9 | 29.2 / 36.3 |
| update (version check) | 35.6 / 64.3 | 32.9 / 56.5 | 37.7 / 68.5 | 34.5 / 63.5 | 35.3 / 62.1 | 38.1 / 73.8 | 39.5 / 46.5 |
| search: lookup(user, type) | 25.4 / 25.8 | 27.6 / 55.1 | 31.8 / 63.5 | 30.5 / 62.2 | 29.4 / 59.9 | 27.4 / 63.0 | 30.3 / 61.1 |
| search: orders of a user | 25.3 / 26.0 | 27.7 / 55.0 | 34.3 / 68.6 | 32.5 / 68.1 | 31.6 / 64.6 | 30.5 / 63.0 | 29.5 / 36.2 |
| search: active orders of a user | 25.5 / 38.6 | 30.6 / 57.5 | 34.4 / 68.5 | 36.1 / 69.2 | 31.7 / 68.8 | 29.3 / 68.7 | 29.5 / 36.3 |
| search: orders of a DDA account | 25.4 / 28.5 | 30.5 / 59.1 | 34.4 / 68.8 | 25.4 / 98.9 | 27.4 / 55.2 | 30.4 / 63.6 | 29.5 / 41.2 |
| search: newest order per user | 46.7 / 96.9 | 68.9 / 121.4 | 60.6 / 143.5 | 151.6 / 268.8 | 186.1 / 365.7 | 550.6 / 912.5 | 1449.3 / 2261.1 |
| delete | 35.4 / 58.6 | 35.8 / 61.5 | 35.5 / 52.8 | 34.5 / 61.5 | 40.8 / 72.7 | 41.3 / 75.6 | 40.8 / 71.1 |

#### dynamodb

- table aurora-benchmark in us-east-1, on demand
- filled to 1,000 orders: 1,000 creates in 0.6 s, 1,589 ops/s with 256 threads
- filled to 10,000 orders: 9,000 creates in 3.1 s, 2,858 ops/s with 256 threads

1,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 24 | 48 (2.0×) | 96 (4.0×) | 176 (7.4×) | 355 (14.9×) | 743 (31.1×) | 1,428 (59.7×) | 2,768 (115.8×) | 5,539 (231.7×) |
| create | 23 | 46 (2.0×) | 94 (4.1×) | 185 (8.1×) | 374 (16.4×) | 726 (31.8×) | 1,469 (64.2×) | 3,079 (134.6×) | 6,256 (273.5×) |
| load by id | 24 | 48 (2.0×) | 97 (4.0×) | 194 (8.0×) | 377 (15.6×) | 805 (33.3×) | 1,538 (63.7×) | 3,257 (134.8×) | 6,664 (275.9×) |
| update (version check) | 23 | 46 (2.0×) | 93 (4.0×) | 185 (8.0×) | 375 (16.3×) | 783 (34.0×) | 1,482 (64.4×) | 3,126 (135.8×) | 6,077 (264.0×) |
| search: lookup(user, type) | 23 | 47 (2.0×) | 94 (4.0×) | 189 (8.0×) | 378 (16.1×) | 801 (34.1×) | 1,513 (64.5×) | 2,620 (111.6×) | 3,767 (160.5×) |
| search: orders of a user | 24 | 47 (2.0×) | 96 (4.1×) | 187 (7.9×) | 390 (16.6×) | 798 (33.9×) | 1,562 (66.3×) | 3,278 (139.3×) | 5,961 (253.3×) |
| search: active orders of a user | 23 | 47 (2.0×) | 93 (4.0×) | 188 (8.0×) | 372 (15.9×) | 822 (35.1×) | 1,629 (69.5×) | 3,217 (137.3×) | 5,421 (231.4×) |
| search: orders of a DDA account | 23 | 49 (2.1×) | 95 (4.0×) | 190 (8.1×) | 395 (16.8×) | 782 (33.3×) | 1,581 (67.4×) | 3,212 (136.9×) | 5,756 (245.3×) |
| delete | 23 | 47 (2.0×) | 91 (3.9×) | 185 (8.0×) | 371 (16.0×) | 741 (31.9×) | 1,458 (62.9×) | 3,061 (132.0×) | 6,257 (269.9×) |

1,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 41.7 / 45.2 | 40.6 / 42.7 | 37.8 / 46.0 | 38.1 / 142.0 | 37.0 / 122.7 | 34.6 / 116.5 | 34.5 / 126.6 | 34.5 / 137.2 | 34.5 / 119.8 |
| create | 43.1 / 63.2 | 42.4 / 44.6 | 39.7 / 44.2 | 41.2 / 47.2 | 38.8 / 44.0 | 36.4 / 45.2 | 36.6 / 45.8 | 36.3 / 44.8 | 36.4 / 48.5 |
| load by id | 41.2 / 45.2 | 40.8 / 42.6 | 37.7 / 45.9 | 38.1 / 41.8 | 36.9 / 47.5 | 34.6 / 44.1 | 34.7 / 42.0 | 34.1 / 42.6 | 34.1 / 43.0 |
| update (version check) | 43.3 / 51.1 | 40.7 / 44.8 | 40.0 / 44.5 | 40.3 / 45.0 | 38.7 / 45.0 | 36.5 / 45.6 | 36.7 / 46.1 | 36.4 / 44.1 | 36.5 / 60.3 |
| search: lookup(user, type) | 42.2 / 58.9 | 40.0 / 44.8 | 39.2 / 44.8 | 41.3 / 53.3 | 37.9 / 44.2 | 36.0 / 43.7 | 36.3 / 47.7 | 35.8 / 57.7 | 40.4 / 96.0 |
| search: orders of a user | 42.1 / 51.9 | 41.5 / 43.6 | 39.1 / 43.7 | 39.7 / 51.5 | 37.4 / 56.9 | 36.1 / 43.9 | 36.1 / 45.4 | 35.6 / 48.7 | 37.2 / 69.2 |
| search: active orders of a user | 42.3 / 55.6 | 41.5 / 44.6 | 39.3 / 44.2 | 40.1 / 43.5 | 37.9 / 46.2 | 36.1 / 44.5 | 36.1 / 46.0 | 35.6 / 46.0 | 38.3 / 109.4 |
| search: orders of a DDA account | 42.1 / 59.5 | 40.9 / 44.5 | 39.1 / 43.0 | 41.2 / 52.2 | 38.0 / 45.1 | 36.0 / 43.6 | 36.1 / 43.8 | 35.7 / 48.0 | 37.6 / 89.6 |
| delete | 42.9 / 45.7 | 41.2 / 43.9 | 40.7 / 47.1 | 40.0 / 53.1 | 38.4 / 45.6 | 36.2 / 44.2 | 36.4 / 44.4 | 36.0 / 44.2 | 36.1 / 44.8 |

10,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 24 | 53 (2.2×) | 96 (4.0×) | 176 (7.3×) | 373 (15.5×) | 699 (29.1×) | 1,446 (60.1×) | 2,984 (124.1×) | 4,320 (179.6×) |
| create | 23 | 46 (2.0×) | 93 (4.0×) | 185 (8.0×) | 370 (16.1×) | 777 (33.8×) | 1,593 (69.4×) | 3,208 (139.7×) | 4,486 (195.4×) |
| load by id | 24 | 48 (2.0×) | 100 (4.2×) | 191 (8.0×) | 409 (17.0×) | 786 (32.7×) | 1,611 (67.0×) | 3,296 (137.1×) | 5,932 (246.8×) |
| update (version check) | 23 | 46 (2.0×) | 92 (4.0×) | 183 (7.9×) | 370 (16.0×) | 747 (32.4×) | 1,577 (68.4×) | 3,247 (140.9×) | 6,337 (275.1×) |
| search: lookup(user, type) | 23 | 49 (2.1×) | 103 (4.4×) | 200 (8.5×) | 419 (17.9×) | 841 (35.9×) | 1,681 (71.8×) | 3,341 (142.6×) | 5,862 (250.3×) |
| search: orders of a user | 23 | 49 (2.1×) | 95 (4.0×) | 193 (8.2×) | 422 (18.0×) | 799 (34.0×) | 1,635 (69.6×) | 3,349 (142.7×) | 5,961 (254.0×) |
| search: active orders of a user | 23 | 51 (2.2×) | 101 (4.3×) | 202 (8.6×) | 419 (17.9×) | 834 (35.6×) | 1,608 (68.7×) | 3,279 (140.1×) | 6,101 (260.5×) |
| search: orders of a DDA account | 23 | 51 (2.2×) | 95 (4.0×) | 210 (9.0×) | 420 (17.9×) | 795 (33.9×) | 1,702 (72.6×) | 3,226 (137.6×) | 5,121 (218.4×) |
| delete | 23 | 47 (2.0×) | 92 (4.0×) | 186 (8.0×) | 399 (17.3×) | 745 (32.3×) | 1,501 (65.0×) | 3,098 (134.1×) | 6,208 (268.7×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 41.3 / 50.4 | 32.9 / 45.9 | 36.2 / 43.0 | 32.7 / 146.1 | 33.9 / 117.3 | 34.3 / 124.3 | 34.3 / 116.5 | 34.3 / 116.6 | 34.3 / 147.9 |
| create | 43.3 / 46.6 | 35.6 / 45.0 | 35.5 / 44.1 | 34.6 / 45.9 | 34.9 / 43.5 | 35.9 / 44.3 | 35.7 / 43.3 | 35.9 / 43.5 | 36.1 / 44.0 |
| load by id | 41.3 / 52.5 | 33.2 / 42.5 | 32.9 / 52.3 | 32.2 / 42.9 | 32.2 / 41.6 | 34.0 / 41.6 | 33.9 / 41.2 | 34.0 / 41.2 | 34.2 / 41.3 |
| update (version check) | 43.3 / 45.9 | 42.4 / 44.6 | 37.3 / 44.4 | 34.6 / 44.8 | 35.3 / 43.5 | 35.9 / 43.5 | 35.7 / 43.4 | 35.9 / 43.4 | 36.2 / 47.3 |
| search: lookup(user, type) | 42.2 / 59.4 | 35.3 / 43.8 | 34.6 / 43.0 | 33.3 / 47.4 | 34.0 / 42.7 | 35.0 / 43.3 | 34.9 / 44.3 | 35.1 / 44.3 | 37.3 / 67.9 |
| search: orders of a user | 42.2 / 55.7 | 35.1 / 44.9 | 37.5 / 42.9 | 33.3 / 42.7 | 33.8 / 47.7 | 34.8 / 42.8 | 34.9 / 43.1 | 35.1 / 44.6 | 37.2 / 66.3 |
| search: active orders of a user | 42.4 / 53.9 | 33.9 / 43.3 | 34.9 / 43.6 | 33.5 / 47.5 | 34.0 / 43.3 | 34.9 / 43.1 | 34.9 / 42.9 | 35.2 / 44.7 | 36.7 / 67.2 |
| search: orders of a DDA account | 42.3 / 44.8 | 33.8 / 46.1 | 36.7 / 42.9 | 33.5 / 43.7 | 33.9 / 42.6 | 35.0 / 43.5 | 34.8 / 42.5 | 35.2 / 45.6 | 37.3 / 58.6 |
| delete | 43.2 / 45.5 | 36.4 / 44.1 | 35.2 / 48.9 | 34.4 / 44.0 | 34.7 / 43.1 | 35.7 / 44.0 | 35.6 / 43.2 | 35.6 / 43.1 | 35.8 / 43.2 |

#### s3

- bucket aurora-benchmark-560574854768-us-east-1 in us-east-1 (S3 Standard), one JSON object per order; no search
- filled to 1,000 orders: 1,000 creates in 1.3 s, 774 ops/s with 256 threads
- filled to 10,000 orders: 9,000 creates in 4.0 s, 2,225 ops/s with 256 threads

1,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 20 | 44 (2.2×) | 83 (4.1×) | 144 (7.1×) | 291 (14.3×) | 566 (27.8×) | 1,314 (64.6×) | 2,508 (123.4×) | 4,963 (244.2×) |
| create | 11 | 21 (2.0×) | 37 (3.5×) | 70 (6.6×) | 144 (13.5×) | 276 (26.0×) | 611 (57.6×) | 1,198 (112.9×) | 2,495 (235.2×) |
| load by id | 19 | 34 (1.8×) | 61 (3.2×) | 131 (6.9×) | 260 (13.8×) | 515 (27.3×) | 1,069 (56.6×) | 2,102 (111.3×) | 4,268 (226.1×) |
| update (version check) | 9 | 18 (2.1×) | 34 (3.9×) | 66 (7.4×) | 127 (14.3×) | 232 (26.2×) | 543 (61.2×) | 1,100 (124.1×) | 2,203 (248.5×) |
| delete | 18 | 33 (1.9×) | 63 (3.6×) | 144 (8.2×) | 265 (15.1×) | 462 (26.4×) | 1,065 (60.8×) | 2,141 (122.3×) | 4,160 (237.7×) |

1,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 48.9 / 53.7 | 43.7 / 46.9 | 43.4 / 101.4 | 42.1 / 124.3 | 42.5 / 128.7 | 42.6 / 128.9 | 39.6 / 112.8 | 41.1 / 122.1 | 40.2 / 126.6 |
| create | 93.9 / 144.8 | 96.4 / 132.1 | 94.6 / 123.4 | 95.7 / 226.7 | 97.6 / 206.8 | 96.6 / 187.9 | 89.6 / 124.4 | 91.5 / 136.5 | 90.8 / 125.2 |
| load by id | 51.6 / 84.0 | 52.0 / 70.9 | 53.7 / 95.3 | 53.4 / 100.0 | 55.5 / 78.2 | 55.9 / 71.4 | 52.9 / 82.7 | 54.1 / 71.3 | 53.8 / 78.8 |
| update (version check) | 110.8 / 126.2 | 107.1 / 150.8 | 104.5 / 208.5 | 105.6 / 203.4 | 111.6 / 203.1 | 111.1 / 193.0 | 100.7 / 145.8 | 103.8 / 146.1 | 104.2 / 135.5 |
| delete | 56.0 / 98.0 | 55.7 / 100.0 | 51.4 / 252.5 | 50.7 / 136.0 | 52.4 / 128.2 | 53.5 / 140.6 | 50.4 / 113.1 | 51.4 / 111.8 | 51.6 / 122.5 |

10,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 23 | 46 (2.0×) | 87 (3.8×) | 168 (7.3×) | 318 (13.8×) | 633 (27.4×) | 1,205 (52.3×) | 2,455 (106.5×) | 4,763 (206.6×) |
| create | 9 | 20 (2.2×) | 42 (4.5×) | 82 (8.8×) | 153 (16.5×) | 297 (31.8×) | 606 (65.0×) | 1,216 (130.5×) | 2,403 (257.9×) |
| load by id | 16 | 33 (2.1×) | 72 (4.5×) | 137 (8.5×) | 268 (16.6×) | 508 (31.5×) | 1,015 (62.9×) | 2,063 (127.8×) | 4,145 (256.8×) |
| update (version check) | 8 | 17 (2.1×) | 35 (4.2×) | 69 (8.4×) | 132 (16.0×) | 270 (32.6×) | 543 (65.6×) | 1,004 (121.4×) | 1,982 (239.6×) |
| delete | 17 | 35 (2.1×) | 71 (4.1×) | 147 (8.6×) | 262 (15.3×) | 556 (32.5×) | 1,048 (61.2×) | 2,004 (117.1×) | 4,114 (240.4×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 42.6 / 49.6 | 37.0 / 126.5 | 42.2 / 121.1 | 41.0 / 122.7 | 42.1 / 134.0 | 42.5 / 130.4 | 41.6 / 126.0 | 41.8 / 125.0 | 41.8 / 132.0 |
| create | 105.4 / 115.5 | 95.1 / 131.7 | 93.1 / 143.0 | 92.5 / 113.7 | 94.9 / 130.4 | 94.2 / 121.8 | 94.1 / 122.0 | 93.5 / 121.7 | 92.8 / 145.9 |
| load by id | 60.8 / 88.4 | 57.7 / 78.8 | 53.3 / 74.3 | 54.7 / 93.0 | 55.9 / 73.5 | 56.0 / 77.8 | 55.3 / 78.8 | 55.1 / 84.8 | 54.5 / 83.1 |
| update (version check) | 117.6 / 204.7 | 114.3 / 168.1 | 106.9 / 162.8 | 105.5 / 199.5 | 109.5 / 169.7 | 106.3 / 162.0 | 106.7 / 138.9 | 107.8 / 155.7 | 106.7 / 165.6 |
| delete | 57.7 / 66.8 | 54.3 / 92.2 | 49.9 / 122.0 | 50.9 / 67.2 | 53.3 / 87.9 | 52.2 / 130.4 | 52.9 / 123.6 | 52.7 / 122.9 | 52.4 / 121.0 |

#### s3-express

- bucket aurora-benchmark-560574854768--use1-az4--x-s3 in us-east-1 (S3 Express One Zone, one availability zone), one JSON object per order; no search
- filled to 1,000 orders: 1,000 creates in 2.6 s, 385 ops/s with 256 threads
- filled to 10,000 orders: 9,000 creates in 3.1 s, 2,934 ops/s with 256 threads

1,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 24 | 56 (2.3×) | 98 (4.1×) | 175 (7.3×) | 412 (17.2×) | 706 (29.4×) | 1,535 (64.0×) | 3,084 (128.5×) | 5,992 (249.7×) |
| create | 12 | 24 (2.0×) | 50 (4.3×) | 101 (8.6×) | 202 (17.2×) | 405 (34.5×) | 794 (67.5×) | 1,518 (129.2×) | 3,119 (265.5×) |
| load by id | 23 | 46 (2.0×) | 91 (4.0×) | 195 (8.5×) | 387 (17.0×) | 791 (34.7×) | 1,570 (68.9×) | 3,145 (138.0×) | 6,179 (271.2×) |
| update (version check) | 12 | 24 (2.0×) | 47 (4.0×) | 101 (8.6×) | 202 (17.2×) | 405 (34.5×) | 758 (64.4×) | 1,507 (128.2×) | 3,019 (256.9×) |
| delete | 23 | 46 (2.0×) | 92 (4.0×) | 195 (8.5×) | 396 (17.3×) | 782 (34.2×) | 1,474 (64.5×) | 2,968 (129.8×) | 5,884 (257.4×) |

1,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 41.5 / 44.3 | 28.3 / 43.9 | 29.7 / 92.2 | 37.9 / 120.9 | 32.3 / 108.7 | 32.5 / 171.0 | 32.7 / 107.9 | 34.0 / 112.3 | 34.2 / 120.9 |
| create | 84.7 / 87.6 | 61.7 / 87.7 | 63.3 / 87.1 | 71.3 / 87.2 | 66.0 / 81.3 | 66.5 / 80.6 | 66.9 / 85.1 | 70.0 / 85.7 | 70.3 / 100.2 |
| load by id | 43.9 / 44.9 | 31.7 / 45.7 | 32.6 / 44.3 | 32.1 / 42.2 | 34.7 / 42.0 | 34.7 / 41.4 | 35.1 / 43.8 | 36.4 / 44.1 | 36.6 / 44.1 |
| update (version check) | 85.0 / 86.9 | 61.0 / 86.1 | 63.2 / 86.1 | 61.3 / 79.6 | 66.1 / 79.7 | 66.3 / 79.5 | 67.4 / 84.7 | 70.0 / 85.2 | 70.2 / 85.3 |
| delete | 43.4 / 46.5 | 33.3 / 47.5 | 34.4 / 45.2 | 32.7 / 44.0 | 34.0 / 42.4 | 34.6 / 43.2 | 35.5 / 44.8 | 35.9 / 52.2 | 36.0 / 49.3 |

10,000 orders, operations per second (speedup):

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 39 | 45 (1.2×) | 98 (2.5×) | 195 (5.0×) | 351 (8.9×) | 708 (18.0×) | 1,513 (38.6×) | 2,749 (70.1×) | 5,789 (147.6×) |
| create | 19 | 24 (1.3×) | 48 (2.5×) | 95 (5.0×) | 189 (10.0×) | 382 (20.3×) | 760 (40.3×) | 1,565 (83.0×) | 3,159 (167.5×) |
| load by id | 36 | 46 (1.3×) | 92 (2.6×) | 183 (5.1×) | 366 (10.3×) | 741 (20.8×) | 1,550 (43.5×) | 3,012 (84.6×) | 6,114 (171.7×) |
| update (version check) | 19 | 24 (1.3×) | 48 (2.5×) | 95 (5.0×) | 192 (10.1×) | 383 (20.3×) | 760 (40.2×) | 1,609 (85.0×) | 3,182 (168.2×) |
| delete | 37 | 56 (1.5×) | 94 (2.6×) | 188 (5.1×) | 371 (10.2×) | 783 (21.4×) | 1,475 (40.4×) | 2,957 (81.0×) | 6,228 (170.5×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=2 | K=4 | K=8 | K=16 | K=32 | K=64 | K=128 | K=256 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 25.4 / 26.6 | 25.8 / 41.3 | 31.9 / 98.0 | 34.5 / 111.4 | 34.3 / 108.7 | 34.1 / 165.6 | 34.0 / 105.7 | 33.9 / 109.1 | 34.3 / 122.6 |
| create | 52.8 / 56.1 | 54.5 / 85.3 | 67.2 / 85.7 | 70.8 / 85.4 | 70.5 / 85.9 | 70.3 / 85.2 | 70.2 / 84.6 | 70.1 / 85.1 | 70.5 / 87.1 |
| load by id | 28.0 / 29.5 | 28.9 / 44.1 | 36.9 / 45.9 | 36.8 / 44.7 | 36.8 / 44.6 | 36.6 / 43.6 | 36.4 / 43.7 | 36.5 / 44.0 | 36.7 / 44.4 |
| update (version check) | 52.7 / 54.5 | 53.6 / 86.1 | 71.4 / 84.6 | 70.6 / 85.0 | 70.4 / 85.2 | 70.3 / 84.7 | 70.2 / 84.9 | 70.0 / 84.9 | 70.4 / 85.7 |
| delete | 27.3 / 28.6 | 27.5 / 43.2 | 36.5 / 43.1 | 36.4 / 43.7 | 36.1 / 43.4 | 36.0 / 43.4 | 35.9 / 43.6 | 35.9 / 43.4 | 36.1 / 44.3 |

