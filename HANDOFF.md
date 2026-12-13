# Handoff: open one-time steps

- **Before the next run of `aurora-benchmark`: delete the cloud stack once.** The example domain of
  `aurora-dynamodb-s3` became neutral (an online-shop order: `AccountInfo`, `ShippingInfo`,
  `LimitsInfo`), which renamed the DynamoDB index (now `byAccount`), the JSON paths and the indexed
  columns. CloudFormation cannot swap a DynamoDB index in place, and the Aurora tables are created
  only when missing, so the old stack does not fit the new code. Run the workflow `aurora` with
  `command: down` and `confirm: down` (deletes the stack with its test data, ~10 minutes); the next
  `aurora-benchmark` creates everything again with `up`. AWS change: ask the owner first.
