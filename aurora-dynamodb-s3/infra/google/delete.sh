#!/usr/bin/env bash
# Takes away everything that bootstrap.sh made, and any Spanner instance that a run left behind. By the owner, in the
# Cloud Shell of the project:
#
#   bash delete.sh <project id>
#
# Shows what it will delete and waits for the word "delete". Other things in the project stay. The databases hold only
# test orders. bootstrap.sh makes it all again (the name of the Firestore database is free after 5 minutes).
set -euo pipefail

PROJECT=${1:?the project id, for example: bash delete.sh krm-demo-519005}
DATABASE=aurora-benchmark
SPANNER_PREFIX=aurora-benchmark-
ACCOUNT=ai-benchmarks-run
POOL=ai-benchmarks-github

export CLOUDSDK_CORE_PROJECT=$PROJECT CLOUDSDK_CORE_DISABLE_PROMPTS=1
gcloud projects describe "$PROJECT" --format=none ||
  { echo "STOP: there is no project $PROJECT, or this account may not see it." >&2; exit 1; }
RUNNER=$ACCOUNT@$PROJECT.iam.gserviceaccount.com
INSTANCES=$(gcloud spanner instances list --format='value(name.basename())' | grep "^$SPANNER_PREFIX" || true)

cat <<END

This deletes from the project $PROJECT, for good:
  - the Firestore database $DATABASE with its data and indexes
  - Spanner instances left behind by a run: ${INSTANCES:-none}
  - the service account $ACCOUNT, its rights and its two roles
  - the identity pool $POOL: GitHub cannot sign in any more
Everything else in the project stays.

END
read -r -p 'Type "delete" to go on: ' word
[ "$word" = delete ] || { echo "nothing was deleted"; exit 1; }

have() { "$@" >/dev/null 2>&1; }
gone() { echo "   deleted: $*"; }

for i in $INSTANCES; do gcloud spanner instances delete "$i"; gone "Spanner $i"; done
if have gcloud firestore databases describe --database="$DATABASE"; then
  gcloud firestore databases delete --database="$DATABASE" --format=none; gone "Firestore $DATABASE"
fi
ROLES=(roles/datastore.user "projects/$PROJECT/roles/aiBenchmarksSpannerCreate" "projects/$PROJECT/roles/aiBenchmarksSpannerRun")
for r in "${ROLES[@]}"; do      # a right that is not there is fine
  if have gcloud projects remove-iam-policy-binding "$PROJECT" --member="serviceAccount:$RUNNER" --role="$r" --all; then gone "the right ${r##*/}"; fi
done
for r in aiBenchmarksSpannerCreate aiBenchmarksSpannerRun; do
  if have gcloud iam roles delete "$r" --project="$PROJECT"; then gone "the role $r"; fi
done
if have gcloud iam service-accounts describe "$RUNNER"; then
  gcloud iam service-accounts delete "$RUNNER"; gone "the account $ACCOUNT"
fi
if [ "$(gcloud iam workload-identity-pools describe "$POOL" --location=global --format='value(state)' 2>/dev/null)" = ACTIVE ]; then
  gcloud iam workload-identity-pools delete "$POOL" --location=global; gone "the pool $POOL"
fi

cat <<END

Done. The APIs stay switched on; they cost nothing. The last step is in GitHub, so that the workflow leaves Google out:
  gh variable delete GCP_PROJECT_ID --repo krm-demo/ai-benchmarks
END
