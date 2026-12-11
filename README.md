# ai-benchmarks

Benchmarks of krm-demo, one folder each, with the code and the workflows that produce the numbers
of articles on [krm-demo.org](https://krm-demo.org). Every folder builds and runs on its own, and
the root `pom.xml` builds them all together.

| benchmark | what it compares | runs |
|---|---|---|
| [aurora-dynamodb-s3](aurora-dynamodb-s3/) «Что тебе снится, крейсер Аврора?» | the same CRUD scenario on Aurora Serverless v2 PostgreSQL and MySQL, DynamoDB, S3, S3 Express One Zone and MongoDB Atlas (and local twins: embedded Postgres, H2, DynamoDB Local, embedded MongoDB, MySQL in Docker): latency of one request, and what a run costs | **build** on every push (local targets); **aurora-benchmark** by hand (AWS, not free) |
| [json-benchmark](json-benchmark/) (the article «Jackson vs jq») | Jackson in a GraalVM native image, and the start-up of one small JSON-to-table program on four JVMs, as a native executable and in jq, Go, Node.js, Python and th-tool | **json-table**, **native-tests** on pushes to it; **json-table-bench** on pushes to `json-table/` and by hand, its report is a release `json-table-bench-N` (free) |

The results of a run of **aurora-benchmark** are on the summary page of that run (Actions) and in its artifact
(`summary.md` for people, `results.json` for machines, 90 days), and stay in the archive of all
runs: https://krm-demo.github.io/ai-benchmarks/ (the branch `gh-pages`; `index.json` lists them).

## Build and run from the root

The root `pom.xml` aggregates every module: open it in IntelliJ IDEA (*File → Open → pom.xml →
Open as Project*) to get them all in one project, or run Maven from the root of the checkout.
Each module keeps its own parent and versions and still builds alone from its folder.

```
mvn verify                                                  # everything, local targets only (free)
mvn -pl aurora-dynamodb-s3 verify -Dbench.orders=1000       # the CRUD benchmark, a small table
mvn -pl json-benchmark/json-table package                   # the json-table jar
mvn -pl json-benchmark,json-benchmark/spring-boot-binding test   # Jackson cases on the JVM
```

| module | folder | needs |
|---|---|---|
| `aurora-dynamodb-s3` | [aurora-dynamodb-s3/](aurora-dynamodb-s3/) | Java 21; Docker for its MySQL target (skipped without it) |
| `jackson-native-image` | [json-benchmark/](json-benchmark/) | Java 21; GraalVM 25 for `-Pnative` |
| `spring-boot-binding` | [json-benchmark/spring-boot-binding/](json-benchmark/spring-boot-binding/) | Java 21; GraalVM 25 for `-PnativeTest` |
| `json-table` | [json-benchmark/json-table/](json-benchmark/json-table/) | Java 21; GraalVM 25 for `-Pnative`; jq, Go, Node.js, Python, th-tool and JBang for its benchmark |

Native images and the benchmarks themselves are run from the folder of a module (its README) or
by the workflows.

## AWS setup (once)

The AWS workflows sign in through GitHub's OIDC: no keys are stored anywhere.

1. Deploy the role, in the account of the benchmarks (any region; IAM is global):
   ```
   aws cloudformation deploy --stack-name ai-benchmarks-github-role \
     --template-file infra/github-role.yaml --capabilities CAPABILITY_NAMED_IAM
   aws cloudformation describe-stacks --stack-name ai-benchmarks-github-role \
     --query "Stacks[0].Outputs[?OutputKey=='RoleArn'].OutputValue" --output text
   ```
   In an account without the OIDC provider of GitHub add
   `--parameter-overrides CreateOidcProvider=true`.
2. Settings → Secrets and variables → Actions → **Variables**: `BENCH_ROLE_ARN` = the output
   above; optionally `BENCH_REGION` (default `us-east-1`).

The role may touch only the resources of the benchmarks (`aurora-benchmark*`), see
[infra/github-role.yaml](infra/github-role.yaml).

## Security

- **AWS through OIDC only**: no stored keys. The role trusts only branches of this repository
  (`repo:krm-demo/ai-benchmarks:ref:refs/heads/*`), never pull requests or other repositories, and may touch only
  the resources of the benchmarks.
- **The AWS token goes only to the jobs that sign in to AWS**: every workflow has `contents: read` at the top level;
  `id-token: write` and `contents: write` (gh-pages) sit on the jobs that need them.
- **Actions are pinned by commit SHA**, with the version in a comment; Dependabot updates both every week.
- **Library versions are pinned on purpose**, so that results stay comparable between runs and articles: Dependabot
  makes no version updates for Maven. Security alerts for them are on and are reviewed by hand; a benchmark may keep a
  vulnerable version it measures, with the reason written down (the benchmarks run in CI and serve nobody).
