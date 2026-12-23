# Interview guide

Use this to understand the project well enough to explain it without notes. Read the walkthrough with the code open, then try answering the questions aloud before reading the answers.

**Be accurate about its status.** Local mode has been run end to end. The AWS code has been tested with mocks and emulated services, and until you deploy it, it has not run in a real AWS account. "I designed and tested it against emulators, and have not run it in production" is a respectable answer. Claiming more is easy to expose with one follow-up question. Update this paragraph once you have deployed it.

**About the resume claims.** "About five seconds per document" and "90% less manual entry" are not supported by anything measured here. Local processing takes milliseconds because it does no OCR, and AWS mode has not been timed. To support the first claim, deploy the stack, process at least 30 documents and report the median and the 95th percentile. To support the second, time a person entering ten invoices by hand, then reviewing the same ten in CloudArc. Until then, leave the numbers out.

## The project in one minute

> CloudArc turns PDF invoices into structured data. The browser uploads a PDF straight to S3. That raises an event, which starts a Step Functions workflow. The workflow starts an asynchronous Textract job and then pauses, with no compute running, until Textract reports back. Java Lambdas turn the result into typed fields, cross-check them and save them to DynamoDB. A person reviews the fields beside the PDF, corrects them and exports. The parts I would highlight are that every step is safe to run twice, and that the same core code runs locally without AWS because storage, records and workflow sit behind interfaces.

## Why these choices

**Serverless.** Documents arrive in bursts with long quiet periods. Lambda, Step Functions, DynamoDB on demand and Textract charge by use, so idle time costs almost nothing and bursts need no capacity planning. The price is cold starts, service limits and harder local testing.

**Lambda.** Each step is short, stateless and triggered by an event. The long part, OCR, happens in Textract. If documents needed 20 minutes of our own processing, Lambda's 15-minute limit would rule it out and I would use Fargate.

**Step Functions.** The workflow has several steps with different retry rules, a long wait and a failure path. Written as chained Lambdas, that logic would be spread over several functions. Here it is one readable definition with a visual history per document.

**DynamoDB.** Nearly all reads are "get this document" or "list the newest". Those are key lookups, with no joins. Conditional writes give the optimistic locking the workflow depends on. The weak spots are search and ad-hoc reports, where PostgreSQL would be better.

**Textract.** It has a model for invoices and receipts that returns named fields such as `VENDOR_NAME` and `TOTAL`, with confidence scores. Plain OCR would leave us to find the fields.

## How the important parts work

**Textract.** You start a job by pointing at a file in S3 and get a job ID back. When it finishes, Textract publishes to an SNS topic. You then read results in pages. CloudArc uses three APIs: expense analysis for invoices and receipts, document analysis with forms for financial documents, and text detection for the rest. All are the asynchronous versions, because the synchronous ones accept a single page.

**Waiting without compute.** Step Functions gives the start step a *task token*. We save it, start the job and exit. When SNS delivers the completion message, the callback Lambda sends the token back, and the workflow continues.

**Idempotency.** Doing something twice has the same effect as doing it once. We need it because AWS delivers events at least once. See questions 6 to 9.

**Failure.** Temporary errors are retried with exponential backoff and jitter. Permanent ones fail at once with a readable reason. Anything left goes to `RecordFailure`, so a document always reaches `COMPLETED` or `FAILED`.

**Scaling.** Lambda, S3, API Gateway and DynamoDB scale by themselves. The first real ceiling is Textract's quota for starting jobs. Throttled starts are retried with backoff, so a burst becomes a longer wait. Failures start only when it lasts longer than the retries do.

**Cost.** Textract dominates, at roughly one cent per invoice page (see [DEPLOYMENT.md](DEPLOYMENT.md)). The choice of API per document type is therefore the main cost decision.

**Alternatives.** A container with a queue and Tesseract would avoid per-page fees and vendor lock-in, and would need servers, tuning and much more extraction work. A language model could read unusual layouts better, and would need checks against invented values. SQS between S3 and Lambda is a simpler buffer than Step Functions, and suits a pipeline with one step.

## Code walkthrough

Paths are under `backend/`, in `src/main/java/com/cloudarc/`.

1. **`core/model/DocumentStatus`**. The whole lifecycle in one `switch`. `canTransitionTo` is the only place that says what may follow what.
2. **`core/model/DocumentRecord`**. Immutable. `with(d -> ...)` returns a changed copy, so a half-applied change can never be saved. `moveTo` refuses illegal moves and adds to the timeline.
3. **`core/port/`**. The four interfaces that separate the rules from AWS.
4. **`core/service/DocumentService.createUpload`**. Validates, creates the record and returns a signed link. The storage key comes from a random ID and never from the user's file name.
5. **`core/service/IngestService.onObjectCreated`**. Runs when the file lands. Look at what happens for `QUEUED`: it launches again on purpose, which question 8 explains.
6. **`core/service/ProcessingService`**. One method per stage. `advance` returns early if the stage already ran, and `current` rejects work from an old attempt.
7. **`local/LocalWorkflow.run`**. The stages in order, in one readable method. Learn this first; the state machine is the same thing spread over time.
8. **`local/PdfBoxExtractor`**. Reads text and writes a tab wherever there is a wide gap, so table columns survive.
9. **`core/parse/InvoiceParser`**. `labelled` finds a label, then looks in the same cell, to the right and below, with a lower score each time.
10. **`infrastructure/statemachine.asl.json`** beside **`aws/WorkflowStages`**. Each state calls one method. `start` contains the task token logic.
11. **`aws/TextractCallbackHandler`**. Turns an SNS message into a resumed workflow.
12. **`aws/TextractMapper`**. Converts Textract's response to our model. It is all pure functions, so `TextractTest` needs no AWS.
13. **`aws/DynamoDocumentRepository`**. `put` holds the conditional write, and `listNewest` the index query and paging.
14. **`core/api/ApiRouter`**. All REST routes, used by both modes. `aws/ApiHandler` and `local/LocalServer` are thin adapters around it.
15. **`frontend/src/pages/DocumentDetails.tsx`**. Polls until the document is finished, then lets you edit. It sends only changed fields, with the version it loaded.

## Questions and answers

### Architecture

**1. Walk me through what happens after I drop a PDF on the page.**
The browser checks the file, then asks the API for an upload link. The API creates a `PENDING_UPLOAD` record and returns a presigned S3 URL. The browser sends the file to S3, S3 raises an event through EventBridge, and the ingest Lambda checks the first bytes and starts an execution. The browser polls the status endpoint until it is `COMPLETED` or `FAILED`.

**2. Why not upload through the API?**
API Gateway and Lambda limit request size, to 10 MB and 6 MB, and I would pay for a function to relay bytes. With a presigned URL the API only authorizes the transfer.

**3. Why Step Functions and not one Lambda that waits for Textract?**
That Lambda would be billed for the whole wait and could hit the 15-minute limit. If it crashed, the state would be lost. The workflow keeps its state outside the code and costs nothing while it waits.

**4. Why EventBridge between S3 and Lambda?**
Direct S3 notifications would work too. EventBridge filters on bucket and prefix in the rule, lets me add other consumers later without touching the bucket, and avoids a circular dependency in CloudFormation between the bucket and the function's permission.

**5. How do you run the same code locally and in AWS?**
Four interfaces cover records, files, signed URLs and workflow launch. `LocalApp` and `AwsApp` each construct a set of implementations and pass them to the same services. No business class knows which mode it is in.

### Reliability

**6. S3 sends the same event twice. What happens?**
The first delivery moves the record from `PENDING_UPLOAD` to `QUEUED` and starts an execution. The second sees that the status has moved on. If both arrive together, both try a write conditional on the same version, one fails, and that one stops.

**7. What if two Lambdas both reach `StartExecution`?**
The execution name is the document ID plus the attempt number. Step Functions refuses a different or finished execution with the same name and returns the running one for an identical request. Either way there is one execution.

**8. Why does `IngestService` launch again when the status is already `QUEUED`?**
The status write and the launch are two separate actions, so a crash between them would leave a document queued forever. The redelivered event finishes the job. That is safe because of question 7.

**9. How do you avoid paying for Textract twice?**
Each start call includes a client request token derived from the task token. If the same Lambda invocation is repeated, Textract returns the existing job. If the *step* is retried, it has a new task token and gets a new job on purpose, because the old job's message may already have been sent to the old token.

**10. The Textract message never arrives. Then what?**
The waiting state has a 30-minute timeout. It fails with `States.Timeout`, `RecordFailure` stores a readable reason, and the user can retry.

**11. Why save the task token before starting the job?**
A short document could finish before a later save completed. The callback would find no token, and the workflow would wait until it timed out.

**12. What if a user retries, and then the first attempt's result arrives?**
Every stage carries its attempt number. `ProcessingService.current` compares it with the record and throws `StaleWorkException`. The state machine catches that and ends quietly.

**13. How do you decide what to retry?**
By whether repeating could help. Throttling and server errors become `RetryableProcessingException`. A password-protected PDF becomes `ProcessingException` and fails at once. The state machine names those classes in its `Retry` and `Catch` rules, and a test checks that the names still match.

**14. Why add jitter to backoff?**
Clients that were throttled together would otherwise all return together and be throttled again. Random delays spread them out.

**15. Two people edit the same document. What happens?**
Each edit sends the version it was based on. The second one no longer matches and gets a 409 asking the user to reload. That is optimistic locking. It suits this case because conflicts are rare and nobody holds a lock.

### Data

**16. Explain your DynamoDB keys.**
The table key is the document ID, for direct reads. `byCreated` has a constant partition key and the creation time as sort key, which gives "newest first". `byStatus` does the same per status.

**17. Isn't a constant partition key a hot partition?**
Yes, in principle. One index partition takes about 1,000 writes per second, which is far beyond one team's needs. With user accounts the key would be the account ID. If a single account ever outgrew it, I would split the key into shards and merge the results.

**18. How does search work, and when does it stop working?**
The API reads the newest 2,000 summaries through the index, then filters and sorts in memory. That is quick and cheap at this size, and the response says when it was cut off. Past that I would stream changes to OpenSearch.

**19. Why is the text in S3?**
DynamoDB items are limited to 400 KB, and reads are charged by item size. Keeping text elsewhere makes every status check cheap.

**20. Why store dates and amounts as strings in the fields?**
They are normalized strings: ISO dates and plain decimals. A `double` cannot represent 0.10 exactly, so arithmetic uses `BigDecimal`, and strings keep the exact digits through JSON.

### Java

**21. Why immutable records with a `with` method?**
A document passes through several stages and threads. Immutability means nobody sees a half-finished change, and the version in hand is always the version that was read.

**22. Why no Spring?**
Lambda start-up time matters, and there are about a dozen objects to wire. Constructor injection in one class is easy to read and fast to start. In a larger service with many integrations, I would reconsider.

**23. How would you reduce cold starts?**
Already done: a small HTTP client, clients created once per instance, no framework, and limited JIT compilation. Next would be SnapStart, which restores a snapshot of an initialized function. I would measure before adding provisioned concurrency, because it costs money while idle.

**24. How is it tested without AWS?**
In layers. Core services use in-memory fakes that keep the real version rules. AWS classes are tested with Mockito mocks of the SDK interfaces. Local mode is tested over real HTTP with real PDFs. What those tests cannot prove is IAM permissions and Textract's behaviour, which need a real deployment.

**25. Did testing find real bugs?**
Three good examples. The parser read `INV-1234` as an amount, because "INV" looks like a currency code, so I now list the valid codes. The upload endpoint replied before recording the upload, which let a link be used twice. The progress bar showed failures one stage too late.

### Security

**26. How is the API protected?**
A Lambda authorizer compares a shared token with one in Secrets Manager, in constant time. Requests are throttled and CORS allows one origin. The token does not identify users, so the next step is Cognito with an owner ID on every record.

**27. How do you handle a malicious upload?**
Type and size are part of the signed link, and the first bytes are checked after upload. Storage keys never include the user's file name. The page draws PDFs with pdf.js on a canvas. In local mode, parser crashes, including stack overflows, fail that document only. There is no malware scan, and I would add one before accepting files from the public.

**28. What does least privilege mean here?**
Each function has its own role. The callback function, for example, can read the table and resume workflows, and cannot read a single PDF.

**29. What is CSV injection?**
A cell starting with `=` can run as a formula when the file is opened in a spreadsheet. A vendor name comes from an untrusted document, so `Exporter.cell` prefixes such text with an apostrophe and leaves real numbers alone.

### Judgement

**30. How accurate is the extraction?**
All 90 fields are right on my ten synthetic invoices and receipts. I wrote both the parser and the samples, so that shows the layouts I planned for work, and little about other invoices. A real figure needs an independent, labelled test set.

**31. Why not correct a total that doesn't add up?**
I don't know which number is wrong, and discounts or tips are legitimate reasons. The person has the PDF beside the fields and can decide.

**32. The local confidence says 95%. What does that mean?**
It is a fixed score for the rule that matched. A value next to its label scores higher than one below it. It is not a probability, so the interface calls it a rule score. In AWS mode the number is Textract's own confidence.

**33. What would you change first for production?**
User accounts and per-user data. Then a real deployment with load tests, malware scanning, and accuracy measured on real documents with permission.

**34. What was the hardest part?**
Answer this one yourself, honestly. Good candidates to study are the task token ordering (question 11), the gap between the write and the launch (question 8), and keeping table columns intact when reading PDFs.

## How this was built

If you are asked about tools, be open that you built this with an AI assistant. What an interviewer wants to know is whether you understand it, can defend its decisions and can change it. Good practice: add a field such as "purchase order number" from parser to screen, deploy the stack yourself, and fix whatever the first deployment reveals.
