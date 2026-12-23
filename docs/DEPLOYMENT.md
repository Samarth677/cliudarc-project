# Deploying to AWS

> This stack has passed template validation and emulator tests. It has not been deployed to a real account yet, so treat the first deployment as a test.

## Before you start

- An AWS account, and credentials set up for the AWS CLI (`aws sts get-caller-identity` should work)
- AWS SAM CLI, Java 17, Maven and Node.js 22
- A region that offers Amazon Textract, such as `us-east-1`
- An AWS Budgets alert, which is the simplest protection against a surprise bill

## Deploy

```bash
./scripts/deploy-aws.sh cloudarc http://localhost:5173
```

The script shows the account and region, asks for confirmation, builds the jar and runs `sam deploy`. The outputs include `ApiUrl`. The script also prints the command that reads the access token.

## Connect the web app

```bash
cd frontend
npm ci
VITE_API_BASE_URL=https://<api-id>.execute-api.<region>.amazonaws.com npm run dev
```

Open <http://localhost:5173/settings> and paste the access token. The stack does not host the web app. If you host it yourself, redeploy with that address as the second argument, because only one origin is allowed.

## Check it

1. Settings shows AWS mode with every service in use.
2. Upload `samples/scanned-invoice-no-text.pdf`. It fails in local mode, so success here proves that OCR is working.
3. If a document fails, open its execution in the Step Functions console and read the state that stopped.

## Costs

With no traffic, the fixed costs are small: one Secrets Manager secret, three CloudWatch alarms and stored data. Textract is the main cost of processing. At the time of writing (December 2026, US West), the [published prices](https://aws.amazon.com/textract/pricing/) for the first million pages per month were:

| Category | Textract feature | Per page | 1,000 pages |
|---|---|---|---|
| Invoice, receipt | Analyze Expense | $0.01 | $10.00 |
| Financial document | Analyze Document, forms | $0.05 | $50.00 |
| General PDF | Detect Document Text | $0.0015 | $1.50 |

Financial documents cost five times as much as invoices, so choose the category with care. Every retry runs Textract again.

## Remove everything

```bash
./scripts/destroy-aws.sh cloudarc
```

This deletes all documents and cannot be undone. SAM also keeps a small deployment bucket, in the stack named `aws-sam-cli-managed-default`, which you can delete if nothing else uses it.
