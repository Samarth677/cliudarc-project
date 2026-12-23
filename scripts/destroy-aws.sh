#!/usr/bin/env bash
# Deletes the stack and every document stored in it. This cannot be undone.
# Usage: scripts/destroy-aws.sh [stack-name]
set -euo pipefail
STACK="${1:-cloudarc}"
BUCKET=$(aws cloudformation describe-stacks --stack-name "$STACK" \
  --query "Stacks[0].Outputs[?OutputKey=='BucketName'].OutputValue" --output text)
echo "This permanently deletes stack '$STACK' and all files in bucket '$BUCKET'."
read -r -p "Type the stack name to continue: " reply
[ "$reply" = "$STACK" ] || { echo "Cancelled."; exit 1; }
aws s3 rm "s3://$BUCKET" --recursive
aws cloudformation delete-stack --stack-name "$STACK"
aws cloudformation wait stack-delete-complete --stack-name "$STACK"
echo "Deleted. Secrets Manager keeps the access token for its recovery period before removing it."
