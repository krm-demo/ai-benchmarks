# Bring the cloud side back: AWS, MongoDB Atlas and Google Cloud

The databases of this benchmark are disposable. Delete them whenever they are not needed; one
command creates them again, runs the benchmark and publishes the results.

**State on 2026-12-28, after the full run:** the AWS stack is deleted, there is no Atlas cluster and no Spanner instance, so nothing here
costs money (looked up again [that evening](https://github.com/krm-demo/ai-benchmarks/actions/runs/52404043526): no stack in AWS). The one-time setup (role, Atlas service account, variables, secrets, [Google Cloud](#google-cloud-firestore-and-spanner-once)) is in place.
The [full run](https://github.com/krm-demo/ai-benchmarks/actions/runs/52305879391) took all thirteen targets with 10 000 orders.

## The next round, step by step

0. Google Cloud: nothing to do, its [setup](#google-cloud-firestore-and-spanner-once) was done on 2026-12-28.
1. The free check of the clouds: [Check that a run can start](#check-that-a-run-can-start-free-changes-nothing).
2. A cheap try first, when the template or the code of a cloud target has changed since the last full run (see
   [Tested and not tested](#tested-and-not-tested)):
   ```
   gh workflow run aurora-benchmark.yml --repo krm-demo/ai-benchmarks -f orders=1000
   ```
3. The full run: [Run it again](#run-it-again).
4. Look at the results on https://krm-demo.github.io/ai-benchmarks/.
5. Delete the AWS part: [Delete the AWS part after a run](#delete-the-aws-part-after-a-run).

## Run it again

```
gh workflow run aurora-benchmark.yml --repo krm-demo/ai-benchmarks
```

or in the browser: [Actions → aurora-benchmark](https://github.com/krm-demo/ai-benchmarks/actions/workflows/aurora-benchmark.yml)
→ *Run workflow*. That one run:

1. asks MongoDB Atlas for a new M10 cluster;
2. creates the AWS stack `aurora-benchmark` when it is missing (about 10 minutes): both Aurora
   clusters, the DynamoDB table, both S3 buckets, the security group, new passwords;
3. opens both Aurora clusters and Atlas for its own IP only, creates a Spanner instance, runs the benchmark, deletes the instance, closes the ports;
4. deletes the Atlas cluster and publishes the results to https://krm-demo.github.io/ai-benchmarks/.

It takes about an hour and costs about $0.80 (on 2026-12-28: 49 minutes and $0.78; AWS 0.45, Atlas 0.08, Firestore 0.07–0.16, Spanner
0.09). The report of the run says a few cents less: [why](README.md#cost). Atlas, Firestore and Spanner cost nothing between runs. **The AWS stack
stays and costs about $8 a month until it is deleted.** For a cheap try use the input `orders` = 1000.

## Delete the AWS part after a run

```
gh workflow run aurora.yml --repo krm-demo/ai-benchmarks -f command=down -f confirm=down
```

It deletes the stack `aurora-benchmark` with its test data, for good, in about 15 minutes: the table
and the buckets go in the first half a minute, the Aurora instances take most of the time. The
automatic backups, the passwords and the public addresses go with the clusters. What stays costs nothing and
is all that the next run needs: the role `ai-benchmarks-github` in AWS, the project and its service
account in Atlas, the variables and secrets of this repository, the published results.

## Check that a run can start (free, changes nothing)

```
gh workflow run aurora.yml --repo krm-demo/ai-benchmarks -f command=status
gh workflow run atlas.yml --repo krm-demo/ai-benchmarks -f command=status
gh workflow run google-cloud.yml --repo krm-demo/ai-benchmarks -f command=status
```

- `aurora`: GitHub can sign in to AWS; it says whether the stack exists ("there is no stack" is fine).
- `atlas`: GitHub can sign in to Atlas; it lists the clusters (none between runs) and the day when
  the secret of the service account expires.
- `google-cloud`: GitHub can sign in to Google; it shows the Firestore database, its four indexes (all `READY`) and the
  Spanner instances (none between runs).

## Google Cloud: Firestore and Spanner (once)

By the owner of the Google project. It costs nothing by itself.

1. Open [Cloud Shell](https://shell.cloud.google.com), signed in to the account of the project, and run there (the id
   of the project is `krm-demo-519005`):
   ```
   curl -fsSLO https://raw.githubusercontent.com/krm-demo/ai-benchmarks/main/aurora-dynamodb-s3/infra/google/bootstrap.sh
   bash bootstrap.sh krm-demo-519005
   ```
   It says what it will do and waits for Enter: an empty Firestore database with four indexes, a service account
   without a key, and the trust in the branch `main` of this repository. It ends with a box `READY`. To run it
   again does no harm.
2. Save the two values of the box as variables of this repository, `GCP_PROJECT_ID` last (it switches both targets
   on). On a computer with `gh`, the script of [gh-ops](https://github.com/krm-demo/gh-ops) asks for the box and sets
   them:
   ```
   bash <(gh api -H "Accept: application/vnd.github.raw" repos/krm-demo/gh-ops/contents/scripts/set-repo-variables.sh) krm-demo/ai-benchmarks
   ```
   or by hand: [Settings → Secrets and variables → Actions → Variables](https://github.com/krm-demo/ai-benchmarks/settings/variables/actions).
3. The free check: `gh workflow run google-cloud.yml --repo krm-demo/ai-benchmarks -f command=status`.
4. A first try of Google alone, before a full run: about $0.12, no AWS stack, no Atlas cluster, not published:
   ```
   gh workflow run aurora-benchmark.yml --repo krm-demo/ai-benchmarks -f orders=1000 -f publish=false -f atlas=false \
     -f aurora=false -f mysql=false -f dynamodb=false -f s3=false -f s3express=false
   ```
   Look at three things in its log and report: the line `[firestore] the plan of load by id` (see below), the race of both
   (one winner in every round), and that the step *Spanner: delete the instance* left none.

**The plan of load by id.** Firestore makes no index on `_id` by itself, and Google's pages do not say whether a
search by `_id` needs one. The try of 2026-12-28 answered it: the plan reads the document by its key (`VALUES`, `FETCH`), it does not
scan the table, so no index is needed and a full run stays at $0.07–0.16. If a later log shows `TableScan`, add the line
`index _id` to `bootstrap.sh` and run it again before a full run: it would cost about $2.

**The update of Firestore** can be raced alone, for less than a cent:
`gh workflow run google-cloud.yml --repo krm-demo/ai-benchmarks -f command=firestore-updates`.

To take all of it away: `infra/google/delete.sh`, in the same way as the first step.

## When the secret of Atlas has expired

A secret of an Atlas service account lives a year at most
([MongoDB's page](https://www.mongodb.com/docs/atlas/tutorial/rotate-service-account-secrets/)). Then the
workflow `atlas` fails to sign in. Only the owner can do this, signed in to Atlas:

1. In the [Atlas](https://cloud.mongodb.com) project of the benchmark open the service account and
   generate a new client secret.
2. Save it here; the command asks for the value and does not show it:
   ```
   gh secret set ATLAS_CLIENT_SECRET --repo krm-demo/ai-benchmarks
   ```
3. Run the free check of `atlas` above.

## From nothing (a new AWS account, or the one-time setup is gone)

**AWS**, with administrator credentials of the account:

1. Deploy the role and save its ARN as the variable `BENCH_ROLE_ARN`: see
   [AWS setup (once)](../README.md#aws-setup-once).
2. In another AWS account: `scripts/bench-aws.sh` checks the account number, change `ACCOUNT` in it.
   The default VPC of the region must exist.

**Atlas**, by hand in the [Atlas](https://cloud.mongodb.com) UI:

1. An organization with a payment method: an M10 is not free.
2. A project for the benchmark alone. The workflows delete every cluster named `bench-*` in it.
3. In that project, a service account with the role *Project Owner*, and its client secret. The
   organization must not require an IP access list for the Atlas Administration API: the address of
   a GitHub runner is new every time.
4. Save the three values here:
   ```
   gh variable set ATLAS_PROJECT_ID --repo krm-demo/ai-benchmarks
   gh secret set ATLAS_CLIENT_ID --repo krm-demo/ai-benchmarks
   gh secret set ATLAS_CLIENT_SECRET --repo krm-demo/ai-benchmarks
   ```

**Google Cloud**: [as above](#google-cloud-firestore-and-spanner-once), with the id of your project.

Then the free check, then the run. Without `BENCH_ROLE_ARN`, `ATLAS_PROJECT_ID` or `GCP_PROJECT_ID` the run leaves
that cloud out and measures the rest.

## When a run cannot create or update the stack

The step *Databases are up* prints the reason. The stack holds only test data, so the cure for a
stack that failed to be created or that cannot take a new template is to delete it (`down` above)
and run the benchmark again. An index of the DynamoDB table that was renamed is such a case:
CloudFormation cannot swap it in place.

An Atlas cluster that a broken run left behind costs about $2 a day; the next run deletes it, or:

```
gh workflow run atlas.yml --repo krm-demo/ai-benchmarks -f command=down
```

A Spanner instance left behind costs about $2 a day too, with the same two cures:

```
gh workflow run google-cloud.yml --repo krm-demo/ai-benchmarks -f command=spanner-down
```

## Tested and not tested

| what | state |
|---|---|
| `aurora` `down` | worked on 2026-12-22 ([run](https://github.com/krm-demo/ai-benchmarks/actions/runs/51097610133)), 15 minutes; a look at the account afterwards found nothing left of the stack |
| `aurora` `status` without a stack, `atlas` `status` | worked on 2026-12-22 and 2026-12-28 |
| the sign-in to AWS with `configure-aws-credentials` 6.3.3 | worked in [`aurora` `status`](https://github.com/krm-demo/ai-benchmarks/actions/runs/52404043526) on 2026-12-28; the full run used the version before it |
| creating the stack from nothing and a full run with Atlas | worked on 2026-12-06 and 2026-12-07, with the template and code of that time |
| creating the stack from the current template (the index `byAccount`), and the current code against the cloud | worked in the [full run of 2026-12-28](https://github.com/krm-demo/ai-benchmarks/actions/runs/52305879391) |
| `aurora` `down` after it | worked on 2026-12-28; it wakes both Aurora clusters for about ten minutes, $0.06 |
| `atlas` `down` with a cluster left behind, a new Atlas secret, the setup from nothing in new accounts | **not tested** as written here |
| Firestore: the way of working of its target (no index created, `hello`, the plan of a load) | tested in every build against a `mongod` in Docker, which is not Firestore |
| Spanner: the schema, every query and the race | tested in every build against Google's emulator in Docker, which is not Spanner |
| `infra/google/bootstrap.sh`, the action `google-cloud` | worked on 2026-12-28 in the project of the benchmark |
| `infra/google/delete.sh` | run against a stand-in for `gcloud` on 2026-12-28; the real `gcloud` accepts its flags. **Not run** in a Google project |
| the race of the pollers: PostgreSQL, MySQL, H2, MongoDB, DynamoDB Local | tested in every build |
| the race of the pollers: Spanner, Firestore | tested in every build against the emulator and the embedded `mongod`, and against the services with 1 000 orders in the run of 2026-12-28: each order once |
| the race of the pollers: S3 | tested in every build against a stand-in in the test, and against S3 and S3 Express in the full run of 2026-12-28: each order once |
| the race of the pollers in the cloud: its speed on a full table | [measured](README.md#taking-orders-a-table-as-a-queue) in the full run of 2026-12-28. Two races do not finish in two minutes and are stopped: Firestore, and Aurora MySQL without `SKIP LOCKED` |
| why only about five of the hundred pollers of Firestore are at work at once | **not found out** |
| S3 without `Expect: 100-continue`, a table filled and emptied many times | **not tested** |
| the sign-in to Google, the real Firestore and Spanner with 1 000 orders | worked in [a run of 2026-12-28](https://github.com/krm-demo/ai-benchmarks/actions/runs/52286906936), about $0.12, but for the race of Firestore: its `updateOne` let up to 16 of 16 threads win |
| an update of Firestore in a transaction | [raced against the real Firestore](https://github.com/krm-demo/ai-benchmarks/actions/runs/52293653306) on 2026-12-28: one winner in each of 20 rounds |
| Google's part with 10 000 orders, its cost | worked in the full run of 2026-12-28: $0.07–0.16 for Firestore, $0.09 for Spanner |
| the credentials of Google after an hour of a run | **not tested**: that run was over in 49 minutes |

Change this table, and the state at the top, after the next round.
