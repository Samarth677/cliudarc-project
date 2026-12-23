#!/usr/bin/env bash
# Deploys the AWS stack. Creates billable resources, so it asks first.
# Usage: scripts/deploy-aws.sh [stack-name] [allowed-origin]
set -euo pipefail
cd "$(dirname "$0")/.."
STACK="${1:-cloudarc}"
ORIGIN="${2:-http://localhost:5173}"

echo "AWS account: $(aws sts get-caller-identity --query Account --output text)"
echo "Region:      $(aws configure get region || echo "${AWS_REGION:-not set}")"
echo "Stack:       $STACK"
read -r -p "This creates billable resources. Type the stack name to continue: " reply
[ "$reply" = "$STACK" ] || { echo "Cancelled."; exit 1; }

mvn -f backend/pom.xml -pl aws -am package
sam deploy --template-file infrastructure/template.yaml --stack-name "$STACK" --resolve-s3 \
  --capabilities CAPABILITY_IAM --parameter-overrides "AllowedOrigin=$ORIGIN"

SECRET=$(aws cloudformation describe-stacks --stack-name "$STACK" \
  --query "Stacks[0].Outputs[?OutputKey=='AccessTokenSecretArn'].OutputValue" --output text)
echo
echo "Read the access token with:"
echo "  aws secretsmanager get-secret-value --secret-id $SECRET --query SecretString --output text"
