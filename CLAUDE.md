# ai-benchmarks — notes for Claude

Benchmarks of krm-demo, one folder each; see README.md:
- `aurora-dynamodb-s3/` («Что тебе снится, крейсер Аврора?»), the article `crud-benchmark` of krm-demo.org;
- `json-benchmark/` (Jackson in a native image, json-table), the article `jackson-vs-jq`; moved from
  `ai-misc-graalvm` on 2026-12-07. Its release `json-table-bench-9` is linked from the article: never
  delete it (the workflow `json-table-bench` skips it when it prunes old releases).

If `HANDOFF.md` exists in the root, read it first: it lists the open one-time steps and what is
already done. Remove a step from it when it is done; delete the file when nothing is left.

## Rules

- **AWS costs money.** Ask the owner before anything that creates, changes or deletes AWS
  resources, and before starting the workflow `aurora-benchmark` (one run of 10 000 orders is
  about $0.45–0.60 and 1–1.5 hours with every cloud target and MongoDB Atlas: the matrix of threads 1, 4, 16, 64 … 256; the Atlas M10 is created for the run and deleted after it). Reading (`describe-*`, `list-*`, `gh run view`) needs no question.
- AWS account of the benchmarks: **560574854768**, region **us-east-1**. Check
  `aws sts get-caller-identity` before any AWS command; stop if it is another account.
- The role of the workflows (`infra/github-role.yaml`, stack `ai-benchmarks-github-role`) may
  touch only `aurora-benchmark*` resources. Never widen it without asking.
- `VersionedEntity` and `VersionedEntityJdbcClient` (`aurora-dynamodb-s3/src/main/java/.../persistence/jdbc`)
  are kept identical in code to their originals in another project: change them only when the
  owner asks.
- No names of the earlier project (its business objects, its repository) in code, docs or
  commit messages: this repository is public, that one is closing.
- Results are not committed to `main`. Every run of `aurora-benchmark` shows `summary.md` on its
  summary page and keeps `summary.md` + `results.json` in its artifact (90 days); the job
  `publish` adds both to the archive on the branch `gh-pages` (https://krm-demo.github.io/ai-benchmarks/,
  `index.json` lists the runs). The site krm-demo.org takes the results from there. A run is
  worth repeating only when something changed (code, region, capacity, an AWS release).

## Build

The root `pom.xml` only aggregates the modules (`mvn verify` from the root builds everything,
`-pl <folder>` one of them); each module keeps its own parent and builds alone from its folder,
which is what the workflows do.

```
cd aurora-dynamodb-s3
mvn -B verify -Dbench.orders=1000     # the local targets only; the same as the workflow "build"
```

Java 21. The report of a run: `aurora-dynamodb-s3/target/benchmark/summary.md` (for people) and
`results.json` (for machines). `aurora-dynamodb-s3/scripts/bench-aws.sh` runs it from this machine
against the stack (opens the ports for this IP and closes them again).

## Workflows

| workflow | when | what |
|---|---|---|
| `build` | every push | the local targets, 1 000 orders; free |
| `aurora-benchmark` | by hand | the full run against AWS (input `orders`, default 10 000) |
| `aurora` | by hand | `status` / `up` / `start` / `stop` / `down` of the stack `aurora-benchmark` |
| `json-table`, `native-tests` | pushes to `json-benchmark/` | json-table on the JVM and native; Jackson and Spring Boot in a native image; free |
| `json-table-bench` | pushes to `json-benchmark/json-table/`, by hand | the start-up benchmark; publishes the release `json-table-bench-N` (N = run number + 9); free |
| `atlas` | by hand | `status` / `down` of the Atlas project `ATLAS_PROJECT_ID` (service account in the secrets `ATLAS_CLIENT_ID`, `ATLAS_CLIENT_SECRET`) |

`gh workflow run aurora-benchmark.yml` starts it; `gh run watch` follows it.
