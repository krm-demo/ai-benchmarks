## Что тебе снится, крейсер Аврора?

CRUD on `Order` (10 orders per user) as a matrix of **table size × threads**: tables of 10,000 orders, threads 1, 4, 16, 64, 256 (as many as suit the target), each operation 100–5,120 times per cell; then **the race** of 20 × 16 updates. Cloud region: us-east-1. Written by `CrudBenchmarkTest` at 2026-12-28T14:21:42Z.

### 1. Latency: one thread, median (p50) of one operation, ms

Lower is better. The largest table of each target, K = 1. *local*: on the runner, for tests and games only. *cloud*: the managed service, over the network from the GitHub runner.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express | cloud: mongodb-atlas | cloud: firestore | cloud: spanner |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 0.032 | 0.077 | 0.218 | 0.215 | 0.251 | 64.818 | 68.139 | 69.316 | 77.296 | 70.410 | 68.935 | 62.464 | 66.671 |
| create | 0.136 | 0.234 | 0.577 | 0.393 | 0.959 | 68.451 | 74.752 | 71.088 | 159.557 | 142.903 | 71.735 | 71.266 | 71.251 |
| load by id | 0.186 | 0.165 | 0.295 | 0.409 | 0.413 | 63.542 | 66.709 | 69.983 | 91.114 | 73.199 | 69.207 | 68.034 | 66.937 |
| update (version check) | 0.229 | 0.226 | 0.660 | 0.626 | 1.077 | 65.960 | 74.866 | 71.131 | 177.510 | 142.866 | 71.851 | 147.539 | 139.855 |
| search: lookup(user, type) | 0.217 | 0.175 | 0.836 | 0.551 | 0.474 | 66.108 | 68.308 | 70.741 | — | — | 69.392 | 72.314 | 67.009 |
| search: orders of a user | 0.919 | 0.318 | 0.748 | 1.120 | 0.645 | 66.414 | 68.791 | 70.874 | — | — | 69.645 | 75.520 | 69.498 |
| search: active orders of a user | 0.848 | 0.303 | 0.790 | 0.791 | 0.667 | 63.628 | 68.889 | 70.871 | — | — | 69.670 | 75.772 | 69.614 |
| search: orders of an account | 0.798 | 0.403 | 0.736 | 0.619 | 0.622 | 63.659 | 70.091 | 70.874 | — | — | 69.656 | 75.247 | 70.303 |
| search: newest order per user | 16.200 | 14.899 | — | 31.108 | 27.862 | 99.576 | 88.977 | — | — | — | 174.514 | 382.451 | 144.153 |
| delete | 0.049 | 0.110 | 0.484 | 0.271 | 0.880 | 68.765 | 74.851 | 70.799 | 85.178 | 72.257 | 71.639 | 74.448 | 141.108 |

— : the target has no such query (DynamoDB has neither `DISTINCT ON` nor window functions; S3 and S3 Express have no search at all: they store and return objects by key).

#### The same above the ping: what the database itself adds, ms

p50 of the operation minus p50 of *ping* of the same cell: the round trip taken out. Different runs see different networks; this line compares across them.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express | cloud: mongodb-atlas | cloud: firestore | cloud: spanner |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| create | +0.1 | +0.2 | +0.4 | +0.2 | +0.7 | +3.6 | +6.6 | +1.8 | +82.3 | +72.5 | +2.8 | +8.8 | +4.6 |
| load by id | +0.2 | +0.1 | +0.1 | +0.2 | +0.2 | -1.3 | -1.4 | +0.7 | +13.8 | +2.8 | +0.3 | +5.6 | +0.3 |
| update (version check) | +0.2 | +0.1 | +0.4 | +0.4 | +0.8 | +1.1 | +6.7 | +1.8 | +100.2 | +72.5 | +2.9 | +85.1 | +73.2 |
| search: lookup(user, type) | +0.2 | +0.1 | +0.6 | +0.3 | +0.2 | +1.3 | +0.2 | +1.4 | — | — | +0.5 | +9.8 | +0.3 |
| search: orders of a user | +0.9 | +0.2 | +0.5 | +0.9 | +0.4 | +1.6 | +0.7 | +1.6 | — | — | +0.7 | +13.1 | +2.8 |
| search: active orders of a user | +0.8 | +0.2 | +0.6 | +0.6 | +0.4 | -1.2 | +0.8 | +1.6 | — | — | +0.7 | +13.3 | +2.9 |
| search: orders of an account | +0.8 | +0.3 | +0.5 | +0.4 | +0.4 | -1.2 | +2.0 | +1.6 | — | — | +0.7 | +12.8 | +3.6 |
| search: newest order per user | +16.2 | +14.8 | — | +30.9 | +27.6 | +34.8 | +20.8 | — | — | — | +105.6 | +320.0 | +77.5 |
| delete | +0.0 | +0.0 | +0.3 | +0.1 | +0.6 | +3.9 | +6.7 | +1.5 | +7.9 | +1.8 | +2.7 | +12.0 | +74.4 |

### 2. Throughput: the most operations per second, at how many threads, and the speedup

Higher is better. The largest table of each target; *ops/s @K (S×)*: the best cell of the row, its threads K, and its speedup S = ops/s(K) ÷ ops/s(1). S close to K: the target served the threads in parallel as if each were alone. The *ping* row is the ceiling that the network alone allows.

| operation | local: h2 | local: embedded-postgres | local: embedded-dynamodb | local: embedded-mongo | local: docker-mysql | cloud: aurora-postgres | cloud: aurora-mysql | cloud: dynamodb | cloud: s3 | cloud: s3-express | cloud: mongodb-atlas | cloud: firestore | cloud: spanner |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 74,296 @16 (8×) | 36,233 @32 (4×) | 6,498 @32 (2×) | 16,452 @32 (4×) | 12,276 @32 (3×) | 1,704 @128 (115×) | 871 @64 (60×) | 2,869 @256 (199×) | 2,558 @256 (199×) | 2,982 @256 (210×) | 1,403 @100 (97×) | 1,067 @100 (67×) | 1,415 @100 (95×) |
| create | 15,826 @32 (3×) | 12,216 @32 (3×) | 2,021 @4 (1×) | 8,656 @32 (4×) | 4,455 @32 (5×) | 1,331 @128 (92×) | 719 @64 (55×) | 3,481 @256 (251×) | 1,467 @256 (238×) | 1,693 @256 (242×) | 1,234 @100 (89×) | 1,034 @100 (74×) | 334 @100 (24×) |
| load by id | 19,329 @16 (4×) | 17,734 @32 (3×) | 5,686 @32 (2×) | 7,647 @32 (3×) | 9,383 @32 (4×) | 1,847 @128 (119×) | 889 @64 (60×) | 3,561 @256 (250×) | 2,226 @256 (209×) | 2,589 @256 (190×) | 1,402 @100 (97×) | 1,416 @100 (97×) | 1,462 @100 (99×) |
| update (version check) | 13,223 @32 (3×) | 9,555 @32 (2×) | 1,941 @32 (1×) | 5,652 @16 (4×) | 4,313 @32 (5×) | 941 @128 (63×) | 783 @64 (60×) | 3,306 @256 (236×) | 1,293 @256 (234×) | 1,734 @256 (248×) | 1,159 @100 (83×) | 648 @100 (96×) | 278 @100 (39×) |
| search: lookup(user, type) | 14,885 @32 (4×) | 11,992 @32 (2×) | 1,696 @16 (2×) | 5,987 @16 (4×) | 6,243 @32 (3×) | 1,825 @128 (126×) | 917 @64 (63×) | 2,434 @256 (173×) | — | — | 1,371 @100 (95×) | 1,327 @100 (96×) | 1,250 @100 (85×) |
| search: orders of a user | 5,247 @32 (5×) | 8,536 @32 (3×) | 1,780 @32 (1×) | 3,325 @32 (4×) | 4,259 @32 (3×) | 1,520 @128 (104×) | 915 @64 (65×) | 2,715 @256 (193×) | — | — | 1,404 @100 (98×) | 1,131 @100 (86×) | 1,070 @100 (75×) |
| search: active orders of a user | 4,235 @32 (4×) | 7,554 @32 (3×) | 2,479 @32 (2×) | 2,845 @32 (2×) | 4,572 @32 (3×) | 1,844 @128 (119×) | 903 @64 (64×) | 2,849 @256 (203×) | — | — | 1,389 @100 (97×) | 1,214 @100 (92×) | 1,043 @100 (73×) |
| search: orders of an account | 5,250 @32 (4×) | 7,322 @32 (3×) | 2,545 @32 (2×) | 3,214 @32 (2×) | 4,463 @32 (3×) | 1,496 @128 (98×) | 914 @64 (66×) | 2,853 @256 (203×) | — | — | 1,409 @100 (98×) | 1,151 @100 (87×) | 1,117 @100 (83×) |
| search: newest order per user | 122 @32 (2×) | 144 @32 (2×) | — | 60 @4 (2×) | 75 @4 (2×) | 19 @64 (2×) | 26 @16 (3×) | — | — | — | 36 @64 (6×) | 87 @100 (34×) | 38 @16 (6×) |
| delete | 27,266 @32 (2×) | 25,959 @32 (3×) | 3,681 @4 (2×) | 6,189 @16 (2×) | 6,161 @32 (6×) | 1,400 @128 (98×) | 637 @64 (49×) | 2,995 @256 (213×) | 2,528 @256 (220×) | 3,425 @256 (248×) | 1,229 @100 (88×) | 1,262 @100 (95×) | 179 @100 (25×) |

### 3. Each target: operations per second by threads (speedup)

The largest table. A row that stops growing has met its limit: the database, the connections, or the runner (4 vCPUs) that makes the load.

#### h2 — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 9,366 | 47,829 (5.1×) | 74,296 (7.9×) | 69,678 (7.4×) |
| create | 6,327 | 8,460 (1.3×) | 12,710 (2.0×) | 15,826 (2.5×) |
| load by id | 4,302 | 11,823 (2.7×) | 19,329 (4.5×) | 17,696 (4.1×) |
| update (version check) | 4,207 | 6,599 (1.6×) | 10,036 (2.4×) | 13,223 (3.1×) |
| search: lookup(user, type) | 4,224 | 11,076 (2.6×) | 14,631 (3.5×) | 14,885 (3.5×) |
| search: orders of a user | 1,040 | 2,875 (2.8×) | 4,786 (4.6×) | 5,247 (5.0×) |
| search: active orders of a user | 1,095 | 3,144 (2.9×) | 3,875 (3.5×) | 4,235 (3.9×) |
| search: orders of an account | 1,207 | 3,105 (2.6×) | 4,889 (4.0×) | 5,250 (4.3×) |
| search: newest order per user | 49 | 88 (1.8×) | 108 (2.2×) | 122 (2.5×) |
| delete | 15,414 | 15,491 (1.0×) | 15,898 (1.0×) | 27,266 (1.8×) |

#### embedded-postgres — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 10,193 | 13,432 (1.3×) | 26,680 (2.6×) | 36,233 (3.6×) |
| create | 3,928 | 7,856 (2.0×) | 10,048 (2.6×) | 12,216 (3.1×) |
| load by id | 5,507 | 7,673 (1.4×) | 15,332 (2.8×) | 17,734 (3.2×) |
| update (version check) | 4,009 | 5,939 (1.5×) | 9,466 (2.4×) | 9,555 (2.4×) |
| search: lookup(user, type) | 5,126 | 9,281 (1.8×) | 11,379 (2.2×) | 11,992 (2.3×) |
| search: orders of a user | 2,940 | 4,691 (1.6×) | 5,710 (1.9×) | 8,536 (2.9×) |
| search: active orders of a user | 2,604 | 4,423 (1.7×) | 6,018 (2.3×) | 7,554 (2.9×) |
| search: orders of an account | 2,182 | 5,568 (2.6×) | 5,909 (2.7×) | 7,322 (3.4×) |
| search: newest order per user | 67 | 133 (2.0×) | 115 (1.7×) | 144 (2.2×) |
| delete | 7,813 | 11,144 (1.4×) | 18,312 (2.3×) | 25,959 (3.3×) |

#### embedded-dynamodb — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 3,995 | 5,993 (1.5×) | 5,893 (1.5×) | 6,498 (1.6×) |
| create | 1,584 | 2,021 (1.3×) | 1,785 (1.1×) | 1,766 (1.1×) |
| load by id | 2,672 | 5,131 (1.9×) | 5,453 (2.0×) | 5,686 (2.1×) |
| update (version check) | 1,487 | 1,664 (1.1×) | 1,732 (1.2×) | 1,941 (1.3×) |
| search: lookup(user, type) | 927 | 1,495 (1.6×) | 1,696 (1.8×) | 1,629 (1.8×) |
| search: orders of a user | 1,316 | 1,444 (1.1×) | 1,689 (1.3×) | 1,780 (1.4×) |
| search: active orders of a user | 1,187 | 1,428 (1.2×) | 1,803 (1.5×) | 2,479 (2.1×) |
| search: orders of an account | 1,332 | 1,774 (1.3×) | 1,794 (1.3×) | 2,545 (1.9×) |
| delete | 1,926 | 3,681 (1.9×) | 2,378 (1.2×) | 3,019 (1.6×) |

#### embedded-mongo — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 4,066 | 8,787 (2.2×) | 11,586 (2.8×) | 16,452 (4.0×) |
| create | 2,421 | 4,919 (2.0×) | 6,188 (2.6×) | 8,656 (3.6×) |
| load by id | 2,379 | 5,360 (2.3×) | 7,121 (3.0×) | 7,647 (3.2×) |
| update (version check) | 1,450 | 3,681 (2.5×) | 5,652 (3.9×) | 4,675 (3.2×) |
| search: lookup(user, type) | 1,657 | 3,774 (2.3×) | 5,987 (3.6×) | 4,288 (2.6×) |
| search: orders of a user | 880 | 2,286 (2.6×) | 2,616 (3.0×) | 3,325 (3.8×) |
| search: active orders of a user | 1,210 | 2,208 (1.8×) | 1,998 (1.7×) | 2,845 (2.4×) |
| search: orders of an account | 1,589 | 2,227 (1.4×) | 3,015 (1.9×) | 3,214 (2.0×) |
| search: newest order per user | 30 | 60 (2.0×) | 55 (1.8×) | 58 (1.9×) |
| delete | 3,369 | 5,084 (1.5×) | 6,189 (1.8×) | 4,864 (1.4×) |

#### docker-mysql — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 3,769 | 6,255 (1.7×) | 8,012 (2.1×) | 12,276 (3.3×) |
| create | 959 | 2,017 (2.1×) | 2,969 (3.1×) | 4,455 (4.6×) |
| load by id | 2,256 | 6,621 (2.9×) | 8,885 (3.9×) | 9,383 (4.2×) |
| update (version check) | 845 | 2,240 (2.6×) | 3,863 (4.6×) | 4,313 (5.1×) |
| search: lookup(user, type) | 2,014 | 3,764 (1.9×) | 5,806 (2.9×) | 6,243 (3.1×) |
| search: orders of a user | 1,518 | 2,300 (1.5×) | 4,046 (2.7×) | 4,259 (2.8×) |
| search: active orders of a user | 1,391 | 2,387 (1.7×) | 3,886 (2.8×) | 4,572 (3.3×) |
| search: orders of an account | 1,561 | 4,075 (2.6×) | 3,315 (2.1×) | 4,463 (2.9×) |
| search: newest order per user | 36 | 75 (2.1×) | 60 (1.7×) | 64 (1.8×) |
| delete | 1,041 | 2,093 (2.0×) | 4,112 (4.0×) | 6,161 (5.9×) |

#### aurora-postgres — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 15 | 57 (3.8×) | 212 (14.3×) | 798 (54.0×) | 1,704 (115.3×) |
| create | 14 | 52 (3.6×) | 229 (15.9×) | 504 (34.9×) | 1,331 (92.3×) |
| load by id | 15 | 57 (3.7×) | 239 (15.4×) | 939 (60.7×) | 1,847 (119.3×) |
| update (version check) | 15 | 58 (3.9×) | 227 (15.1×) | 782 (52.2×) | 941 (62.8×) |
| search: lookup(user, type) | 15 | 55 (3.8×) | 230 (15.8×) | 897 (61.8×) | 1,825 (125.8×) |
| search: orders of a user | 15 | 57 (3.9×) | 226 (15.5×) | 940 (64.2×) | 1,520 (103.9×) |
| search: active orders of a user | 16 | 59 (3.8×) | 225 (14.5×) | 906 (58.3×) | 1,844 (118.7×) |
| search: orders of an account | 15 | 59 (3.8×) | 228 (14.9×) | 935 (61.1×) | 1,496 (97.8×) |
| search: newest order per user | 8 | 15 (1.8×) | 16 (2.0×) | 19 (2.3×) | 17 (2.1×) |
| delete | 14 | 56 (3.9×) | 233 (16.3×) | 645 (45.2×) | 1,400 (98.0×) |

#### aurora-mysql — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 14 | 57 (3.9×) | 220 (15.2×) | 871 (60.2×) |
| create | 13 | 47 (3.6×) | 188 (14.4×) | 719 (55.1×) |
| load by id | 15 | 56 (3.8×) | 220 (14.8×) | 889 (59.9×) |
| update (version check) | 13 | 51 (4.0×) | 202 (15.6×) | 783 (60.4×) |
| search: lookup(user, type) | 14 | 57 (3.9×) | 222 (15.3×) | 917 (63.3×) |
| search: orders of a user | 14 | 56 (4.0×) | 216 (15.2×) | 915 (64.7×) |
| search: active orders of a user | 14 | 54 (3.8×) | 210 (14.8×) | 903 (63.5×) |
| search: orders of an account | 14 | 56 (4.1×) | 221 (16.0×) | 914 (66.0×) |
| search: newest order per user | 10 | 25 (2.6×) | 26 (2.7×) | 23 (2.4×) |
| delete | 13 | 52 (4.0×) | 198 (15.1×) | 637 (48.6×) |

#### dynamodb — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 14 | 52 (3.6×) | 178 (12.4×) | 809 (56.2×) | 2,869 (199.2×) |
| create | 14 | 56 (4.0×) | 221 (15.9×) | 879 (63.4×) | 3,481 (250.9×) |
| load by id | 14 | 58 (4.0×) | 227 (15.9×) | 904 (63.4×) | 3,561 (249.6×) |
| update (version check) | 14 | 56 (4.0×) | 221 (15.7×) | 870 (62.0×) | 3,306 (235.6×) |
| search: lookup(user, type) | 14 | 57 (4.0×) | 220 (15.6×) | 786 (55.7×) | 2,434 (172.5×) |
| search: orders of a user | 14 | 57 (4.0×) | 222 (15.8×) | 875 (62.2×) | 2,715 (192.9×) |
| search: active orders of a user | 14 | 56 (4.0×) | 221 (15.7×) | 876 (62.3×) | 2,849 (202.6×) |
| search: orders of an account | 14 | 56 (4.0×) | 221 (15.7×) | 880 (62.5×) | 2,853 (202.8×) |
| delete | 14 | 56 (4.0×) | 222 (15.8×) | 885 (62.9×) | 2,995 (212.8×) |

#### s3 — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 13 | 45 (3.5×) | 183 (14.3×) | 717 (55.9×) | 2,558 (199.2×) |
| create | 6 | 22 (3.5×) | 96 (15.5×) | 357 (57.9×) | 1,467 (238.2×) |
| load by id | 11 | 44 (4.1×) | 171 (16.1×) | 672 (63.2×) | 2,226 (209.1×) |
| update (version check) | 6 | 20 (3.6×) | 84 (15.2×) | 343 (62.1×) | 1,293 (233.7×) |
| delete | 11 | 43 (3.7×) | 170 (14.8×) | 622 (54.2×) | 2,528 (220.1×) |

#### s3-express — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 14 | 52 (3.7×) | 204 (14.4×) | 804 (56.6×) | 2,982 (210.1×) |
| create | 7 | 28 (4.0×) | 111 (15.9×) | 442 (63.2×) | 1,693 (242.1×) |
| load by id | 14 | 55 (4.0×) | 218 (15.9×) | 862 (63.2×) | 2,589 (189.8×) |
| update (version check) | 7 | 28 (4.0×) | 111 (15.9×) | 443 (63.4×) | 1,734 (247.8×) |
| delete | 14 | 55 (4.0×) | 220 (15.9×) | 873 (63.2×) | 3,425 (247.7×) |

#### mongodb-atlas — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 15 | 55 (3.8×) | 221 (15.3×) | 887 (61.1×) | 1,403 (96.8×) |
| create | 14 | 53 (3.8×) | 213 (15.3×) | 839 (60.3×) | 1,234 (88.6×) |
| load by id | 14 | 55 (3.8×) | 221 (15.3×) | 899 (62.2×) | 1,402 (97.0×) |
| update (version check) | 14 | 53 (3.8×) | 213 (15.3×) | 812 (58.4×) | 1,159 (83.3×) |
| search: lookup(user, type) | 14 | 55 (3.8×) | 220 (15.3×) | 911 (63.3×) | 1,371 (95.2×) |
| search: orders of a user | 14 | 55 (3.8×) | 221 (15.4×) | 909 (63.3×) | 1,404 (97.9×) |
| search: active orders of a user | 14 | 55 (3.8×) | 222 (15.5×) | 905 (63.1×) | 1,389 (96.8×) |
| search: orders of an account | 14 | 55 (3.8×) | 219 (15.3×) | 900 (62.8×) | 1,409 (98.3×) |
| search: newest order per user | 6 | 16 (2.9×) | 26 (4.6×) | 36 (6.3×) | 35 (6.1×) |
| delete | 14 | 53 (3.8×) | 222 (15.9×) | 845 (60.6×) | 1,229 (88.1×) |

#### firestore — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 16 | 64 (4.0×) | 229 (14.4×) | 877 (55.1×) | 1,067 (67.0×) |
| create | 14 | 56 (4.0×) | 199 (14.2×) | 834 (59.6×) | 1,034 (73.9×) |
| load by id | 15 | 58 (4.0×) | 224 (15.3×) | 866 (59.1×) | 1,416 (96.7×) |
| update (version check) | 7 | 27 (4.0×) | 105 (15.5×) | 385 (57.0×) | 648 (95.8×) |
| search: lookup(user, type) | 14 | 55 (4.0×) | 188 (13.7×) | 754 (54.8×) | 1,327 (96.3×) |
| search: orders of a user | 13 | 53 (4.0×) | 189 (14.3×) | 535 (40.5×) | 1,131 (85.6×) |
| search: active orders of a user | 13 | 53 (4.0×) | 188 (14.3×) | 737 (56.1×) | 1,214 (92.3×) |
| search: orders of an account | 13 | 53 (4.0×) | 185 (14.0×) | 762 (57.6×) | 1,151 (87.0×) |
| search: newest order per user | 3 | 10 (4.0×) | 29 (11.3×) | 72 (27.8×) | 87 (33.9×) |
| delete | 13 | 53 (4.0×) | 206 (15.5×) | 820 (61.7×) | 1,262 (95.0×) |

#### spanner — 10,000 orders

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 15 | 59 (4.0×) | 233 (15.6×) | 891 (59.6×) | 1,415 (94.7×) |
| create | 14 | 55 (4.0×) | 210 (15.2×) | 277 (20.0×) | 334 (24.1×) |
| load by id | 15 | 59 (4.0×) | 233 (15.8×) | 934 (63.4×) | 1,462 (99.2×) |
| update (version check) | 7 | 28 (3.9×) | 108 (15.2×) | 260 (36.5×) | 278 (39.0×) |
| search: lookup(user, type) | 15 | 59 (4.0×) | 231 (15.7×) | 890 (60.4×) | 1,250 (84.8×) |
| search: orders of a user | 14 | 56 (3.9×) | 220 (15.4×) | 872 (61.0×) | 1,070 (74.8×) |
| search: active orders of a user | 14 | 57 (4.0×) | 215 (15.0×) | 886 (61.9×) | 1,043 (72.8×) |
| search: orders of an account | 13 | 57 (4.2×) | 220 (16.4×) | 867 (64.8×) | 1,117 (83.5×) |
| search: newest order per user | 6 | 27 (4.2×) | 38 (6.0×) | 29 (4.5×) | 22 (3.4×) |
| delete | 7 | 27 (3.9×) | 100 (14.1×) | 174 (24.6×) | 179 (25.4×) |

### 4. The race: 16 threads update the same order from the same version

Exactly one update may win a round, and the stored version must grow by exactly one. A check of the optimistic lock, not a measurement: the test fails when it does not hold.

| target | rounds with one winner | the others were refused with | |
|---|--:|---|---|
| h2 | 20 of 20 | `OptimisticLockingFailureException` × 300 | ✅ |
| embedded-postgres | 20 of 20 | `OptimisticLockingFailureException` × 300 | ✅ |
| embedded-dynamodb | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| embedded-mongo | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| docker-mysql | 20 of 20 | `OptimisticLockingFailureException` × 300 | ✅ |
| aurora-postgres | 20 of 20 | `OptimisticLockingFailureException` × 300 | ✅ |
| aurora-mysql | 20 of 20 | `OptimisticLockingFailureException` × 300 | ✅ |
| dynamodb | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| s3 | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| s3-express | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| mongodb-atlas | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| firestore | 20 of 20 | `IllegalStateException` × 300 | ✅ |
| spanner | 20 of 20 | `IllegalStateException` × 300 | ✅ |

### 5. The pollers: a full table of orders, emptied by all pollers at once

Every order is ready when they start, and each may be taken by one poller only. Higher is better: *orders/s*, of one poller alone and of all together; S is the speedup. *Orders per poll*: what one request can hand out, 10 at most. *Lost*: attempts to take an order that another poller already had. The test fails when an order is taken twice or gets lost.

| target | how an order is taken | pollers | one alone, orders/s | all, orders/s (S×) | orders per poll | poll p50 / p99, ms | lost | the table was empty after | each order once |
|---|---|--:|--:|--:|--:|--:|--:|--:|---|
| h2 | `FOR UPDATE SKIP LOCKED`, `DELETE`, commit | 32 | 447 | 5,010 (11.2×) | 9.8 | 38.5 / 429.1 | 0 | 1.79 s | ✅ |
| h2 | `FOR UPDATE`, `DELETE`, commit | 32 | 649 | 1,548 (2.4×) | 10.0 | 73.6 / 3989.8 | 0 | 5.80 s | ✅ |
| embedded-postgres | `FOR UPDATE SKIP LOCKED` + `DELETE … RETURNING`, one statement | 32 | 17,249 | 26,042 (1.5×) | 10.0 | 8.0 / 50.3 | 0 | 0.34 s | ✅ |
| embedded-postgres | `FOR UPDATE` + `DELETE … RETURNING`, one statement | 32 | 15,582 | 20,365 (1.3×) | 10.0 | 9.4 / 82.7 | 0 | 0.44 s | ✅ |
| embedded-dynamodb | `Scan` of its own segment, conditional `DeleteItem` | 32 | 1,582 | 1,045 (0.7×) | 1.0 | 14.6 / 196.8 | 1,442 | 8.61 s | ✅ |
| embedded-mongo | `findOneAndDelete`, one order at a time | 32 | 2,336 | 2,725 (1.2×) | 1.0 | 9.7 / 50.4 | 0 | 3.30 s | ✅ |
| docker-mysql | `FOR UPDATE SKIP LOCKED`, `DELETE`, commit | 32 | 3,949 | 6,693 (1.7×) | 10.0 | 43.8 / 110.5 | 0 | 1.34 s | ✅ |
| docker-mysql | `FOR UPDATE`, `DELETE`, commit | 32 | 4,584 | 3,355 (0.7×) | 10.0 | 71.1 / 372.9 | 0 | 2.67 s | ✅ |
| aurora-postgres | `FOR UPDATE SKIP LOCKED` + `DELETE … RETURNING`, one statement | 128 | 147 | 1,607 (10.9×) | 10.0 | 529.8 / 2387.0 | 0 | 5.92 s | ✅ |
| aurora-postgres | `FOR UPDATE` + `DELETE … RETURNING`, one statement | 128 | 147 | 789 (5.4×) | 10.0 | 906.8 / 6305.3 | 0 | 12.08 s | ✅ |
| aurora-mysql | `FOR UPDATE SKIP LOCKED`, `DELETE`, commit | 64 | 47 | 2,361 (50.0×) | 10.0 | 248.3 / 576.9 | 0 | 4.16 s | ✅ |
| aurora-mysql | `FOR UPDATE`, `DELETE`, commit | 64 | 48 | 71 (1.5×) | 10.0 | 6231.7 / 38973.8 | 0 | stopped at 129 s, 9,210 of 10,000 taken | ✅ |
| dynamodb | `Scan` of its own segment, conditional `DeleteItem` | 256 | 14 | 2,862 (205.9×) | 1.0 | 70.3 / 297.7 | 1,136 | 3.48 s | ✅ |
| s3 | `LIST`, `GET`, `DELETE` with `If-Match` | 256 | 5 | 406 (77.2×) | 1.0 | 374.6 / 5140.7 | 1,794 | 24.61 s | ✅ |
| s3-express | `LIST`, `GET`, `DELETE` with `If-Match` | 256 | 7 | 371 (51.8×) | 1.0 | 403.2 / 4127.3 | 1,536 | 26.89 s | ✅ |
| mongodb-atlas | `findOneAndDelete`, one order at a time | 100 | 14 | 788 (58.3×) | 1.0 | 121.9 / 286.7 | 0 | 12.63 s | ✅ |
| firestore | `findOneAndDelete`, one order at a time | 100 | 13 | 65 (5.1×) | 1.0 | 80.7 / 93.0 | 0 | stopped at 120 s, 7,775 of 10,000 taken | ✅ |
| spanner | a read of its own share of ids, `DELETE … THEN RETURN`, commit | 100 | 72 | 509 (7.1×) | 8.7 | 840.3 / 7091.7 | 5,131 | 19.14 s | ✅ |

<details><summary>What was measured and how to read it</summary>

**The scenario**, the same on every target. The table is filled to each size in turn (ten
orders per user), then `ANALYZE` brings the statistics of the query planner up to date (the
SQL targets; autovacuum would do it a little later by itself). Then a **cell** for every number
of threads K, each operation as one step of K threads that start together:
0. *ping*: the cheapest request (`SELECT 1`; in DynamoDB a read of a key that does not exist;
   in S3 and S3 Express a HEAD of a key that does not exist; in MongoDB the `ping` command,
   in Firestore `hello`):
   the round trip alone. Every other line minus *ping* is the database itself;
1. *create*: new orders, ten per user, of random types (the cell's own users);
2. *load by id*: random orders of the table;
3. *update (version check)*: the orders that this cell created, with optimistic locking
   (the stored version must match);
4. random users of the table (not on S3): *lookup(user, type)* (the newest order of a type
   that is not cancelled), *orders of a user*, *active orders of a user*, *orders of an account*;
5. *newest order per user*: one query over all users of the table, ten times per cell:
   `DISTINCT ON` in Postgres, `ROW_NUMBER() OVER (PARTITION BY …)` in H2 and MySQL,
   `$sort` + `$group` with `$first` in MongoDB and Firestore, `ANY_VALUE(… HAVING MAX …)` in Spanner;
6. *delete*: the orders that this cell created, so the table keeps its size.

**Warm-up**: before the first cell, one cell of 8 threads that is not counted (JIT, connection
pools, caches, a database that has just woken up).
**How many**: each operation max(100, 20 × K) times per cell, shared out evenly among the K
threads (*newest order per user*: ten). **Threads**: up to 32 for the local targets (they share
the runner's 4 vCPUs with the test), 128 for Aurora PostgreSQL, 64 for Aurora MySQL (about a
hundred connections at 2 ACU), 100 for MongoDB Atlas, Firestore and Spanner, 256 for DynamoDB, S3 and S3 Express (only
the network limits them). Each thread has its own connection: a JDBC pool of that size, the
driver's pool (MongoDB), the SDK's HTTP pool.

**Latency and throughput.** K = 1 gives the latency of one request; *ops/s* is the count of a
step divided by its time on the clock, from the first operation to the last. *Speedup*
S(K) = ops/s(K) ÷ ops/s(1); *parallel efficiency* S(K) ÷ K. While the database keeps up,
K threads that each wait a round trip T give K ÷ T operations per second (Little's law), the
latency stays as it was and S ≈ K. Where S stops growing and p99 goes up, the target, its
connections, or the runner that makes the load has reached its limit.

**The race**: a new order, then 16 threads at the same moment update it from version 1.

**The pollers** come last, when the table is full and every order in it is ready. First one poller
alone takes a tenth of it (for 3 seconds at most), then all of them at once take the rest, as many
as the target has threads, each with its own connection. To *take* an order is to delete it and get
it back in one atomic step. SQL targets hand out ten orders per request and let a
poller pass the rows that another one holds (`SKIP LOCKED`); their second line is the same without
`SKIP LOCKED`: each poller waits for the rows of the one before it. MongoDB and Firestore take one order
per request. DynamoDB, S3 and Spanner can only refuse a poller that comes too late, so each poller
starts with its own share of the table and then helps the others.
The time is from the start to the last order.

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

**Firestore** (Google's, Enterprise edition) speaks the protocol of MongoDB, so it runs the
same code as MongoDB Atlas: the same documents, indexes and queries, the same
driver and as many threads. Only *update* differs: its `updateOne` is sent in a transaction,
so it is two requests, the statement and the commit. Alone, `updateOne` let up to 16 threads of 16
win the race (2026-12-28), though one change was stored. Firestore has no cluster: every
operation is billed by the size of what it reads and writes, as in DynamoDB. A write that
Firestore refuses because of contention (error 112, nothing was written) is sent again, inside the
time of its operation; how many there were stands in the line about the target.

**Spanner** (Google's) is SQL over data that is replicated and split between machines. The
table has the shape of the Postgres row, with generated columns and their indexes as in
MySQL. *create* is one commit, one round trip; *update* and *delete* are a statement and a
commit, two round trips, so they cannot be faster than twice the *ping*. It runs with 100
processing units, a tenth of a node: where the speedup stops, that size has met its limit.

**The numbers**
- *p50* (median): half of the operations were faster than this;
- *p99*: 1 in 100 was slower; the first cells also carry the warm-up (JIT, caches, a database waking up);
- *ops/s*: the operations of a step / its time on the clock.

The cloud numbers include the round trip from the GitHub runner (Azure) to AWS,
for Firestore and Spanner to Google Cloud (us-east4, Northern Virginia, next to AWS us-east-1). Where
the runner is changes from run to run, and with it *ping*: compare the cloud lines
with the *ping* of the same run. The local targets cost nothing and need no network, but
only the embedded Postgres runs the same code as Aurora (JSONB, the same schema.sql);
H2 and DynamoDB need their own table and queries; MySQL and MongoDB keep the shape of
the Postgres row, with their own queries.

</details>

### What this run cost in the clouds (estimate)

Worked out from the requests and the time of this run, at us-east-1 on-demand prices of 2026-12-04 and 2026-12-06 (Firestore, Spanner: Google's price pages, 2026-12-28). Not read from a bill; free tiers are not subtracted. The local targets cost nothing. US dollars; where there is a range, its upper end.

| target | filling the table | the matrix | race of the updates | race of the pollers | the clean-up | the rest | total, $ | what is paid |
|---|--:|--:|--:|--:|--:|--:|--:|---|
| aurora-postgres | 0.0019 | 0.0098 | 0.0005 | 0.0023 | 0.0000 | 0.0600 | **0.075** (from 0.019) | its capacity by the second, 0.5–2 ACU, split by the measured time; the wait is 15 idle minutes until it pauses; I/O ($0.20 per million) adds a few cents at most |
| aurora-mysql | 0.0023 | 0.0086 | 0.0005 | 0.0104 | 0.0002 | 0.0601 | **0.082** (from 0.021) | its capacity by the second, 0.5–2 ACU, split by the measured time; the wait is 15 idle minutes until it pauses; I/O ($0.20 per million) adds a few cents at most |
| dynamodb | 0.0188 | 0.0447 | 0.0003 | 0.0199 | — | — | **0.084** | requests: 3 write units for a write (table + 2 indexes), 1 for a refused one; twice as much if an order is over 1 KB |
| s3 | 0.0500 | 0.0765 | 0.0017 | 0.0199 | — | — | **0.148** | requests: a refused PUT counts like any other, a LIST costs as much as a PUT, DELETEs are free |
| s3-express | 0.0113 | 0.0164 | 0.0004 | 0.0037 | — | — | **0.032** | requests: a refused PUT counts like any other, a LIST costs as much as a PUT, DELETEs are free |
| mongodb-atlas | — | — | — | — | — | 0.0800 | **0.080** (from 0.056) | an M10 (3 nodes, 2 vCPU, 2 GB) for the whole job, by the hour: asked for at its start, deleted at its end |
| firestore | 0.0130 | 0.1317 | 0.0001 | 0.0106 | 0.0029 | — | **0.158** (from 0.071) | requests: 5 write units for a create or a delete, 3 for an update; the price page names no charge for a transaction. A range, because the newest order per user reads the whole table |
| spanner | — | — | — | — | — | 0.0900 | **0.090** | 100 processing units from just before the tests to their end, one hour at least |
| **all** | 0.0973 | 0.2877 | 0.0034 | 0.0667 | 0.0032 | 0.2901 | **0.75** | |

*The rest*: for Aurora the time it wakes up and the idle minutes until it pauses; for MongoDB Atlas and Spanner everything: they are paid while they exist, also when the other targets have their turn, so a price for each race would be made up; so their clean-up is in it too. The matrix includes the warm-up. *The clean-up*: deleting what the pollers left. Not counted: the minutes between the creation of an Aurora cluster and its first use (at most 15, then it pauses), $0.02–0.06 for each cluster that this run had to create.

<details><summary>Every line of the estimate</summary>

| target | part of the run | billed | units | price, $ | this run, $ |
|---|---|---|--:|--:|--:|
| aurora-postgres | filling the table | ACU-hours | 0.0040–0.0159 | 0.12 | 0.00048–0.00190 |
| aurora-postgres | the matrix of operations (with its warm-up) | ACU-hours | 0.0204–0.0818 | 0.12 | 0.00245–0.00981 |
| aurora-postgres | the race of the updates | ACU-hours | 0.0010–0.0039 | 0.12 | 0.00012–0.00047 |
| aurora-postgres | the race of the pollers | ACU-hours | 0.0049–0.0195 | 0.12 | 0.00058–0.00234 |
| aurora-postgres | deleting what is left | ACU-hours | 0.0000–0.0000 | 0.12 | 0.00000–0.00000 |
| aurora-postgres | waking up, and idle until it pauses | ACU-hours | 0.1251–0.5003 | 0.12 | 0.01501–0.06004 |
| aurora-mysql | filling the table | ACU-hours | 0.0048–0.0192 | 0.12 | 0.00058–0.00231 |
| aurora-mysql | the matrix of operations (with its warm-up) | ACU-hours | 0.0179–0.0716 | 0.12 | 0.00215–0.00859 |
| aurora-mysql | the race of the updates | ACU-hours | 0.0010–0.0041 | 0.12 | 0.00012–0.00049 |
| aurora-mysql | the race of the pollers | ACU-hours | 0.0217–0.0866 | 0.12 | 0.00260–0.01040 |
| aurora-mysql | deleting what is left | ACU-hours | 0.0005–0.0018 | 0.12 | 0.00005–0.00022 |
| aurora-mysql | waking up, and idle until it pauses | ACU-hours | 0.1251–0.5004 | 0.12 | 0.01501–0.06005 |
| dynamodb | filling the table | write units | 30,000 | 0.625 per 1,000,000 | 0.01875 |
| dynamodb | the matrix of operations (with its warm-up) | write units | 63,720 | 0.625 per 1,000,000 | 0.03983 |
| dynamodb | the matrix of operations (with its warm-up) | read units | 38,940 | 0.125 per 1,000,000 | 0.00487 |
| dynamodb | the race of the updates | write units | 480 | 0.625 per 1,000,000 | 0.00030 |
| dynamodb | the race of the updates | read units | 10 | 0.125 per 1,000,000 | 0.00000 |
| dynamodb | the race of the pollers | write units | 31,136 | 0.625 per 1,000,000 | 0.01946 |
| dynamodb | the race of the pollers | read units | 3,264 | 0.125 per 1,000,000 | 0.00041 |
| s3 | filling the table | PUT | 10,000 | 0.005 per 1,000 | 0.05000 |
| s3 | the matrix of operations (with its warm-up) | PUT | 14,160 | 0.005 per 1,000 | 0.07080 |
| s3 | the matrix of operations (with its warm-up) | GET and HEAD | 14,160 | 0.0004 per 1,000 | 0.00566 |
| s3 | the race of the updates | PUT | 340 | 0.005 per 1,000 | 0.00170 |
| s3 | the race of the updates | GET and HEAD | 20 | 0.0004 per 1,000 | 0.00001 |
| s3 | the race of the pollers | LIST | 3,039 | 0.005 per 1,000 | 0.01520 |
| s3 | the race of the pollers | GET and HEAD | 11,794 | 0.0004 per 1,000 | 0.00472 |
| s3-express | filling the table | PUT | 10,000 | 0.00113 per 1,000 | 0.01130 |
| s3-express | filling the table | GB uploaded | 0.0048 | 0.0032 | 0.00002 |
| s3-express | the matrix of operations (with its warm-up) | PUT | 14,160 | 0.00113 per 1,000 | 0.01600 |
| s3-express | the matrix of operations (with its warm-up) | GET and HEAD | 14,160 | 0.00003 per 1,000 | 0.00042 |
| s3-express | the matrix of operations (with its warm-up) | GB uploaded | 0.0068 | 0.0032 | 0.00002 |
| s3-express | the race of the updates | PUT | 340 | 0.00113 per 1,000 | 0.00038 |
| s3-express | the race of the updates | GET and HEAD | 20 | 0.00003 per 1,000 | 0.00000 |
| s3-express | the race of the updates | GB uploaded | 0.0002 | 0.0032 | 0.00000 |
| s3-express | the race of the pollers | LIST | 2,946 | 0.00113 per 1,000 | 0.00333 |
| s3-express | the race of the pollers | GET and HEAD | 11,536 | 0.00003 per 1,000 | 0.00035 |
| mongodb-atlas | the whole run, not split | hours of an M10 | 0.7036–1 | 0.08 | 0.05628–0.08000 |
| firestore | filling the table | write units | 50,000 | 0.26 per 1,000,000 | 0.01300 |
| firestore | the matrix of operations (with its warm-up) | write units | 51,480 | 0.26 per 1,000,000 | 0.01338 |
| firestore | the matrix of operations (with its warm-up) | read units | 622,120–2,366,120 | 0.05 per 1,000,000 | 0.03111–0.11831 |
| firestore | the race of the updates | write units | 260 | 0.26 per 1,000,000 | 0.00007 |
| firestore | the race of the updates | read units | 360 | 0.05 per 1,000,000 | 0.00002 |
| firestore | the race of the pollers | write units | 39,085 | 0.26 per 1,000,000 | 0.01016 |
| firestore | the race of the pollers | read units | 7,817 | 0.05 per 1,000,000 | 0.00039 |
| firestore | deleting what is left | write units | 10,915 | 0.26 per 1,000,000 | 0.00284 |
| firestore | deleting what is left | read units | 2,183 | 0.05 per 1,000,000 | 0.00011 |
| spanner | the whole run, not split | hours of 100 processing units | 1 | 0.09 | 0.09000 |

</details>

**Paid every month while the stack `aurora-benchmark` exists, with or without runs:** about $8.10 — for each of the two Aurora clusters (PostgreSQL, MySQL) its public IPv4 address ($0.005 an hour) and its password in Secrets Manager ($0.40), and Aurora storage ($0.10 per GB-month, a few cents here). DynamoDB and the two S3 buckets cost nothing idle, and neither does Firestore: the benchmark deletes what it wrote. The workflow **aurora** → `down` deletes everything and stops these costs; the next run of **aurora-benchmark** creates it again (about 10 minutes).

A run of the same code against the same AWS services gives about the same numbers: run it again when something changes (the code, the region, instance sizes, an AWS release), not to see the same table twice.

### Local databases (on the runner)

#### h2

- H2 2.4.240 in memory, in the JVM of the test; its own table (columns + JSON), not the Postgres schema
- start / first connection: 0.2 s
- filled to 10,000 orders: 10,000 creates in 1.4 s, 7,346 ops/s with 32 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 9,366 | 47,829 (5.1×) | 74,296 (7.9×) | 69,678 (7.4×) |
| create | 6,327 | 8,460 (1.3×) | 12,710 (2.0×) | 15,826 (2.5×) |
| load by id | 4,302 | 11,823 (2.7×) | 19,329 (4.5×) | 17,696 (4.1×) |
| update (version check) | 4,207 | 6,599 (1.6×) | 10,036 (2.4×) | 13,223 (3.1×) |
| search: lookup(user, type) | 4,224 | 11,076 (2.6×) | 14,631 (3.5×) | 14,885 (3.5×) |
| search: orders of a user | 1,040 | 2,875 (2.8×) | 4,786 (4.6×) | 5,247 (5.0×) |
| search: active orders of a user | 1,095 | 3,144 (2.9×) | 3,875 (3.5×) | 4,235 (3.9×) |
| search: orders of an account | 1,207 | 3,105 (2.6×) | 4,889 (4.0×) | 5,250 (4.3×) |
| search: newest order per user | 49 | 88 (1.8×) | 108 (2.2×) | 122 (2.5×) |
| delete | 15,414 | 15,491 (1.0×) | 15,898 (1.0×) | 27,266 (1.8×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 0.0 / 2.7 | 0.0 / 0.6 | 0.0 / 0.1 | 0.0 / 5.1 |
| create | 0.1 / 0.3 | 0.2 / 2.2 | 0.2 / 5.7 | 0.2 / 13.5 |
| load by id | 0.2 / 0.7 | 0.1 / 2.3 | 0.1 / 4.2 | 0.1 / 11.7 |
| update (version check) | 0.2 / 0.3 | 0.2 / 5.4 | 0.2 / 6.3 | 0.2 / 9.4 |
| search: lookup(user, type) | 0.2 / 0.4 | 0.2 / 3.2 | 0.1 / 6.2 | 0.1 / 12.2 |
| search: orders of a user | 0.9 / 1.2 | 0.6 / 6.6 | 0.5 / 11.6 | 0.6 / 31.4 |
| search: active orders of a user | 0.8 / 1.8 | 0.7 / 3.8 | 0.5 / 27.7 | 0.6 / 44.4 |
| search: orders of an account | 0.8 / 1.0 | 0.6 / 5.1 | 0.5 / 18.6 | 0.5 / 22.6 |
| search: newest order per user | 16.2 / 33.0 | 41.4 / 58.3 | 107.6 / 136.7 | 143.7 / 200.4 |
| delete | 0.0 / 0.1 | 0.1 / 0.7 | 0.1 / 5.5 | 0.1 / 6.2 |

#### embedded-postgres

- Zonky EmbeddedPostgres on the runner, PostgreSQL 17.6 on x86_64-pc-linux-gnu, compiled by gcc (Ubuntu 7.5.0-3ubuntu1~18.04) 7.5.0, 64-bit
- start / first connection: 2.6 s
- filled to 10,000 orders: 10,000 creates in 1.2 s, 8,242 ops/s with 32 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 10,193 | 13,432 (1.3×) | 26,680 (2.6×) | 36,233 (3.6×) |
| create | 3,928 | 7,856 (2.0×) | 10,048 (2.6×) | 12,216 (3.1×) |
| load by id | 5,507 | 7,673 (1.4×) | 15,332 (2.8×) | 17,734 (3.2×) |
| update (version check) | 4,009 | 5,939 (1.5×) | 9,466 (2.4×) | 9,555 (2.4×) |
| search: lookup(user, type) | 5,126 | 9,281 (1.8×) | 11,379 (2.2×) | 11,992 (2.3×) |
| search: orders of a user | 2,940 | 4,691 (1.6×) | 5,710 (1.9×) | 8,536 (2.9×) |
| search: active orders of a user | 2,604 | 4,423 (1.7×) | 6,018 (2.3×) | 7,554 (2.9×) |
| search: orders of an account | 2,182 | 5,568 (2.6×) | 5,909 (2.7×) | 7,322 (3.4×) |
| search: newest order per user | 67 | 133 (2.0×) | 115 (1.7×) | 144 (2.2×) |
| delete | 7,813 | 11,144 (1.4×) | 18,312 (2.3×) | 25,959 (3.3×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 0.1 / 0.3 | 0.2 / 3.0 | 0.1 / 3.2 | 0.3 / 3.4 |
| create | 0.2 / 0.5 | 0.3 / 1.5 | 0.9 / 4.8 | 1.0 / 13.2 |
| load by id | 0.2 / 0.3 | 0.4 / 1.2 | 0.6 / 3.0 | 1.2 / 4.7 |
| update (version check) | 0.2 / 0.4 | 0.3 / 1.9 | 1.1 / 4.8 | 1.2 / 17.6 |
| search: lookup(user, type) | 0.2 / 0.4 | 0.2 / 2.0 | 0.3 / 3.7 | 0.9 / 6.6 |
| search: orders of a user | 0.3 / 0.6 | 0.5 / 2.9 | 1.8 / 6.3 | 2.9 / 6.6 |
| search: active orders of a user | 0.3 / 0.4 | 0.6 / 1.6 | 1.8 / 5.2 | 2.7 / 7.0 |
| search: orders of an account | 0.4 / 2.0 | 0.4 / 2.5 | 1.6 / 5.3 | 2.1 / 8.9 |
| search: newest order per user | 14.9 / 15.4 | 24.1 / 43.4 | 91.7 / 119.4 | 143.4 / 170.9 |
| delete | 0.1 / 0.2 | 0.1 / 3.2 | 0.4 / 2.8 | 0.6 / 4.0 |

#### embedded-dynamodb

- DynamoDB Local (in-process, in memory) on the runner
- filled to 10,000 orders: 10,000 creates in 6.1 s, 1,643 ops/s with 32 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 3,995 | 5,993 (1.5×) | 5,893 (1.5×) | 6,498 (1.6×) |
| create | 1,584 | 2,021 (1.3×) | 1,785 (1.1×) | 1,766 (1.1×) |
| load by id | 2,672 | 5,131 (1.9×) | 5,453 (2.0×) | 5,686 (2.1×) |
| update (version check) | 1,487 | 1,664 (1.1×) | 1,732 (1.2×) | 1,941 (1.3×) |
| search: lookup(user, type) | 927 | 1,495 (1.6×) | 1,696 (1.8×) | 1,629 (1.8×) |
| search: orders of a user | 1,316 | 1,444 (1.1×) | 1,689 (1.3×) | 1,780 (1.4×) |
| search: active orders of a user | 1,187 | 1,428 (1.2×) | 1,803 (1.5×) | 2,479 (2.1×) |
| search: orders of an account | 1,332 | 1,774 (1.3×) | 1,794 (1.3×) | 2,545 (1.9×) |
| delete | 1,926 | 3,681 (1.9×) | 2,378 (1.2×) | 3,019 (1.6×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 0.2 / 0.9 | 0.6 / 1.4 | 2.6 / 3.4 | 4.9 / 6.0 |
| create | 0.6 / 2.0 | 2.0 / 2.2 | 6.7 / 39.5 | 16.2 / 45.8 |
| load by id | 0.3 / 2.0 | 0.6 / 2.1 | 2.7 / 5.1 | 5.2 / 10.4 |
| update (version check) | 0.7 / 1.0 | 2.2 / 8.2 | 7.7 / 21.2 | 15.4 / 40.5 |
| search: lookup(user, type) | 0.8 / 3.6 | 2.3 / 4.1 | 7.8 / 17.9 | 18.9 / 28.1 |
| search: orders of a user | 0.7 / 0.9 | 2.8 / 3.9 | 8.6 / 14.8 | 15.9 / 30.3 |
| search: active orders of a user | 0.8 / 1.3 | 2.3 / 7.1 | 8.2 / 14.8 | 12.1 / 16.9 |
| search: orders of an account | 0.7 / 0.9 | 2.3 / 3.5 | 7.9 / 16.0 | 11.9 / 15.9 |
| delete | 0.5 / 1.2 | 1.1 / 1.4 | 6.4 / 11.5 | 10.6 / 10.8 |

#### embedded-mongo

- mongod started by Flapdoodle on this machine, MongoDB 8.0.23, one document per order, the payload as a sub-document
- filled to 10,000 orders: 10,000 creates in 2.0 s, 5,014 ops/s with 32 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 4,066 | 8,787 (2.2×) | 11,586 (2.8×) | 16,452 (4.0×) |
| create | 2,421 | 4,919 (2.0×) | 6,188 (2.6×) | 8,656 (3.6×) |
| load by id | 2,379 | 5,360 (2.3×) | 7,121 (3.0×) | 7,647 (3.2×) |
| update (version check) | 1,450 | 3,681 (2.5×) | 5,652 (3.9×) | 4,675 (3.2×) |
| search: lookup(user, type) | 1,657 | 3,774 (2.3×) | 5,987 (3.6×) | 4,288 (2.6×) |
| search: orders of a user | 880 | 2,286 (2.6×) | 2,616 (3.0×) | 3,325 (3.8×) |
| search: active orders of a user | 1,210 | 2,208 (1.8×) | 1,998 (1.7×) | 2,845 (2.4×) |
| search: orders of an account | 1,589 | 2,227 (1.4×) | 3,015 (1.9×) | 3,214 (2.0×) |
| search: newest order per user | 30 | 60 (2.0×) | 55 (1.8×) | 58 (1.9×) |
| delete | 3,369 | 5,084 (1.5×) | 6,189 (1.8×) | 4,864 (1.4×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 0.2 / 0.5 | 0.2 / 1.3 | 0.6 / 5.9 | 1.0 / 7.8 |
| create | 0.4 / 0.5 | 0.6 / 1.5 | 1.8 / 7.0 | 3.2 / 8.3 |
| load by id | 0.4 / 0.5 | 0.6 / 1.3 | 2.0 / 6.6 | 3.1 / 10.3 |
| update (version check) | 0.6 / 1.3 | 0.7 / 5.7 | 2.5 / 5.6 | 5.1 / 19.5 |
| search: lookup(user, type) | 0.6 / 1.2 | 0.9 / 2.1 | 2.4 / 4.7 | 5.4 / 26.9 |
| search: orders of a user | 1.1 / 1.3 | 1.2 / 6.1 | 4.7 / 17.2 | 7.3 / 34.2 |
| search: active orders of a user | 0.8 / 1.2 | 1.3 / 5.0 | 6.1 / 29.8 | 7.6 / 34.3 |
| search: orders of an account | 0.6 / 0.7 | 1.5 / 4.0 | 4.4 / 10.9 | 6.5 / 33.0 |
| search: newest order per user | 31.1 / 42.1 | 46.6 / 111.9 | 237.9 / 286.4 | 489.8 / 543.7 |
| delete | 0.3 / 0.5 | 0.3 / 3.0 | 1.7 / 6.1 | 3.2 / 11.3 |

#### docker-mysql

- MySQL in Docker (Testcontainers) on this machine, MySQL 8.0.46
- start / first connection: 17.2 s
- filled to 10,000 orders: 10,000 creates in 4.0 s, 2,482 ops/s with 32 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 3,769 | 6,255 (1.7×) | 8,012 (2.1×) | 12,276 (3.3×) |
| create | 959 | 2,017 (2.1×) | 2,969 (3.1×) | 4,455 (4.6×) |
| load by id | 2,256 | 6,621 (2.9×) | 8,885 (3.9×) | 9,383 (4.2×) |
| update (version check) | 845 | 2,240 (2.6×) | 3,863 (4.6×) | 4,313 (5.1×) |
| search: lookup(user, type) | 2,014 | 3,764 (1.9×) | 5,806 (2.9×) | 6,243 (3.1×) |
| search: orders of a user | 1,518 | 2,300 (1.5×) | 4,046 (2.7×) | 4,259 (2.8×) |
| search: active orders of a user | 1,391 | 2,387 (1.7×) | 3,886 (2.8×) | 4,572 (3.3×) |
| search: orders of an account | 1,561 | 4,075 (2.6×) | 3,315 (2.1×) | 4,463 (2.9×) |
| search: newest order per user | 36 | 75 (2.1×) | 60 (1.7×) | 64 (1.8×) |
| delete | 1,041 | 2,093 (2.0×) | 4,112 (4.0×) | 6,161 (5.9×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=32 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 0.3 / 0.7 | 0.4 / 1.6 | 1.0 / 4.4 | 1.7 / 7.8 |
| create | 1.0 / 2.2 | 1.8 / 4.1 | 5.0 / 8.7 | 6.4 / 12.0 |
| load by id | 0.4 / 0.9 | 0.5 / 1.3 | 1.4 / 3.9 | 2.7 / 7.3 |
| update (version check) | 1.1 / 2.4 | 1.6 / 2.8 | 3.8 / 8.5 | 6.6 / 14.4 |
| search: lookup(user, type) | 0.5 / 0.6 | 0.7 / 2.2 | 2.0 / 7.3 | 3.5 / 15.0 |
| search: orders of a user | 0.6 / 0.7 | 1.5 / 3.7 | 2.7 / 7.3 | 5.0 / 25.5 |
| search: active orders of a user | 0.7 / 1.1 | 1.3 / 4.3 | 3.2 / 9.6 | 4.6 / 12.7 |
| search: orders of an account | 0.6 / 0.9 | 0.9 / 1.6 | 3.3 / 14.3 | 4.6 / 24.4 |
| search: newest order per user | 27.9 / 29.1 | 50.0 / 59.4 | 229.1 / 266.3 | 432.3 / 492.4 |
| delete | 0.9 / 2.0 | 1.7 / 3.2 | 3.5 / 7.4 | 4.7 / 8.8 |

### Cloud databases

#### aurora-postgres

- remote jdbc:postgresql://aurora-benchmark.cluster-cy5m4equeyfg.us-east-1.rds.amazonaws.com:5432/benchdb, PostgreSQL 17.6 on aarch64-unknown-linux-gnu, compiled by aarch64-unknown-linux-gnu-gcc (GCC) 10.5.0, 64-bit
- start / first connection: 0.6 s
- filled to 10,000 orders: 10,000 creates in 28.1 s, 356 ops/s with 128 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 15 | 57 (3.8×) | 212 (14.3×) | 798 (54.0×) | 1,704 (115.3×) |
| create | 14 | 52 (3.6×) | 229 (15.9×) | 504 (34.9×) | 1,331 (92.3×) |
| load by id | 15 | 57 (3.7×) | 239 (15.4×) | 939 (60.7×) | 1,847 (119.3×) |
| update (version check) | 15 | 58 (3.9×) | 227 (15.1×) | 782 (52.2×) | 941 (62.8×) |
| search: lookup(user, type) | 15 | 55 (3.8×) | 230 (15.8×) | 897 (61.8×) | 1,825 (125.8×) |
| search: orders of a user | 15 | 57 (3.9×) | 226 (15.5×) | 940 (64.2×) | 1,520 (103.9×) |
| search: active orders of a user | 16 | 59 (3.8×) | 225 (14.5×) | 906 (58.3×) | 1,844 (118.7×) |
| search: orders of an account | 15 | 59 (3.8×) | 228 (14.9×) | 935 (61.1×) | 1,496 (97.8×) |
| search: newest order per user | 8 | 15 (1.8×) | 16 (2.0×) | 19 (2.3×) | 17 (2.1×) |
| delete | 14 | 56 (3.9×) | 233 (16.3×) | 645 (45.2×) | 1,400 (98.0×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=128 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 64.8 / 109.1 | 63.1 / 159.7 | 65.3 / 132.0 | 65.3 / 130.4 | 64.8 / 131.3 |
| create | 68.5 / 74.5 | 67.2 / 132.2 | 67.3 / 73.1 | 102.3 / 227.6 | 89.9 / 120.5 |
| load by id | 63.5 / 95.9 | 66.2 / 133.5 | 64.8 / 68.2 | 64.4 / 74.6 | 64.8 / 83.5 |
| update (version check) | 66.0 / 71.6 | 65.7 / 141.2 | 67.3 / 81.6 | 75.7 / 101.8 | 101.2 / 387.9 |
| search: lookup(user, type) | 66.1 / 105.0 | 66.4 / 133.6 | 64.9 / 130.6 | 64.8 / 99.6 | 64.8 / 92.6 |
| search: orders of a user | 66.4 / 100.6 | 64.5 / 130.8 | 63.9 / 134.0 | 64.7 / 73.3 | 66.1 / 185.4 |
| search: active orders of a user | 63.6 / 69.5 | 65.3 / 133.6 | 64.6 / 134.0 | 65.0 / 99.1 | 65.0 / 81.8 |
| search: orders of an account | 63.7 / 100.0 | 63.8 / 130.8 | 64.8 / 131.3 | 64.6 / 71.4 | 65.4 / 249.0 |
| search: newest order per user | 99.6 / 290.1 | 265.9 / 356.1 | 899.1 / 1008.2 | 3193.0 / 3375.3 | 6862.3 / 7458.2 |
| delete | 68.8 / 92.4 | 65.9 / 131.2 | 66.5 / 70.7 | 70.0 / 302.3 | 77.0 / 147.1 |

#### aurora-mysql

- remote jdbc:mysql://aurora-benchmark-mysql.cluster-cy5m4equeyfg.us-east-1.rds.amazonaws.com:3306/benchdb, MySQL 8.0.42 (Aurora MySQL 3.10.3)
- start / first connection: 0.8 s
- filled to 10,000 orders: 10,000 creates in 34.4 s, 291 ops/s with 64 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 14 | 57 (3.9×) | 220 (15.2×) | 871 (60.2×) |
| create | 13 | 47 (3.6×) | 188 (14.4×) | 719 (55.1×) |
| load by id | 15 | 56 (3.8×) | 220 (14.8×) | 889 (59.9×) |
| update (version check) | 13 | 51 (4.0×) | 202 (15.6×) | 783 (60.4×) |
| search: lookup(user, type) | 14 | 57 (3.9×) | 222 (15.3×) | 917 (63.3×) |
| search: orders of a user | 14 | 56 (4.0×) | 216 (15.2×) | 915 (64.7×) |
| search: active orders of a user | 14 | 54 (3.8×) | 210 (14.8×) | 903 (63.5×) |
| search: orders of an account | 14 | 56 (4.1×) | 221 (16.0×) | 914 (66.0×) |
| search: newest order per user | 10 | 25 (2.6×) | 26 (2.7×) | 23 (2.4×) |
| delete | 13 | 52 (4.0×) | 198 (15.1×) | 637 (48.6×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 |
|---|--:|--:|--:|--:|
| ping (round trip, no data) | 68.1 / 99.7 | 66.6 / 133.3 | 67.5 / 135.7 | 67.5 / 135.9 |
| create | 74.8 / 117.4 | 76.2 / 144.9 | 76.4 / 152.9 | 86.2 / 111.7 |
| load by id | 66.7 / 67.1 | 68.1 / 136.0 | 67.7 / 136.1 | 67.6 / 100.1 |
| update (version check) | 74.9 / 118.4 | 74.3 / 149.3 | 74.9 / 141.1 | 80.4 / 93.4 |
| search: lookup(user, type) | 68.3 / 72.0 | 67.0 / 134.1 | 67.1 / 135.3 | 67.5 / 69.7 |
| search: orders of a user | 68.8 / 115.5 | 68.1 / 135.8 | 67.6 / 136.7 | 67.7 / 71.5 |
| search: active orders of a user | 68.9 / 113.1 | 67.7 / 135.1 | 68.2 / 136.5 | 67.7 / 86.2 |
| search: orders of an account | 70.1 / 109.4 | 68.3 / 136.4 | 67.7 / 136.2 | 67.8 / 70.5 |
| search: newest order per user | 89.0 / 221.5 | 112.9 / 259.0 | 314.2 / 616.4 | 1593.1 / 2775.7 |
| delete | 74.9 / 89.2 | 74.6 / 142.3 | 77.1 / 146.6 | 88.0 / 198.4 |

#### dynamodb

- table aurora-benchmark in us-east-1, on demand
- filled to 10,000 orders: 10,000 creates in 5.3 s, 1,887 ops/s with 256 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 14 | 52 (3.6×) | 178 (12.4×) | 809 (56.2×) | 2,869 (199.2×) |
| create | 14 | 56 (4.0×) | 221 (15.9×) | 879 (63.4×) | 3,481 (250.9×) |
| load by id | 14 | 58 (4.0×) | 227 (15.9×) | 904 (63.4×) | 3,561 (249.6×) |
| update (version check) | 14 | 56 (4.0×) | 221 (15.7×) | 870 (62.0×) | 3,306 (235.6×) |
| search: lookup(user, type) | 14 | 57 (4.0×) | 220 (15.6×) | 786 (55.7×) | 2,434 (172.5×) |
| search: orders of a user | 14 | 57 (4.0×) | 222 (15.8×) | 875 (62.2×) | 2,715 (192.9×) |
| search: active orders of a user | 14 | 56 (4.0×) | 221 (15.7×) | 876 (62.3×) | 2,849 (202.6×) |
| search: orders of an account | 14 | 56 (4.0×) | 221 (15.7×) | 880 (62.5×) | 2,853 (202.8×) |
| delete | 14 | 56 (4.0×) | 222 (15.8×) | 885 (62.9×) | 2,995 (212.8×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 69.3 / 71.0 | 69.0 / 245.2 | 68.8 / 223.3 | 69.4 / 228.6 | 68.6 / 270.0 |
| create | 71.1 / 73.8 | 70.5 / 73.6 | 70.2 / 74.8 | 70.9 / 76.7 | 70.2 / 80.0 |
| load by id | 70.0 / 74.9 | 69.0 / 70.7 | 68.3 / 71.0 | 69.1 / 74.0 | 69.0 / 79.6 |
| update (version check) | 71.1 / 73.7 | 70.4 / 72.0 | 70.4 / 74.7 | 71.0 / 75.7 | 70.3 / 80.7 |
| search: lookup(user, type) | 70.7 / 73.2 | 70.2 / 71.7 | 69.8 / 74.9 | 70.6 / 84.8 | 82.9 / 153.7 |
| search: orders of a user | 70.9 / 73.6 | 70.1 / 71.2 | 69.8 / 74.8 | 70.4 / 87.4 | 78.1 / 145.3 |
| search: active orders of a user | 70.9 / 73.1 | 70.2 / 76.1 | 70.1 / 79.5 | 70.7 / 83.9 | 78.1 / 142.5 |
| search: orders of an account | 70.9 / 73.7 | 70.0 / 73.6 | 69.9 / 75.3 | 70.5 / 81.7 | 77.6 / 153.6 |
| delete | 70.8 / 76.1 | 70.0 / 71.4 | 69.9 / 73.0 | 70.5 / 74.0 | 69.9 / 76.0 |

#### s3

- bucket aurora-benchmark-560574854768-us-east-1 in us-east-1 (S3 Standard), one JSON object per order; no search
- filled to 10,000 orders: 10,000 creates in 7.3 s, 1,365 ops/s with 256 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 13 | 45 (3.5×) | 183 (14.3×) | 717 (55.9×) | 2,558 (199.2×) |
| create | 6 | 22 (3.5×) | 96 (15.5×) | 357 (57.9×) | 1,467 (238.2×) |
| load by id | 11 | 44 (4.1×) | 171 (16.1×) | 672 (63.2×) | 2,226 (209.1×) |
| update (version check) | 6 | 20 (3.6×) | 84 (15.2×) | 343 (62.1×) | 1,293 (233.7×) |
| delete | 11 | 43 (3.7×) | 170 (14.8×) | 622 (54.2×) | 2,528 (220.1×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 77.3 / 88.5 | 76.5 / 227.9 | 77.0 / 231.4 | 76.8 / 265.7 | 77.2 / 393.6 |
| create | 159.6 / 190.3 | 162.6 / 193.3 | 162.4 / 177.2 | 162.8 / 204.0 | 162.9 / 199.4 |
| load by id | 91.1 / 134.5 | 88.9 / 100.8 | 89.9 / 128.9 | 90.2 / 113.7 | 90.1 / 115.7 |
| update (version check) | 177.5 / 209.5 | 175.1 / 211.2 | 175.6 / 262.8 | 175.9 / 228.0 | 176.2 / 238.2 |
| delete | 85.2 / 96.7 | 86.3 / 235.7 | 86.0 / 99.4 | 86.2 / 223.4 | 86.8 / 227.4 |

#### s3-express

- bucket aurora-benchmark-560574854768--use1-az4--x-s3 in us-east-1 (S3 Express One Zone, one availability zone), one JSON object per order; no search
- filled to 10,000 orders: 10,000 creates in 7.8 s, 1,282 ops/s with 256 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 14 | 52 (3.7×) | 204 (14.4×) | 804 (56.6×) | 2,982 (210.1×) |
| create | 7 | 28 (4.0×) | 111 (15.9×) | 442 (63.2×) | 1,693 (242.1×) |
| load by id | 14 | 55 (4.0×) | 218 (15.9×) | 862 (63.2×) | 2,589 (189.8×) |
| update (version check) | 7 | 28 (4.0×) | 111 (15.9×) | 443 (63.4×) | 1,734 (247.8×) |
| delete | 14 | 55 (4.0×) | 220 (15.9×) | 873 (63.2×) | 3,425 (247.7×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=256 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 70.4 / 71.3 | 69.7 / 224.9 | 69.4 / 212.1 | 69.2 / 242.8 | 69.3 / 355.3 |
| create | 142.9 / 144.3 | 140.0 / 143.5 | 140.4 / 148.4 | 140.1 / 146.6 | 140.6 / 153.5 |
| load by id | 73.2 / 75.3 | 72.1 / 74.1 | 71.8 / 74.3 | 71.8 / 80.7 | 74.5 / 298.9 |
| update (version check) | 142.9 / 144.2 | 140.9 / 153.8 | 140.3 / 144.3 | 140.4 / 146.4 | 141.0 / 159.7 |
| delete | 72.3 / 72.9 | 71.0 / 73.2 | 71.0 / 73.4 | 71.0 / 74.1 | 71.1 / 79.0 |

#### mongodb-atlas

- bench-52305879391.vrooaa.mongodb.net, MongoDB 9.0.9, one document per order, the payload as a sub-document
- filled to 10,000 orders: 10,000 creates in 14.8 s, 674 ops/s with 100 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 15 | 55 (3.8×) | 221 (15.3×) | 887 (61.1×) | 1,403 (96.8×) |
| create | 14 | 53 (3.8×) | 213 (15.3×) | 839 (60.3×) | 1,234 (88.6×) |
| load by id | 14 | 55 (3.8×) | 221 (15.3×) | 899 (62.2×) | 1,402 (97.0×) |
| update (version check) | 14 | 53 (3.8×) | 213 (15.3×) | 812 (58.4×) | 1,159 (83.3×) |
| search: lookup(user, type) | 14 | 55 (3.8×) | 220 (15.3×) | 911 (63.3×) | 1,371 (95.2×) |
| search: orders of a user | 14 | 55 (3.8×) | 221 (15.4×) | 909 (63.3×) | 1,404 (97.9×) |
| search: active orders of a user | 14 | 55 (3.8×) | 222 (15.5×) | 905 (63.1×) | 1,389 (96.8×) |
| search: orders of an account | 14 | 55 (3.8×) | 219 (15.3×) | 900 (62.8×) | 1,409 (98.3×) |
| search: newest order per user | 6 | 16 (2.9×) | 26 (4.6×) | 36 (6.3×) | 35 (6.1×) |
| delete | 14 | 53 (3.8×) | 222 (15.9×) | 845 (60.6×) | 1,229 (88.1×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 68.9 / 69.2 | 68.9 / 72.4 | 67.7 / 72.4 | 67.5 / 72.1 | 67.6 / 72.0 |
| create | 71.7 / 72.6 | 71.6 / 75.8 | 70.3 / 75.1 | 74.7 / 79.9 | 79.5 / 86.4 |
| load by id | 69.2 / 69.4 | 69.1 / 72.8 | 68.0 / 72.6 | 67.7 / 72.4 | 67.7 / 72.2 |
| update (version check) | 71.9 / 72.9 | 71.5 / 76.0 | 70.9 / 75.4 | 76.5 / 84.9 | 83.4 / 105.2 |
| search: lookup(user, type) | 69.4 / 69.6 | 69.2 / 73.1 | 68.2 / 72.9 | 67.9 / 72.6 | 68.0 / 75.9 |
| search: orders of a user | 69.6 / 70.0 | 69.6 / 73.8 | 68.5 / 73.1 | 68.2 / 75.7 | 68.4 / 79.5 |
| search: active orders of a user | 69.7 / 70.0 | 69.6 / 73.6 | 68.6 / 73.1 | 68.3 / 75.4 | 68.4 / 79.9 |
| search: orders of an account | 69.7 / 70.9 | 69.5 / 73.2 | 68.6 / 73.1 | 68.3 / 74.9 | 68.3 / 78.7 |
| search: newest order per user | 174.5 / 176.6 | 180.9 / 359.3 | 576.1 / 607.6 | 1606.7 / 1777.8 | 2580.9 / 2833.3 |
| delete | 71.6 / 73.0 | 71.3 / 76.4 | 70.5 / 75.0 | 71.6 / 82.6 | 79.3 / 92.4 |

#### firestore

- Google Firestore, Enterprise edition, 90d5e1a9-483c-4d40-8073-d733b7b0a745.us-east4.firestore.goog:443, the protocol of MongoDB 8.0.0, one document per order, the payload as a sub-document; 300 writes were sent again after the error 112 (contention)
- filled to 10,000 orders: 10,000 creates in 17.8 s, 561 ops/s with 100 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 16 | 64 (4.0×) | 229 (14.4×) | 877 (55.1×) | 1,067 (67.0×) |
| create | 14 | 56 (4.0×) | 199 (14.2×) | 834 (59.6×) | 1,034 (73.9×) |
| load by id | 15 | 58 (4.0×) | 224 (15.3×) | 866 (59.1×) | 1,416 (96.7×) |
| update (version check) | 7 | 27 (4.0×) | 105 (15.5×) | 385 (57.0×) | 648 (95.8×) |
| search: lookup(user, type) | 14 | 55 (4.0×) | 188 (13.7×) | 754 (54.8×) | 1,327 (96.3×) |
| search: orders of a user | 13 | 53 (4.0×) | 189 (14.3×) | 535 (40.5×) | 1,131 (85.6×) |
| search: active orders of a user | 13 | 53 (4.0×) | 188 (14.3×) | 737 (56.1×) | 1,214 (92.3×) |
| search: orders of an account | 13 | 53 (4.0×) | 185 (14.0×) | 762 (57.6×) | 1,151 (87.0×) |
| search: newest order per user | 3 | 10 (4.0×) | 29 (11.3×) | 72 (27.8×) | 87 (33.9×) |
| delete | 13 | 53 (4.0×) | 206 (15.5×) | 820 (61.7×) | 1,262 (95.0×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 62.5 / 66.5 | 62.1 / 64.6 | 62.9 / 121.0 | 63.4 / 122.0 | 65.3 / 135.4 |
| create | 71.3 / 75.3 | 69.7 / 80.6 | 70.4 / 89.1 | 71.1 / 86.0 | 73.8 / 117.1 |
| load by id | 68.0 / 71.7 | 67.3 / 71.1 | 67.8 / 78.8 | 67.9 / 84.4 | 67.2 / 77.2 |
| update (version check) | 147.5 / 155.1 | 144.4 / 150.6 | 146.6 / 170.2 | 148.3 / 174.9 | 146.3 / 163.3 |
| search: lookup(user, type) | 72.3 / 75.6 | 70.9 / 77.0 | 71.3 / 102.4 | 71.5 / 133.9 | 70.9 / 94.4 |
| search: orders of a user | 75.5 / 80.9 | 74.1 / 79.5 | 77.6 / 85.7 | 80.3 / 124.8 | 77.3 / 98.0 |
| search: active orders of a user | 75.8 / 79.9 | 74.2 / 78.4 | 76.7 / 87.4 | 80.5 / 125.9 | 76.7 / 90.8 |
| search: orders of an account | 75.2 / 80.5 | 73.9 / 80.1 | 77.4 / 130.5 | 80.4 / 90.1 | 76.5 / 95.1 |
| search: newest order per user | 382.5 / 412.2 | 349.8 / 412.3 | 424.1 / 550.1 | 542.5 / 885.4 | 756.9 / 1133.9 |
| delete | 74.4 / 89.7 | 73.7 / 99.0 | 73.5 / 88.5 | 73.2 / 96.4 | 73.7 / 100.0 |

#### spanner

- Google Spanner, Standard edition, 100 processing units (a tenth of a node), us-east4, the order as JSON with generated columns for the searches
- filled to 10,000 orders: 10,000 creates in 27.8 s, 360 ops/s with 100 threads

10,000 orders, operations per second (speedup):

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 15 | 59 (4.0×) | 233 (15.6×) | 891 (59.6×) | 1,415 (94.7×) |
| create | 14 | 55 (4.0×) | 210 (15.2×) | 277 (20.0×) | 334 (24.1×) |
| load by id | 15 | 59 (4.0×) | 233 (15.8×) | 934 (63.4×) | 1,462 (99.2×) |
| update (version check) | 7 | 28 (3.9×) | 108 (15.2×) | 260 (36.5×) | 278 (39.0×) |
| search: lookup(user, type) | 15 | 59 (4.0×) | 231 (15.7×) | 890 (60.4×) | 1,250 (84.8×) |
| search: orders of a user | 14 | 56 (3.9×) | 220 (15.4×) | 872 (61.0×) | 1,070 (74.8×) |
| search: active orders of a user | 14 | 57 (4.0×) | 215 (15.0×) | 886 (61.9×) | 1,043 (72.8×) |
| search: orders of an account | 13 | 57 (4.2×) | 220 (16.4×) | 867 (64.8×) | 1,117 (83.5×) |
| search: newest order per user | 6 | 27 (4.2×) | 38 (6.0×) | 29 (4.5×) | 22 (3.4×) |
| delete | 7 | 27 (3.9×) | 100 (14.1×) | 174 (24.6×) | 179 (25.4×) |

10,000 orders, latency p50 / p99, ms:

| operation | K=1 | K=4 | K=16 | K=64 | K=100 |
|---|--:|--:|--:|--:|--:|
| ping (round trip, no data) | 66.7 / 74.1 | 66.9 / 76.0 | 67.0 / 77.1 | 66.0 / 100.5 | 66.2 / 89.8 |
| create | 71.3 / 84.2 | 72.2 / 78.3 | 72.6 / 107.2 | 200.6 / 502.2 | 262.5 / 506.9 |
| load by id | 66.9 / 92.9 | 66.8 / 78.9 | 66.8 / 77.1 | 66.0 / 75.6 | 65.9 / 81.4 |
| update (version check) | 139.9 / 148.8 | 141.1 / 158.0 | 139.8 / 192.9 | 229.5 / 337.2 | 359.1 / 411.1 |
| search: lookup(user, type) | 67.0 / 81.6 | 67.6 / 76.9 | 67.2 / 76.3 | 67.0 / 101.2 | 66.9 / 119.0 |
| search: orders of a user | 69.5 / 81.5 | 69.8 / 80.4 | 69.6 / 78.7 | 67.8 / 109.4 | 68.6 / 155.5 |
| search: active orders of a user | 69.6 / 75.2 | 69.6 / 85.5 | 69.6 / 78.7 | 67.6 / 102.9 | 68.1 / 169.3 |
| search: orders of an account | 70.3 / 93.1 | 69.7 / 78.7 | 69.1 / 90.0 | 67.5 / 111.6 | 68.7 / 134.7 |
| search: newest order per user | 144.2 / 231.4 | 140.4 / 160.8 | 155.4 / 415.9 | 695.8 / 2242.5 | 1279.9 / 4573.6 |
| delete | 141.1 / 166.5 | 138.9 / 245.7 | 138.2 / 561.6 | 293.5 / 1696.1 | 506.1 / 1825.4 |

