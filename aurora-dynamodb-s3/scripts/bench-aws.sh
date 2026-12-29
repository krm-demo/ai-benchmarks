#!/usr/bin/env bash
# The benchmark from this machine against the cloud databases of the stack aurora-benchmark,
# as the workflow aurora-benchmark does it from a GitHub runner:
#
#   1. starts a cluster that someone stopped (a paused one wakes up by itself on the first
#      connection, about 15 s; it pauses itself again 15 idle minutes after the run);
#   2. opens ports 5432 (Postgres) and 3306 (MySQL) for this machine's public IP only;
#   3. reads the passwords from Secrets Manager and runs CrudBenchmarkTest (the local targets too);
#   4. closes the ports again, also after a failure or Ctrl+C.
#
# Needs: AWS credentials of the account 560574854768 (aws sts get-caller-identity), Java 21,
# Maven; the stack must exist (the workflow aurora-benchmark or aurora → up creates it).
# Not free: about what the AWS part of a run of the workflow with the same number of orders costs.
#
#   scripts/bench-aws.sh                    # 1 000 orders, the local and the AWS targets
#   ORDERS=10000 scripts/bench-aws.sh
#   scripts/bench-aws.sh -Dtest='CrudBenchmarkTest#s3Express'      # one target (Maven arguments pass through)
#   SKIP=mysql,s3 scripts/bench-aws.sh      # leave cloud targets out: pg, mysql, dynamodb, s3, s3x
#
# The report: target/benchmark/summary.md. The numbers include the way from this machine to
# us-east-1: compare every cloud line with the ping of the same run.
set -euo pipefail
cd "$(dirname "$0")/.."

ACCOUNT=560574854768
STACK=${STACK:-aurora-benchmark}
export AWS_REGION=${AWS_REGION:-us-east-1}
ORDERS=${ORDERS:-1000}
SKIP=",${SKIP:-},"

if [ "$(aws sts get-caller-identity --query Account --output text)" != "$ACCOUNT" ]; then
  echo "not the account $ACCOUNT of the benchmarks: stop" >&2; exit 1
fi
out() { aws cloudformation describe-stacks --stack-name "$STACK" \
          --query "Stacks[0].Outputs[?OutputKey=='$1'].OutputValue" --output text; }

# 1. stopped clusters are started (paused ones are not "stopped": they wake up on connect)
for c in "$(out ClusterId)" "$(out MySqlClusterId)"; do
  s=$(aws rds describe-db-clusters --db-cluster-identifier "$c" --query 'DBClusters[0].Status' --output text)
  echo "$c: $s"
  if [ "$s" = stopped ]; then
    aws rds start-db-cluster --db-cluster-identifier "$c" > /dev/null
    echo "  starting $c (a few minutes)…"
    aws rds wait db-cluster-available --db-cluster-identifier "$c"
  fi
done

# 2. the ports, for this machine only; closed again whatever happens
IP=$(curl -fsS https://checkip.amazonaws.com | tr -d '[:space:]')
SG=$(out SecurityGroupId); PORTS="$(out Port) $(out MySqlPort)"
close() {
  for p in $PORTS; do
    aws ec2 revoke-security-group-ingress --group-id "$SG" --protocol tcp --port "$p" --cidr "$IP/32" \
      > /dev/null 2>&1 && echo "port $p closed for $IP" || true
  done
}
trap close EXIT
for p in $PORTS; do
  aws ec2 authorize-security-group-ingress --group-id "$SG" --protocol tcp --port "$p" --cidr "$IP/32" \
    > /dev/null 2>&1 && echo "port $p open for $IP" || echo "(port $p was already open for $IP)"
done

# 3. the environment of CrudBenchmarkTest; an empty variable leaves that target out
creds() { aws secretsmanager get-secret-value --secret-id "$1" --query SecretString --output text; }
on() { case "$SKIP" in *",$1,"*) return 1 ;; *) return 0 ;; esac; }
export BENCH_PG_URL= BENCH_MYSQL_URL= BENCH_DDB_TABLE= BENCH_S3_BUCKET= BENCH_S3X_BUCKET=
if on pg; then
  C=$(creds "$(out SecretArn)")
  export BENCH_PG_URL="jdbc:postgresql://$(out Endpoint):$(out Port)/benchdb?sslmode=require&connectTimeout=30"
  export BENCH_PG_USER=$(jq -r .username <<< "$C") BENCH_PG_PASSWORD=$(jq -r .password <<< "$C")
fi
if on mysql; then
  C=$(creds "$(out MySqlSecretArn)")
  export BENCH_MYSQL_URL="jdbc:mysql://$(out MySqlEndpoint):$(out MySqlPort)/benchdb?sslMode=REQUIRED&connectTimeout=30000"
  export BENCH_MYSQL_USER=$(jq -r .username <<< "$C") BENCH_MYSQL_PASSWORD=$(jq -r .password <<< "$C")
fi
on dynamodb && export BENCH_DDB_TABLE=$(out TableName)
on s3 && export BENCH_S3_BUCKET=$(out BucketName)
on s3x && export BENCH_S3X_BUCKET=$(out ExpressBucketName)

mvn -B test -Dbench.orders="$ORDERS" "$@"
echo "report: $(pwd)/target/benchmark/summary.md"
