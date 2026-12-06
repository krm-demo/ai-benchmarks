# Handoff: open one-time steps (2026-12-06)

Written at the end of a cloud session, for the Claude Code session on the owner's laptop. That
session has the owner's `gh` and `aws` sign-ins, which the cloud session did not. Do the steps
in order; delete each from this file when it is done, and the file when it is empty.

## Already done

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

## 1. Repository description and topics

Free, no AWS. Run it:

```
gh repo edit krm-demo/ai-benchmarks \
  --description "Benchmarks of krm-demo. First: «Что тебе снится, крейсер Аврора?» — the same CRUD on Aurora Serverless v2 PostgreSQL, DynamoDB and S3, with latency and cost per run" \
  --homepage https://krm-demo.org \
  --add-topic benchmark --add-topic aws --add-topic aurora --add-topic dynamodb --add-topic s3 --add-topic postgresql
```

## 2. The AWS role of the workflows

An IAM change: show the owner the command and run it when they agree. First
`aws sts get-caller-identity` must show account 560574854768.

```
aws cloudformation deploy --region us-east-1 --stack-name ai-benchmarks-github-role \
  --template-file infra/github-role.yaml --capabilities CAPABILITY_NAMED_IAM
ARN=$(aws cloudformation describe-stacks --region us-east-1 --stack-name ai-benchmarks-github-role \
  --query "Stacks[0].Outputs[?OutputKey=='RoleArn'].OutputValue" --output text)
echo "$ARN"
```

- The account already has GitHub's OIDC provider (an older stack created it), so the template's
  default `CreateOidcProvider=false` is right. If the deploy fails because the provider is
  missing, deploy again with `--parameter-overrides CreateOidcProvider=true`.
- Do **not** delete the older role stack of the same account (the other role that trusts
  `token.actions.githubusercontent.com`) while this role exists: it probably owns that OIDC
  provider. The owner knows which one it is.

## 3. The repository variable

```
gh variable set BENCH_ROLE_ARN -R krm-demo/ai-benchmarks --body "$ARN"
```

## 4. The first full run

About two hours (plus ~10 minutes the first time: the stack `aurora-benchmark` is created) and
about $0.32. Ask the owner, then:

```
gh workflow run aurora-benchmark.yml -R krm-demo/ai-benchmarks
gh run watch -R krm-demo/ai-benchmarks $(gh run list -R krm-demo/ai-benchmarks -w aurora-benchmark -L 1 --json databaseId -q '.[0].databaseId')
```

If the step "Databases are up" fails, its log names the AWS error (the action prints the failed
stack events). When it is done, give the owner the table "Median (p50)" and the cost section from
the summary page (`gh run view <id> --log | sed -n '/Что тебе снится/,/### Local/p'`).
