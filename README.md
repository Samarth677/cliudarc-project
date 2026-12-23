# CloudArc

CloudArc turns PDF invoices and receipts into structured data that people can check, correct and export. It is a serverless pipeline for AWS, and it also runs completely on a laptop with no AWS account.

![Document review: the PDF on the left, extracted fields with warnings on the right](docs/screenshots/document-details.png)

## The problem

Finance teams retype invoice details into other systems. It is slow, and typing mistakes are hard to spot later. CloudArc reads the document, fills in the fields and points out what a person should check: values it could not find, readings it is unsure of, and totals that do not add up. It never fills a gap with a guess.

## Features

- Drag-and-drop PDF upload with progress, sent straight to storage through expiring signed links
- Extraction of vendor, customer, invoice number, dates, subtotal, tax, total, currency and line items
- Review screen with the PDF beside the fields, a confidence score per field, and editing
- Cross-checks for totals, line items, dates and missing fields
- JSON and CSV export
- Searchable, sortable, filterable document list, and a dashboard computed from the stored records
- Safe retries: duplicate events, repeated clicks and late results never create duplicate work
- Light and dark themes, usable from phone to desktop

## Two operating modes

| | Local mode | AWS mode |
|---|---|---|
| Needs an AWS account | No | Yes |
| Reading PDFs | Apache PDFBox (embedded text only) | Amazon Textract (OCR, scans included) |
| Finding fields | Rule-based Java parser | Textract expense and form analysis |
| Workflow | In-process worker | AWS Step Functions |
| Records | JSON files | Amazon DynamoDB |
| Files | Local folder | Amazon S3 |
| Meaning of the confidence score | Fixed score per matching rule | Textract's OCR confidence |

Both modes share the same domain rules, REST router and web app. Only the classes behind four interfaces differ. **Textract does not run in local mode**, and a scan without a text layer is refused with an explanation.

## Run it locally

You need Java 17 or later, Maven 3.9 or later, and Node.js 22 or later.

```bash
./scripts/run-local.sh
```

Open <http://localhost:8080>, then choose **Load sample documents** to process the 13 synthetic PDFs in [`samples/`](samples).

For frontend work with hot reload, keep that running and start Vite in a second terminal, then open <http://localhost:5173>:

```bash
cd frontend && npm run dev
```

To start over, stop the server and delete the `data/` folder.

## Architecture

```mermaid
flowchart LR
  Web[React web app] -->|REST| API[API Gateway]
  API --> Auth[Authorizer Lambda]
  API --> Api[API Lambda]
  Api --> DDB[(DynamoDB)]
  Web -->|PDF, presigned URL| S3[(S3)]
  S3 -->|Object Created, EventBridge| Ingest[Ingest Lambda]
  Ingest -->|StartExecution| SFN[Step Functions]
  Ingest -.->|events that keep failing| DLQ[SQS dead-letter queue]
  SFN --> WF[Workflow Lambda]
  WF -->|start async job| TX[Textract]
  TX -->|job finished| SNS[SNS]
  SNS --> CB[Callback Lambda]
  CB -->|resume with task token| SFN
  WF --> DDB
  WF -->|text, results| S3
```

### What happens to a document

| Status | What is happening |
|---|---|
| `PENDING_UPLOAD` | The record exists and a five-minute upload link has been issued |
| `UPLOADED` | The file arrived and its first bytes confirm it is a PDF |
| `QUEUED` | A workflow execution was requested |
| `PROCESSING` | The workflow started, and the duration clock with it |
| `EXTRACTING` | Textract or PDFBox is reading the document. In AWS no Lambda runs during the wait |
| `VALIDATING` | Values are being checked against each other |
| `COMPLETED` | Results are saved and can be edited or exported |
| `FAILED` | The reason is recorded. Retry starts a new attempt |

[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) explains the design decisions, and the app has an interactive version on its Architecture page.

![Architecture page](docs/screenshots/architecture.png)

## Technology

**Backend:** Java 17, Maven, AWS SDK for Java v2, Apache PDFBox, Jackson, JUnit 5, Mockito
**AWS:** Lambda, Step Functions, Textract, S3, DynamoDB, API Gateway, EventBridge, SNS, SQS, Secrets Manager, CloudWatch, defined with AWS SAM
**Frontend:** React 19, TypeScript, Vite, Tailwind CSS, TanStack Query, Recharts, pdf.js

```
backend/core      Domain, rules, invoice parser, REST router. No AWS or file system code
backend/local     Local mode, sample generator, benchmark
backend/aws       Lambda handlers and AWS implementations
frontend          Web app
infrastructure    SAM template and Step Functions definition
samples           Synthetic PDFs and the correct answer for each
docs              Design, API, database, security, deployment and interview notes
```

## API

The full contract is in [docs/openapi.yaml](docs/openapi.yaml).

| Method and path | Purpose |
|---|---|
| `POST /api/documents/upload` | Create a record and get an upload link |
| `GET /api/documents` | Search, filter, sort and page |
| `GET /api/documents/{id}` | Full record |
| `GET /api/documents/{id}/status` | Status and timeline, for polling |
| `GET /api/documents/{id}/text` | Extracted text |
| `GET /api/documents/{id}/content-url` | Short-lived link to the PDF |
| `PATCH /api/documents/{id}` | Correct fields or line items |
| `POST /api/documents/{id}/retry` | Retry a failed document |
| `GET /api/documents/{id}/export?format=json\|csv` | Download the data |
| `DELETE /api/documents/{id}` | Delete the record and its files |
| `GET /api/dashboard/stats` | Dashboard figures |
| `GET /api/config`, `GET /api/health` | Mode, limits and health |

Errors always look like `{"error": {"code", "message", "field", "requestId"}}`.

## Database

DynamoDB holds one item per document, keyed by ID. Two global secondary indexes list documents newest first, overall and by status, so nothing scans the table. Every update is conditional on the version that was read. Extracted text lives in S3 because items are limited to 400 KB. Details are in [docs/DATABASE.md](docs/DATABASE.md).

## Configuration

Everything is optional in local mode. [`.env.example`](.env.example) lists all variables.

| Variable | Default | Meaning |
|---|---|---|
| `CLOUDARC_PORT` | `8080` | Local server port |
| `CLOUDARC_DATA_DIR` | `data` | Where local records and files are kept |
| `CLOUDARC_WEB_DIR` | `frontend/dist` | Built web app to serve |
| `CLOUDARC_SAMPLES_DIR` | `samples` | Synthetic documents |
| `CLOUDARC_ALLOWED_ORIGINS` | `http://localhost:5173` | Extra browser origins allowed to call the API |
| `VITE_API_BASE_URL` | empty | API address for the web app. Empty means the same server |

## Deploy to AWS

[docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) covers prerequisites, costs and cleanup. In short:

```bash
./scripts/deploy-aws.sh      # shows the account and asks before creating anything
VITE_API_BASE_URL=<ApiUrl output> npm --prefix frontend run dev
```

Then paste the access token on the Settings page. `./scripts/destroy-aws.sh` removes everything.

## Tests

```bash
./scripts/test-all.sh
```

| Suite | Tests | What it covers |
|---|---|---|
| `core` and `local` | 103 | Validation, parsing, lifecycle, duplicates, retries, storage, API, and full HTTP runs of every sample |
| `aws` | 17 | DynamoDB conversion and conditions, Textract mapping and paging, handlers, and the state machine against the code |
| `frontend` | 14 | Upload, validation, filters, deleting, editing and error recovery |

### Verification status

| Part | Status |
|---|---|
| Local mode, end to end in a browser | Verified |
| Core, local and frontend tests | Passing on JDK 17 and Node.js 22 |
| AWS handlers | Tests pass against stand-in SDK classes generated from AWS's service models. The upload, processing, edit and delete flow was also run against emulated S3, DynamoDB, Step Functions and Secrets Manager with canned Textract replies |
| Maven build of `core` and `local` | All 103 tests pass and the packaged app runs, using the slightly older library and plugin versions that Ubuntu ships. **The exact versions in `pom.xml` have not been downloaded and built yet**, because the development environment could not reach Maven Central |
| Maven build of `aws`, and the CI workflow | **Not run yet**, for the same reason. The first push to GitHub will run both |
| SAM template | Passes `cfn-lint` and `sam validate --lint` |
| Deployment to a real AWS account | **Not done.** Real Textract, IAM permissions and the live state machine are untested |

## Benchmark

Local mode, 20 runs per document on 2 CPUs, measured from creating the record to the final status:

| | Result |
|---|---|
| One-page documents, median | 4.7 to 11.0 ms |
| Three-page invoice with 72 line items, median | 19.6 ms |
| First document after starting the JVM | 615 ms |
| Fields correct on the ten invoices and receipts | 90 of 90 |

The samples and the parser were written together, so 90 of 90 shows that known layouts work. **It does not predict accuracy on real invoices.** AWS mode has not been benchmarked, and no reduction in manual work has been measured. All results are in [docs/benchmark](docs/benchmark/benchmark.md), and `./scripts/benchmark.sh` repeats them.

## Security

Private encrypted bucket, five-minute signed links, one IAM role per function, a single allowed CORS origin, content checks after upload, CSV formula protection and no secrets in the code. The AWS API requires a shared access token, and local mode listens on this computer only. **There are no user accounts**, so everyone with the token sees every document. See [docs/SECURITY.md](docs/SECURITY.md).

## Known limitations

- Local mode cannot read scans, and its parser expects English labels.
- No user accounts or per-user data separation.
- Search and sorting cover the newest 2,000 documents.
- Dashboard figures are computed on each request, which suits thousands of documents and not millions.
- AWS mode waits for Textract before it knows the page count, so a long PDF is billed in full.

## Possible next steps

- Cognito sign-in with documents separated by user
- DynamoDB Streams to keep running totals, and OpenSearch for full-text search
- Lambda SnapStart to shorten cold starts
- A larger, independent test set to measure real accuracy
- Highlighting on the PDF where each value was found

## More documentation

[Architecture](docs/ARCHITECTURE.md), [API](docs/openapi.yaml), [Database](docs/DATABASE.md), [Security](docs/SECURITY.md), [Deployment](docs/DEPLOYMENT.md), [Interview guide](docs/INTERVIEW_GUIDE.md)

## License

[MIT](LICENSE). All sample companies, people and documents are fictional.
