# Architecture

## Shape of the code

`backend/core` holds everything that is true in both modes: the document model, status rules, services, invoice parser and REST router. It depends on four interfaces, and each mode supplies its own classes.

| Interface | Local mode | AWS mode |
|---|---|---|
| `DocumentRepository` | `FileDocumentRepository` | `DynamoDocumentRepository` |
| `ObjectStore` | `FileObjectStore` | `S3ObjectStore` |
| `TransferUrls` | `SignedLocalUrls` | `S3TransferUrls` |
| `WorkflowLauncher` | `LocalWorkflow` | `StepFunctionsLauncher` |

Dependencies are passed through constructors. `LocalApp` and `AwsApp` are the only places that choose implementations, so there is no framework and no mode flag inside the business code. The mode is decided by which program runs: the local jar or the Lambda handlers.

## Processing in AWS

```mermaid
sequenceDiagram
  participant B as Browser
  participant A as API Lambda
  participant S as S3
  participant I as Ingest Lambda
  participant F as Step Functions
  participant W as Workflow Lambda
  participant T as Textract
  participant C as Callback Lambda
  B->>A: POST /documents/upload
  A-->>B: record and presigned URL
  B->>S: PUT the PDF
  S->>I: Object Created
  I->>F: StartExecution(name = id-attempt)
  F->>W: BEGIN
  F->>W: START, with a task token
  W->>T: Start job, JobTag = id.attempt
  Note over F: Waits. No Lambda is running.
  T->>C: Job finished, through SNS
  C->>F: SendTaskSuccess(jobId)
  F->>W: COLLECT, reads every result page
  F->>W: FINISH, validates and saves
  B->>A: GET /status, polling
```

## Design decisions

**Files bypass the API.** The browser uploads to S3 with a presigned URL. Lambda accepts at most 6 MB per request, and paying a function to relay bytes adds nothing.

**Waiting costs nothing.** Textract jobs take seconds to minutes. A function that polls would be billed for the whole wait, so the workflow pauses on a task token and Textract's SNS message resumes it. The token is saved *before* the job starts. In the other order, a fast job could finish before its token existed.

**A lost message cannot strand a document.** The waiting step times out after 30 minutes, and the document becomes `FAILED` and can be retried.

**Every step can run twice.** S3, EventBridge, SNS and Lambda all deliver at least once. Four mechanisms make repeats harmless:

1. Status changes follow fixed rules in `DocumentStatus`, and replaying a finished stage changes nothing.
2. Every write is conditional on the record's version, so one of two competing writers wins.
3. The execution name contains the document ID and attempt, so AWS refuses a second start.
4. Textract receives a request token derived from the task token, so a repeated call returns the existing job.

**Old work cannot overwrite new work.** Every stage carries an attempt number. After a retry, anything from the earlier attempt raises `StaleWorkException` and stops.

**Errors have two kinds.** `RetryableProcessingException` covers throttling and outages. The state machine retries it with exponential backoff and jitter. `ProcessingException` means the document is the problem, so it fails at once with a message for the user. `HandlersTest.stateMachineMatchesTheCode` checks that the class names written in the JSON definition still exist.

**Warnings, not corrections.** `ExtractionValidator` reports a total that does not add up and leaves the value as it was read. A wrong number that looks verified is worse than a flagged one.

**One extra status.** The requested lifecycle starts at `UPLOADED`. `PENDING_UPLOAD` comes before it because the record has to exist before the file does. Records that never receive a file expire after a day.

## Limits worth knowing

| Limit | Handling |
|---|---|
| DynamoDB item, 400 KB | Text is kept in S3, and line items are capped at 500 with a warning |
| Step Functions state data, 256 KB | Extraction results pass through S3, and only IDs travel between states |
| Textract result page | `TextractJobs.collect` follows `NextToken` to the end |
| DynamoDB query page, 1 MB | `listNewest` follows `LastEvaluatedKey` |
| Lambda response, 6 MB | The text endpoint returns at most 2 MB and says when it cut something |

## Monitoring

All functions, the state machine and API access logs write to one CloudWatch log group, kept for 14 days by default. Logs hold document IDs, stages and error codes, and never document contents. X-Ray tracing is on. Alarms cover repeated failed executions, API server errors and any message in the dead-letter queue.
