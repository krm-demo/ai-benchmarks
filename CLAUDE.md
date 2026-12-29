# ai-benchmarks — notes for Claude

<!-- krm-demo-rules:begin. The same block is in every repository of krm-demo: change it in all of them at once. -->
## Rules for every AI session that commits here

These rules hold for every session: local, cloud or phone, in this repository or in any other repository of
krm-demo. Several sessions often work at the same time, sometimes in one repository. The full version is the
`krm-demo-workshop` skill on claude.ai.

**Tasks**
- Tasks arrive as GitHub issues labelled `claude-code`. A PR references its issue (`Part of #N` or `Closes #N`).
  Tick the checklist of the issue as you go, and comment on the issue when something blocks you.
- Close the issue when everything is merged and CI is green; afterwards look for new `claude-code` issues.

**Branches and pull requests**
- Work on a branch, never directly on the default branch. Commit as `krm-demo <krm-demo@users.noreply.github.com>`.
- Merge only with `gh pr merge <N> --merge --delete-branch`. **Never squash or rebase**: the history stays as it is.
- Never force-push.
- Merge only a green PR: `gh pr checks <N> --watch --fail-fast && gh pr merge <N> --merge --delete-branch`. `main` is
  protected by the ruleset "protect main" (the check `aurora-dynamodb-s3` must pass, changes only through a PR, merge commits only,
  no force-push); when a rule gets in the way, ask the owner, never get around it.
- No stale pull requests or branches: when the work ends, everything is merged (and released when that is due) or
  deleted. Do not leave a PR "for later".
- Parallel sessions: before you start, run `gh pr list`. Do not touch branches or PRs of another session. When the
  work overlaps, agree in a comment on the other PR who merges first; the second one merges the default branch
  into its own branch with a plain merge.
- Pass long PR and issue texts with `--body-file`, not on the command line.

**Releases and publishing**
- **Ask the owner before anything that publishes**: Maven Central, the Gradle Plugin Portal, krm-demo.org (tags `v*`),
  or a release of this repository that others download. Pushing to the default branch and previews are ordinary work.
- The native binaries of th-tool and their channels (th-tool-native, homebrew-native, scoop-native, linux-native) are
  updated by the GitHub App `krm-demo-release-bot`: do not run or edit their release workflows by hand.

**Safety**
- Never print secrets (tokens, keys, passwords): not in output, logs, commits or PRs.
- Do not publish the owner's email address or send it to external services.
- On the owner's machine, never run `jbang app install` or `jbang app setup`: they append PATH lines to `~/.zshrc`
  and `~/.bash_profile`.
- AWS: read-only commands only; ask the owner before changing IAM, S3, CloudFront, ACM or Route 53.
<!-- krm-demo-rules:end -->

Benchmarks of krm-demo, one folder each; see README.md:
- `aurora-dynamodb-s3/` («Что тебе снится, крейсер Аврора?»), the article `crud-benchmark` of krm-demo.org;
- `json-benchmark/` (Jackson in a native image, json-table), the article `jackson-vs-jq`; moved from
  `ai-misc-graalvm` on 2026-12-07. Its releases `json-table-bench-9` and `json-table-bench-12` are linked from the article:
  never delete them. The workflow `json-table-bench` skips only the first when it prunes old releases (`PINNED`).

If `HANDOFF.md` exists in the root, read it first: it lists the open one-time steps and what is
already done. Remove a step from it when it is done; delete the file when nothing is left.

## Rules

- **The clouds cost money.** Ask the owner before anything that creates, changes or deletes resources in
  AWS, Atlas or Google Cloud, and before starting the workflow `aurora-benchmark` (one run of 10 000 orders is
  about $0.80 and an hour with every cloud target ($0.78 and 49 minutes on 2026-12-28): the matrix of threads 1, 4, 16, 64 … 256; the Atlas M10 and the Spanner instance are created for the run and deleted after it). Reading (`describe-*`, `list-*`, `gh run view`) needs no question.
- AWS account of the benchmarks: **560574854768**, region **us-east-1**. Check
  `aws sts get-caller-identity` before any AWS command; stop if it is another account.
- The role of the workflows (`infra/github-role.yaml`, stack `ai-benchmarks-github-role`) may
  touch only `aurora-benchmark*` resources. Never widen it without asking. The same holds for the Google account
  `ai-benchmarks-run` (`aurora-dynamodb-s3/infra/google/bootstrap.sh`): the Firestore database `aurora-benchmark` and the
  Spanner instances `aurora-benchmark-*` of the project `krm-demo-519005`, which holds other things too.
- Which storages take part: the rule in `aurora-dynamodb-s3/README.md` ("Who gets in"); the article on krm-demo.org
  states the same one, so change both.
- `VersionedEntity`, `EntityTable`, `SqlDialect` and `UuidV7Generator` (`aurora-dynamodb-s3/src/main/java/.../persistence`)
  know nothing about orders (that is `OrderTable`), so that they can become a library later.
- No names of the earlier project (its business objects, its repository) in code, docs or
  commit messages: this repository is public, that one is closing.
- Results are not committed to `main`. Every run of `aurora-benchmark` shows `summary.md` on its
  summary page and keeps `summary.md` + `results.json` in its artifact (90 days); the job
  `publish` adds both to the archive on the branch `gh-pages` (https://krm-demo.github.io/ai-benchmarks/,
  `index.json` lists the runs). The site krm-demo.org takes the results from there. The pages of that
  site (landing page, a page per run, `sitemap.xml`) are generated by `.github/scripts/pages-index.py`; a push
  to `main` that changes it or `.github/pages/` (static files copied to the root, e.g. Google's verification
  file) rebuilds them. A run is
  worth repeating only when something changed (code, region, capacity, an AWS release).

## Build

The root `pom.xml` only aggregates the modules (`mvn verify` from the root builds everything,
`-pl <folder>` one of them); each module keeps its own parent and builds alone from its folder,
which is what the workflows do.

```
cd aurora-dynamodb-s3
mvn -B verify -Dbench.orders=1000     # the local targets only; the same as the workflow "build"
gh workflow run build.yml --ref <branch> -f orders=10000     # the same with a full table, on GitHub, free
```

Java 21. The report of a run: `aurora-dynamodb-s3/target/benchmark/summary.md` (for people) and
`results.json` (for machines). `aurora-dynamodb-s3/scripts/bench-aws.sh` runs it from this machine
against the stack (opens the ports for this IP and closes them again).

## Workflows

| workflow | when | what |
|---|---|---|
| `build` | every push | the local targets, 1 000 orders; free |
| `aurora-benchmark` | by hand | the full run against AWS, Atlas and Google Cloud (inputs: `orders`, default 10 000, one switch for each target, `publish`) |
| `aurora` | by hand | `status` / `up` / `start` / `stop` / `down` of the stack `aurora-benchmark` |
| `json-table`, `native-tests` | pushes to `json-benchmark/` | json-table on the JVM and native; Jackson and Spring Boot in a native image; free |
| `json-table-bench` | pushes to `json-benchmark/json-table/`, by hand | the start-up benchmark; publishes the release `json-table-bench-N` (N = run number + 9); free |
| `atlas` | by hand | `status` / `down` of the Atlas project `ATLAS_PROJECT_ID` (service account in the secrets `ATLAS_CLIENT_ID`, `ATLAS_CLIENT_SECRET`) |
| `google-cloud` | by hand | `status` / `spanner-down` / `firestore-updates` (a race of three kinds of update, under 1 cent) of the Google project `GCP_PROJECT_ID` (no secret: OIDC, the branch `main` only) |
| `publish-run` | after every `aurora-benchmark`, pushes to `main` that change the pages, by hand | adds a run to the archive on `gh-pages` and rebuilds its pages; free |

Every step to delete the cloud databases and bring them back: `aurora-dynamodb-s3/REBUILD.md`.
`gh workflow run aurora-benchmark.yml` starts it; `gh run watch` follows it.
