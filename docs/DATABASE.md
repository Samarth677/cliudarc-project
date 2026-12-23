# Database design

One DynamoDB table with on-demand billing, encryption, point-in-time recovery and expiry through `expiresAt`.

## Keys

| | Partition key | Sort key |
|---|---|---|
| Table | `id` | none |
| Index `byCreated` | `listKey` (always `DOCUMENT`) | `createdMs` |
| Index `byStatus` | `status` | `createdMs` |

## Access patterns

| Need | Operation |
|---|---|
| Open a document or poll its status | `GetItem` by `id`, strongly consistent |
| List or count recent documents | `Query` `byCreated`, newest first |
| List documents in one status | `Query` `byStatus`, newest first |
| Create | `PutItem` if `attribute_not_exists(id)` |
| Change | `PutItem` if `version = :expected` |
| Find the workflow waiting for a Textract job | `GetItem` with `id = TASK#<documentId>.<attempt>` |

No code path scans the table, and the API's IAM role is not allowed to.

## Document item

| Attribute | Notes |
|---|---|
| `id`, `type`, `filename`, `sizeBytes`, `pageCount`, `demo` | Metadata |
| `status`, `attempt`, `version` | Lifecycle and optimistic locking |
| `fields` | Map of field name to `value`, `confidence` and `source` (`EXTRACTED` or `MANUAL`) |
| `lineItems`, `keyValues`, `warnings` | Lists of maps |
| `confidence`, `confidenceMethod`, `engine` | Overall score, how to read it, and what produced it |
| `timeline`, `createdAt`, `updatedAt`, `startedAt`, `finishedAt` | Timestamps in ISO 8601 |
| `error` | `code`, `message`, `retryable` |
| `objectKey`, `textKey` | S3 references |
| `vendorName`, `errorMessage`, `warningCount`, `processingMillis` | Copies of nested or derived values, so the indexes can project them |
| `listKey`, `createdMs` | Index keys |
| `expiresAt` | Present only while the upload is pending |

Task tokens share the table. They have no index keys, so they never appear in a list, and they expire after a day.

`createdMs` is a number on purpose. As text, `10:00:05Z` sorts after `10:00:05.123Z`, which is wrong.

## In S3

| Prefix | Contents |
|---|---|
| `uploads/{id}.pdf` | The original |
| `text/{id}.txt` | Extracted text |
| `extractions/{id}.{attempt}.json` | Result passed between workflow steps, deleted after 7 days |

## Trade-offs

- **`byCreated` uses one partition key value.** All writes to that index share a partition, which DynamoDB limits to about 1,000 writes per second. That is far above the needs of one team. With user accounts, the key would become the account ID, which also spreads the load.
- **Search and sorting by other columns happen in memory** over the newest 2,000 summaries, because DynamoDB cannot search inside text or sort by arbitrary columns. The API sets `truncated` when older documents were left out. OpenSearch would be the next step.
- **Dashboard figures are computed per request.** They cannot drift from the records. With many more documents, counters maintained by DynamoDB Streams would be cheaper.
