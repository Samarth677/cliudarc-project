import { useState } from 'react';
import { PageHeader } from '../components/ui';

interface Node {
  id: string; x: number; y: number; label: string; sub: string; title: string;
  aws: string; local: string; failure: string; code: string;
}

const NODES: Node[] = [
  { id: 'web', x: 20, y: 30, label: 'Web app', sub: 'React', title: 'Web app',
    aws: 'Asks the API for an upload link, sends the PDF straight to S3, then polls the status endpoint until processing ends.',
    local: 'The same build, served by the local Java server.',
    failure: 'A dropped upload can be tried again. Failed documents show the reason and a Retry button.', code: 'frontend/src/lib/api.ts' },
  { id: 'api', x: 250, y: 30, label: 'API Gateway', sub: 'HTTP API + ApiHandler', title: 'API Gateway and the API Lambda',
    aws: 'An access-token authorizer runs first. One Java Lambda then answers every REST route. PDFs never pass through it, so its payload limit does not matter.',
    local: 'The JDK HTTP server calls the same ApiRouter class.',
    failure: 'Every error has the same JSON shape with a code and request ID. Unexpected errors are logged and never described to the caller.', code: 'core/api/ApiRouter.java, aws/ApiHandler.java' },
  { id: 'ddb', x: 480, y: 30, label: 'DynamoDB', sub: 'Document records', title: 'DynamoDB persistence',
    aws: 'One item per document. Two indexes list the newest documents, overall and by status, without scanning. Extracted text is kept in S3 because an item cannot exceed 400 KB.',
    local: 'One JSON file per document, with the same version check on every write.',
    failure: 'Every update is conditional on the version that was read. Of two competing writers, one wins and the other is told.', code: 'aws/DynamoDocumentRepository.java' },
  { id: 's3', x: 20, y: 170, label: 'Amazon S3', sub: 'Private bucket', title: 'S3 document ingestion',
    aws: 'Holds PDFs, extracted text and extraction results. The upload link expires after five minutes and fixes the object key, type and size.',
    local: 'A folder on this computer, reached through signed links that also expire.',
    failure: 'Link signatures reject the wrong size or type. The first bytes are checked again after upload.', code: 'aws/S3TransferUrls.java' },
  { id: 'ingest', x: 250, y: 170, label: 'Ingest Lambda', sub: 'via EventBridge', title: 'Ingest Lambda',
    aws: 'Receives the "object created" event, checks that the file is a PDF, marks it QUEUED and starts one Step Functions execution.',
    local: 'Called directly after the file is saved.',
    failure: 'Events can arrive twice. The execution name is the document ID plus attempt, so a second start is refused by AWS. Events that keep failing go to a dead-letter queue.', code: 'core/service/IngestService.java' },
  { id: 'sfn', x: 480, y: 170, label: 'Step Functions', sub: 'Orchestration', title: 'Step Functions orchestration',
    aws: 'Runs begin, extract, collect and finish. While Textract works, the execution waits on a task token, so no Lambda is running or being billed.',
    local: 'An in-process worker runs the same stages in the same order.',
    failure: 'Temporary errors are retried with exponential backoff and jitter. Anything else goes to a step that records the failure for the user.', code: 'infrastructure/statemachine.asl.json, core/service/ProcessingService.java' },
  { id: 'textract', x: 480, y: 310, label: 'Textract', sub: 'Asynchronous OCR', title: 'Amazon Textract',
    aws: 'Invoices and receipts use expense analysis, financial documents use form analysis, and other PDFs use text detection. All three are the asynchronous, multipage APIs.',
    local: 'Not running. Apache PDFBox reads text already in the PDF and a rule-based parser finds the fields. Scans are refused with an explanation.',
    failure: 'Throttling is retried. A job that never reports back is ended by a timeout.', code: 'aws/TextractStarter.java, aws/TextractMapper.java' },
  { id: 'callback', x: 250, y: 310, label: 'Callback Lambda', sub: 'via SNS', title: 'Completion callback',
    aws: 'Textract announces the end of a job on an SNS topic. This Lambda looks up the task token saved for that job and resumes the execution.',
    local: 'Not needed, because extraction finishes in-process.',
    failure: 'The token is stored before the job starts, so a fast job cannot finish before its token exists. Repeated notices are ignored.', code: 'aws/TextractCallbackHandler.java' },
  { id: 'cw', x: 20, y: 310, label: 'CloudWatch', sub: 'Logs and alarms', title: 'CloudWatch monitoring',
    aws: 'Collects logs from every Lambda and the state machine. Alarms cover failed executions, API errors and dead-letter messages.',
    local: 'Logs go to the terminal.',
    failure: 'Alarms can notify an email address given at deployment. Logs are deleted after 14 days.', code: 'infrastructure/template.yaml' },
];

const W = 170;
const H = 70;
const EDGES: { d: string; label?: string; x?: number; y?: number }[] = [
  { d: `M${20 + W} 65H246`, label: 'REST', x: 218, y: 57 },
  { d: `M${250 + W} 65H476` },
  { d: 'M105 100V166', label: 'PDF', x: 124, y: 137 },
  { d: `M${20 + W} 205H246`, label: 'event', x: 218, y: 197 },
  { d: `M${250 + W} 205H476`, label: 'start', x: 448, y: 197 },
  { d: 'M565 170V104', label: 'status, fields', x: 612, y: 139 },
  { d: 'M600 240V306', label: 'start job', x: 632, y: 277 },
  { d: 'M480 345H424', label: 'SNS', x: 450, y: 337 },
  { d: 'M335 310V275H530V244', label: 'resume', x: 432, y: 268 },
];

export function Architecture() {
  const [mode, setMode] = useState<'aws' | 'local'>('aws');
  const [id, setId] = useState('sfn');
  const node = NODES.find((n) => n.id === id)!;
  return (
    <>
      <PageHeader title="Architecture" note="How a PDF becomes structured data. Select a component to see what it does and how it handles failure.">
        <div role="group" aria-label="Mode" className="flex rounded-md border border-line bg-panel p-0.5">
          {(['aws', 'local'] as const).map((m) => (
            <button key={m} type="button" aria-pressed={mode === m} onClick={() => setMode(m)}
              className={`min-h-8 rounded px-3 font-medium ${mode === m ? 'bg-carbon-wash text-carbon-strong' : 'text-soft hover:text-ink'}`}>{m === 'aws' ? 'AWS mode' : 'Local mode'}</button>
          ))}
        </div>
      </PageHeader>
      <div className="grid gap-6 xl:grid-cols-[1.7fr_1fr]">
        <div className="panel hidden p-4 md:block">
          <svg viewBox="0 0 680 410" className="w-full" role="group" aria-label="Architecture diagram">
            <defs><marker id="arrow" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="7" markerHeight="7" orient="auto"><path d="M0 0l8 4-8 4z" fill="var(--c-soft)" /></marker></defs>
            {EDGES.map((e) => (
              <g key={e.d}>
                <path d={e.d} fill="none" stroke="var(--c-soft)" strokeWidth="1.4" markerEnd="url(#arrow)" />
                {e.label && <text x={e.x} y={e.y} textAnchor="middle" fontSize="11" fill="var(--c-soft)">{e.label}</text>}
              </g>
            ))}
            {NODES.map((n) => {
              const selected = n.id === id;
              const absent = mode === 'local' && ['textract', 'callback'].includes(n.id);
              return (
                <g key={n.id} role="button" tabIndex={0} aria-pressed={selected} aria-label={n.title} className="cursor-pointer" opacity={absent ? 0.5 : 1}
                  onClick={() => setId(n.id)} onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); setId(n.id); } }}>
                  <rect x={n.x} y={n.y} width={W} height={H} rx="8" fill={selected ? 'var(--c-carbon-wash)' : 'var(--c-panel)'}
                    stroke={selected ? 'var(--c-carbon)' : 'var(--c-line)'} strokeWidth={selected ? 2 : 1.4} strokeDasharray={absent ? '4 4' : undefined} />
                  <text x={n.x + W / 2} y={n.y + 32} textAnchor="middle" fontSize="14" fontWeight="600" fill="var(--c-ink)">{n.label}</text>
                  <text x={n.x + W / 2} y={n.y + 50} textAnchor="middle" fontSize="11.5" fill="var(--c-soft)">{mode === 'local' && n.id !== 'web' ? LOCAL_SUB[n.id] : n.sub}</text>
                </g>
              );
            })}
          </svg>
        </div>
        <div className="md:hidden">
          <label htmlFor="component" className="mb-1 block font-medium">Component</label>
          <select id="component" className="field" value={id} onChange={(e) => setId(e.target.value)}>{NODES.map((n) => <option key={n.id} value={n.id}>{n.title}</option>)}</select>
        </div>
        <section className="panel p-5" aria-live="polite">
          <h2 className="text-base font-semibold">{node.title}</h2>
          <dl className="mt-4 space-y-4">
            <div><dt className="font-medium">{mode === 'aws' ? 'In AWS mode' : 'In local mode'}</dt><dd className="mt-1 text-soft">{node[mode]}</dd></div>
            <div><dt className="font-medium">When something goes wrong</dt><dd className="mt-1 text-soft">{node.failure}</dd></div>
            <div><dt className="font-medium">Where to look</dt><dd className="mt-1 break-words text-soft">{node.code}</dd></div>
          </dl>
        </section>
      </div>
      <section className="mt-8 max-w-4xl" aria-labelledby="flow">
        <h2 id="flow" className="mb-4 text-base font-semibold">One document, start to finish</h2>
        <ol className="grid gap-x-8 gap-y-4 sm:grid-cols-2">
          {FLOW.map(([status, text], i) => (
            <li key={status} className="grid grid-cols-[1.75rem_1fr]"><span className="font-semibold text-carbon-strong tabular-nums">{i + 1}</span><span><span className="font-medium">{status}</span><span className="block text-soft">{text}</span></span></li>
          ))}
        </ol>
      </section>
    </>
  );
}

const LOCAL_SUB: Record<string, string> = {
  api: 'JDK HTTP server', ddb: 'JSON files', s3: 'Local folder', ingest: 'Direct call', sfn: 'In-process worker',
  textract: 'Off, PDFBox instead', callback: 'Not used', cw: 'Terminal logs',
};

const FLOW: [string, string][] = [
  ['Awaiting upload', 'The API creates the record and returns a link that accepts one PDF for five minutes.'],
  ['Uploaded', 'The file has arrived and its first bytes confirm that it is a PDF.'],
  ['Queued', 'A workflow execution has been requested for this attempt.'],
  ['Processing', 'The workflow has started. The duration clock starts here.'],
  ['Extracting', 'The text and fields are being read by Textract, or by PDFBox in local mode.'],
  ['Validating', 'Totals, dates and missing fields are checked. Problems become warnings and values stay as read.'],
  ['Completed', 'Results are saved and can be reviewed, corrected and exported.'],
  ['Failed', 'The reason is recorded at any stage. Retry starts a new attempt and late results from the old one are ignored.'],
];
