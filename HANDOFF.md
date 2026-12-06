# Handoff: open one-time steps (2026-12-06)

Written at the end of a cloud session, for the Claude Code session on the owner's laptop. That
session has the owner's `gh` and `aws` sign-ins, which the cloud session did not. Do the steps
in order; delete each from this file when it is done, and the file when it is empty.

## Already done

- The role `ai-benchmarks-github` (stack `ai-benchmarks-github-role`, sessions up to 4 hours) is
  deployed, and the repository variable `BENCH_ROLE_ARN` is set (2026-12-06).

- The benchmark moved here from an earlier project: `aurora-dynamodb-s3/`, with `Order` as its
  business object. The workflow `build` is green on `main` (local targets, 1 000 orders).
- Last full run before the move (2026-12-04, 10 000 items, us-east-1, p50 in ms):

  | | Aurora | DynamoDB | S3 |
  |---|--:|--:|--:|
  | ping | 34 | 40 | 43 |
  | create | 36 | 41 | 96 |
  | load by id | 27 | 39 | 57 |
  | update | 33 | 43 | 106 |
  | delete | 35 | 43 | 52 |

  Estimated cost of that run: $0.32. Use it to check that the first run here looks the same.

## 4. The first full run

About half an hour with every cloud target (one thread on 500 orders, then 10 000 orders in
parallel, then the race) and about $0.25–0.50. The stack exists already (created by the first
run of 1 000 orders, 2026-12-06). Aurora MySQL and S3 Express are new since the run of
2026-12-04, so their lines have nothing to compare with. Ask the owner, then:

```
gh workflow run aurora-benchmark.yml -R krm-demo/ai-benchmarks
gh run watch -R krm-demo/ai-benchmarks $(gh run list -R krm-demo/ai-benchmarks -w aurora-benchmark -L 1 --json databaseId -q '.[0].databaseId')
```

If the step "Databases are up" fails, its log names the AWS error (the action prints the failed
stack events). When it is done, give the owner the table "Median (p50)" and the cost section from
the summary page (`gh run view <id> --log | sed -n '/Что тебе снится/,/### Local/p'`).
