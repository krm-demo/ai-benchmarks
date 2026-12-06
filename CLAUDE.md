# ai-benchmarks — notes for Claude

Benchmarks of krm-demo, one folder each; see README.md. The first and so far only one is
`aurora-dynamodb-s3/` («Что тебе снится, крейсер Аврора?»).

If `HANDOFF.md` exists in the root, read it first: it lists the open one-time steps and what is
already done. Remove a step from it when it is done; delete the file when nothing is left.

## Rules

- **AWS costs money.** Ask the owner before anything that creates, changes or deletes AWS
  resources, and before starting the workflow `aurora-benchmark` (one run of 10 000 orders is
  about $0.35–0.75 and three and a half hours with every cloud target). Reading (`describe-*`, `list-*`, `gh run view`) needs no question.
- AWS account of the benchmarks: **560574854768**, region **us-east-1**. Check
  `aws sts get-caller-identity` before any AWS command; stop if it is another account.
- The role of the workflows (`infra/github-role.yaml`, stack `ai-benchmarks-github-role`) may
  touch only `aurora-benchmark*` resources. Never widen it without asking.
- `VersionedEntity` and `VersionedEntityJdbcClient` (`aurora-dynamodb-s3/src/main/java/.../persistence/jdbc`)
  are kept identical in code to their originals in another project: change them only when the
  owner asks.
- No names of the earlier project (its business objects, its repository) in code, docs or
  commit messages: this repository is public, that one is closing.
- Results are not copied into the repository: they live on the summary page and in the artifact
  of each workflow run. A run is worth repeating only when something changed (code, region,
  capacity, an AWS release).

## Build

```
cd aurora-dynamodb-s3
mvn -B verify -Dbench.orders=1000     # the local targets only; the same as the workflow "build"
```

Java 21. The report of a run: `aurora-dynamodb-s3/target/benchmark/summary.md`.

## Workflows

| workflow | when | what |
|---|---|---|
| `build` | every push | the local targets, 1 000 orders; free |
| `aurora-benchmark` | by hand | the full run against AWS (input `orders`, default 10 000) |
| `aurora` | by hand | `status` / `up` / `start` / `stop` / `down` of the stack `aurora-benchmark` |

`gh workflow run aurora-benchmark.yml` starts it; `gh run watch` follows it.
