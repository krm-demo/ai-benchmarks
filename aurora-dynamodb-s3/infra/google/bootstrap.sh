#!/usr/bin/env bash
# One time, by the owner, in the Cloud Shell of a Google Cloud project with billing (REBUILD.md):
#
#   bash bootstrap.sh <project id>
#
# Prepares the project for the targets firestore and spanner of the benchmark: an empty Firestore database that
# stays, and an account that the workflow aurora-benchmark signs in to without a key. It says what it will do and
# waits for Enter. To run it again does no harm: what is there already stays. The project may have other things in
# it: they are not touched. delete.sh takes all of it away again.
set -euo pipefail

PROJECT=${1:?the project id, for example: bash bootstrap.sh krm-demo-519005}
LOCATION=us-east4                        # Northern Virginia, next to AWS us-east-1
DATABASE=aurora-benchmark                # the Firestore database
COLLECTION=orders
SPANNER_PREFIX=aurora-benchmark-         # the Spanner instances of the runs: this and the id of the run
REPOSITORY=krm-demo/ai-benchmarks
REPOSITORY_ID=1486129776                 # the number stays when a repository is renamed, and nobody else can take it
ACCOUNT=ai-benchmarks-run
POOL=ai-benchmarks-github
PROVIDER=ai-benchmarks

export CLOUDSDK_CORE_PROJECT=$PROJECT CLOUDSDK_CORE_DISABLE_PROMPTS=1
NUMBER=$(gcloud projects describe "$PROJECT" --format='value(projectNumber)') ||
  { echo "STOP: there is no project $PROJECT, or this account may not see it." >&2; exit 1; }
if [ "$(gcloud billing projects describe "$PROJECT" --format='value(billingEnabled)' 2>/dev/null)" = False ]; then
  echo "STOP: $PROJECT has no billing account yet. Console → Billing → Link a billing account, then again." >&2; exit 1
fi
RUNNER=$ACCOUNT@$PROJECT.iam.gserviceaccount.com

cat <<END

This prepares the project $PROJECT ($NUMBER) for the benchmark of $REPOSITORY. What else is in the project stays as it is.
  1. switches on the APIs: Firestore, Spanner, IAM, STS, Resource Manager
  2. makes one empty Firestore database, $DATABASE (Enterprise edition, $LOCATION), and its four indexes
  3. makes one service account without a key, $ACCOUNT, that may:
       - read and write documents in the Firestore database $DATABASE, in no other; not create or delete a database
       - create Spanner instances in this project, and see the list of them
       - use and delete the Spanner instances named $SPANNER_PREFIX…, no others
  4. lets GitHub Actions of $REPOSITORY, branch main only, become that account: the identity pool $POOL
It costs nothing now: an empty Firestore database is free, and it makes no Spanner instance.
A run of the benchmark costs money: about \$0.07-0.15 for Firestore, and \$0.09 an hour (one hour at least) for the
smallest Spanner instance, which the run creates and deletes. Google cannot limit by a right how big an instance is.

END
read -r -p "Enter goes on, Ctrl+C stops: " _

have() { "$@" >/dev/null 2>&1; }         # gcloud … describe: is it there already?
step() { echo; echo "== $*"; }
quietly() {                              # a new account is known everywhere only after a while: again, up to a minute
  local out
  for _ in 1 2 3 4 5 6; do
    if out=$("$@" 2>&1 >/dev/null); then return 0; fi
    sleep "${RETRY_SECONDS:-10}"
  done
  echo "$out" >&2; return 1
}

step "1/4 the APIs (a minute or two)"
gcloud services enable firestore.googleapis.com spanner.googleapis.com iam.googleapis.com \
  iamcredentials.googleapis.com sts.googleapis.com cloudresourcemanager.googleapis.com

step "2/4 the Firestore database and its indexes"
if have gcloud firestore databases describe --database="$DATABASE"; then
  is=$(gcloud firestore databases describe --database="$DATABASE" --format='value(databaseEdition,locationId)' | tr '\t' ' ')
  [ "$is" = "ENTERPRISE $LOCATION" ] ||
    { echo "STOP: the database $DATABASE is there, but it is \"$is\" and not \"ENTERPRISE $LOCATION\"." >&2; exit 1; }
  echo "   $DATABASE is there already"
else
  gcloud firestore databases create --database="$DATABASE" --location="$LOCATION" --edition=enterprise \
    --enable-mongodb-compatible-data-access --format=none ||
    { echo "STOP: no database. If it was deleted a moment ago, its name is free again after 5 minutes." >&2; exit 1; }
  echo "   $DATABASE is made"
fi

indexes() {   # one line for each index of the collection: its fields in their order, then its state
  gcloud firestore indexes composite list --database="$DATABASE" --format=json |
    jq -r --arg c "/collectionGroups/$COLLECTION/" '.[] | select(.name | contains($c))
      | ([.fields[].fieldPath | select(. != "__name__")] | if length > 1 and .[-1] == "_id" then .[:-1] else . end | join(" "))
        + " " + .state'
}
THERE=$(indexes)
index() {     # the fields of one index
  local field config=()
  if grep -q "^$* [A-Z_]*$" <<< "$THERE"; then echo "   index on $*: there already"; return; fi
  for field in "$@"; do config+=(--field-config="field-path=$field,order=ascending"); done
  gcloud firestore indexes composite create --database="$DATABASE" --collection-group="$COLLECTION" --async \
    --query-scope=collection-group --density=dense --api-scope=mongodb-compatible-api "${config[@]}" --format=none
  echo "   index on $*: asked for"
}
# the same ones as MongoTarget.INDEXES (FirestoreModeTest compares them)
index payload.userId payload.orderType
index payload.orderStatus
index payload.accountInfo.accountId
index payload.shippingInfo.addressId
echo "   they are built at the end, while the rest goes on"

step "3/4 the service account and its rights"
have gcloud iam service-accounts describe "$RUNNER" ||
  gcloud iam service-accounts create "$ACCOUNT" --display-name="GitHub Actions of $REPOSITORY"
role() {   # id title permissions: made, or brought up to date
  local verb=create
  if [ "$(gcloud iam roles describe "$1" --project="$PROJECT" --format='value(deleted)' 2>/dev/null)" = True ]; then
    gcloud iam roles undelete "$1" --project="$PROJECT" --format=none
  fi
  if have gcloud iam roles describe "$1" --project="$PROJECT"; then verb=update; fi
  gcloud iam roles "$verb" "$1" --project="$PROJECT" --title="$2" --permissions="$3" --format=none
}
role aiBenchmarksSpannerCreate "Create the Spanner instance of a benchmark run" \
  spanner.instances.create,spanner.instances.list,spanner.instanceConfigs.get,spanner.instanceConfigs.list
role aiBenchmarksSpannerRun "Use and delete the Spanner instance of a benchmark run" "$(printf '%s,' \
  spanner.instances.{get,delete} spanner.instanceOperations.get spanner.databaseOperations.get \
  spanner.databases.{create,get,getDdl,select,read,write,beginReadOnlyTransaction} \
  spanner.sessions.{create,get,delete})spanner.databases.beginOrRollbackReadWriteTransaction"
grant() {  # role, condition, what it is about
  quietly gcloud projects add-iam-policy-binding "$PROJECT" --member="serviceAccount:$RUNNER" --role="$1" --condition="$2"
  echo "   $ACCOUNT: ${1##*/}, $3"
}
grant roles/datastore.user \
  "expression=resource.name == 'projects/$PROJECT/databases/$DATABASE' || resource.name.startsWith('projects/$PROJECT/databases/$DATABASE/'),title=only $DATABASE" \
  "the database $DATABASE only"
grant "projects/$PROJECT/roles/aiBenchmarksSpannerCreate" None "the project"
grant "projects/$PROJECT/roles/aiBenchmarksSpannerRun" \
  "expression=resource.name.startsWith('projects/$PROJECT/instances/$SPANNER_PREFIX'),title=only $SPANNER_PREFIX" \
  "the instances $SPANNER_PREFIX… only"

step "4/4 who may become it, without a key"
# a deleted pool keeps its name for 30 days: then it is brought back instead of made
state() { gcloud iam workload-identity-pools "$@" --location=global --format='value(state)' 2>/dev/null || true; }
case "$(state describe "$POOL")" in
  ACTIVE) ;;
  DELETED) gcloud iam workload-identity-pools undelete "$POOL" --location=global ;;
  *) gcloud iam workload-identity-pools create "$POOL" --location=global --display-name="GitHub Actions, benchmarks" ;;
esac
TRUST=(--location=global --workload-identity-pool="$POOL"
  --issuer-uri=https://token.actions.githubusercontent.com
  "--attribute-mapping=google.subject=assertion.sub,attribute.repository_id=assertion.repository_id"
  --attribute-condition="assertion.repository_id == '$REPOSITORY_ID' && assertion.ref == 'refs/heads/main'")
case "$(state providers describe "$PROVIDER" --workload-identity-pool="$POOL")" in
  ACTIVE) ;;
  DELETED) gcloud iam workload-identity-pools providers undelete "$PROVIDER" --location=global --workload-identity-pool="$POOL" ;;
  *) quietly gcloud iam workload-identity-pools providers create-oidc "$PROVIDER" "${TRUST[@]}" ;;
esac
quietly gcloud iam service-accounts add-iam-policy-binding "$RUNNER" --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/projects/$NUMBER/locations/global/workloadIdentityPools/$POOL/attribute.repository_id/$REPOSITORY_ID"
echo "   the branch main of $REPOSITORY may become $ACCOUNT"

echo
echo "== the indexes: Google builds them, a few minutes even in an empty database"
for _ in $(seq 1 80); do
  READY=$(indexes | grep -c ' READY$' || true)
  [ "$READY" -ge 4 ] && break
  printf '\r   %s of 4 ready ' "$READY"
  sleep "${RETRY_SECONDS:-15}"
done
echo
[ "$READY" -ge 4 ] || { echo "STOP: only $READY of 4 indexes are ready after 20 minutes. Run the script again a little later." >&2; exit 1; }

cat <<END
=============================== READY ===============================
GCP_PROJECT_NUMBER  $NUMBER
GCP_PROJECT_ID      $PROJECT
=====================================================================
Neither is a secret. They become variables of the repository
$REPOSITORY; from then on its workflow takes Firestore
and Spanner along.
END
