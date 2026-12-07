# ai-benchmarks

Benchmarks of krm-demo, one folder each. Every folder builds and runs on its own; the
workflows of a folder are named after it.

| benchmark | what it compares | runs |
|---|---|---|
| [aurora-dynamodb-s3](aurora-dynamodb-s3/) «Что тебе снится, крейсер Аврора?» | the same CRUD scenario on Aurora Serverless v2 PostgreSQL and MySQL, DynamoDB, S3, S3 Express One Zone and MongoDB Atlas (and local twins: embedded Postgres, H2, DynamoDB Local, embedded MongoDB, MySQL in Docker): latency of one request, and what a run costs | **build** on every push (local targets); **aurora-benchmark** by hand (AWS, not free) |
| [json-benchmark](json-benchmark/) (the article «Jackson vs jq») | Jackson in a GraalVM native image, and the start-up of one small JSON-to-table program on four JVMs, as a native executable and in jq, Go, Node.js and Python | **json-table**, **native-tests** on pushes to it; **json-table-bench** on pushes to `json-table/` and by hand, its report is a release `json-table-bench-N` (free) |

The results of a run of **aurora-benchmark** are on the summary page of that run (Actions) and in its artifact
(`summary.md` for people, `results.json` for machines, 90 days), and stay in the archive of all
runs: https://krm-demo.github.io/ai-benchmarks/ (the branch `gh-pages`; `index.json` lists them).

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
