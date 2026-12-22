# Bring the cloud side back: AWS and MongoDB Atlas

The databases of this benchmark are disposable. Delete them whenever they are not needed; one
command creates them again, runs the benchmark and publishes the results.

**State on 2026-12-22:** the AWS stack is deleted and there is no Atlas cluster, so nothing here
costs money. The one-time setup (role, Atlas service account, variables, secrets) is in place.

## The next round, step by step

1. The free check of both clouds: [Check that a run can start](#check-that-a-run-can-start-free-changes-nothing).
2. A cheap try first, because the current template has not been created in AWS yet (see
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
3. opens both for its own IP only, runs the benchmark, closes the ports;
4. deletes the Atlas cluster and publishes the results to https://krm-demo.github.io/ai-benchmarks/.

It takes 1–1.5 hours and costs about $0.45–0.60. Atlas costs nothing between runs. **The AWS stack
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
```

- `aurora`: GitHub can sign in to AWS; it says whether the stack exists ("there is no stack" is fine).
- `atlas`: GitHub can sign in to Atlas; it lists the clusters (none between runs) and the day when
  the secret of the service account expires.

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

Then the free check, then the run. Without `BENCH_ROLE_ARN` or `ATLAS_PROJECT_ID` the run leaves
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

## Tested and not tested

| what | state |
|---|---|
| `aurora` `down` | worked on 2026-12-22 ([run](https://github.com/krm-demo/ai-benchmarks/actions/runs/51097610133)), 15 minutes; a look at the account afterwards found nothing left of the stack |
| `aurora` `status` without a stack, `atlas` `status` | worked on 2026-12-22 |
| creating the stack from nothing and a full run with Atlas | worked on 2026-12-06 and 2026-12-07, with the template and code of that time |
| creating the stack from the **current** template (the index `byAccount`), and the current code against the cloud | **not tested**: only the local targets have run since the change of 2026-12-13 |
| `atlas` `down` with a cluster left behind, a new Atlas secret, the setup from nothing in new accounts | **not tested** as written here |

Change this table, and the state at the top, after the next round.
