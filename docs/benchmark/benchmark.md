# Benchmark: local mode

Measured 2026-12-23T23:18:51.622078690Z on Java 17.0.21.1, Linux amd64, 2 CPUs. 20 runs per document after 3 warm-up passes.

| Document | Size | Pages | First run | Median | p95 | Result | Fields correct | Line items |
|---|---|---|---|---|---|---|---|---|
| invoice-office-supplies.pdf | 1.7 KB | 1 | 615.0 ms | 11.0 ms | 16.0 ms | COMPLETED | 9/9 | 4/4 |
| invoice-design-studio.pdf | 1.6 KB | 1 | 55.0 ms | 8.6 ms | 14.9 ms | COMPLETED | 9/9 | 3/3 |
| invoice-german-tools.pdf | 1.6 KB | 1 | 45.8 ms | 7.7 ms | 12.0 ms | COMPLETED | 9/9 | 3/3 |
| invoice-logistics-gst.pdf | 1.6 KB | 1 | 31.6 ms | 6.6 ms | 10.8 ms | COMPLETED | 9/9 | 3/3 |
| invoice-multipage-parts.pdf | 5.0 KB | 3 | 109.8 ms | 19.6 ms | 24.3 ms | COMPLETED | 9/9 | 72/72 |
| invoice-missing-fields.pdf | 1.4 KB | 1 | 19.9 ms | 5.8 ms | 7.3 ms | COMPLETED | 9/9 | 2/2 |
| invoice-discounted-saas.pdf | 1.5 KB | 1 | 18.2 ms | 6.1 ms | 8.5 ms | COMPLETED | 9/9 | 2/2 |
| receipt-cafe.pdf | 1.2 KB | 1 | 34.4 ms | 5.0 ms | 7.2 ms | COMPLETED | 9/9 | 3/3 |
| receipt-hardware.pdf | 1.3 KB | 1 | 17.9 ms | 5.8 ms | 10.4 ms | COMPLETED | 9/9 | 4/4 |
| receipt-parking.pdf | 1.1 KB | 1 | 16.4 ms | 4.7 ms | 7.5 ms | COMPLETED | 9/9 | 0/0 |
| financial-account-summary.pdf | 1.3 KB | 1 | 11.2 ms | 5.4 ms | 8.7 ms | COMPLETED | n/a | n/a |
| general-travel-policy.pdf | 2.1 KB | 2 | 18.8 ms | 5.3 ms | 8.6 ms | COMPLETED | n/a | n/a |
| scanned-invoice-no-text.pdf | 30.1 KB | n/a | 18.7 ms | 4.3 ms | 8.7 ms | FAILED: NO_TEXT_LAYER (expected) | n/a | n/a |

Fields correct overall: 90 of 90. A field that is absent from the document counts as correct only if it was left empty.

## How to read this

- The samples and the parser were written for the same project, so this accuracy shows that known
  layouts work and guards against regressions. It does not predict accuracy on other suppliers' invoices.
- These are local timings with Apache PDFBox. They say nothing about AWS mode, where Textract's
  asynchronous job time dominates. AWS mode has not been benchmarked.
