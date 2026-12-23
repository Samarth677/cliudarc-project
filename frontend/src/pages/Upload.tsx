import { useQuery, useQueryClient } from '@tanstack/react-query';
import { FileUp } from 'lucide-react';
import { type DragEvent, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { Progress } from '../components/Progress';
import { Button, Notice, PageHeader, Sheet, buttonClass } from '../components/ui';
import { api } from '../lib/api';
import { TYPE_LABEL, duration, fileSize } from '../lib/format';
import type { DocumentType } from '../lib/types';
import { validateFile } from '../lib/validateFile';

const TYPE_HELP: Record<DocumentType, string> = {
  INVOICE: 'Vendor, dates, totals and line items',
  RECEIPT: 'Merchant, date, total and items',
  FINANCIAL: 'Labels and values, plus full text',
  GENERAL: 'Full text only',
};

interface Job {
  key: number;
  file: File;
  type: DocumentType;
  progress: number;
  documentId?: string;
  error?: string;
}

export function UploadPage() {
  const config = useQuery({ queryKey: ['config'], queryFn: api.config, staleTime: Infinity });
  const maxBytes = config.data?.runtime.maxUploadBytes ?? 20 * 1024 * 1024;
  const [type, setType] = useState<DocumentType>('INVOICE');
  const [jobs, setJobs] = useState<Job[]>([]);
  const [dragging, setDragging] = useState(false);
  const input = useRef<HTMLInputElement>(null);
  const nextKey = useRef(0);

  const update = (key: number, change: Partial<Job>) =>
    setJobs((all) => all.map((j) => (j.key === key ? { ...j, ...change } : j)));

  async function start(job: Job) {
    try {
      const doc = await api.upload(job.file, job.type, (progress) => update(job.key, { progress }));
      update(job.key, { progress: 1, documentId: doc.id });
    } catch (e) {
      update(job.key, { error: (e as Error).message });
    }
  }

  async function add(files: FileList | null) {
    for (const file of Array.from(files ?? [])) {
      const job: Job = { key: nextKey.current++, file, type, progress: 0, error: (await validateFile(file, maxBytes)) ?? undefined };
      setJobs((all) => [job, ...all]);
      if (!job.error) void start(job);
    }
  }

  function drop(e: DragEvent) {
    e.preventDefault();
    setDragging(false);
    void add(e.dataTransfer.files);
  }

  return (
    <div className="mx-auto max-w-3xl">
      <PageHeader title="Upload documents" />
      <div className="space-y-6">
        {config.data && !config.data.runtime.ocrAvailable && (
          <Notice tone="info" title="Local mode reads digital PDFs only">
            Scans and photos need OCR, which runs in AWS mode. A scanned file will be reported as failed.
          </Notice>
        )}
        <fieldset>
          <legend className="mb-2 font-semibold">What are you uploading?</legend>
          <div className="grid gap-2 sm:grid-cols-2">
            {(Object.keys(TYPE_LABEL) as DocumentType[]).map((t) => (
              <label key={t} className={`panel flex cursor-pointer items-center gap-3 px-4 py-3 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-carbon ${type === t ? 'border-carbon! ring-1 ring-carbon' : 'hover:border-soft'}`}>
                <input type="radio" name="type" value={t} checked={type === t} onChange={() => setType(t)} className="sr-only" />
                <Sheet type={t} size={26} />
                <span><span className="block font-medium">{TYPE_LABEL[t]}</span><span className="text-soft">{TYPE_HELP[t]}</span></span>
              </label>
            ))}
          </div>
        </fieldset>
        <div onDragOver={(e) => { e.preventDefault(); setDragging(true); }} onDragLeave={() => setDragging(false)} onDrop={drop}
          className={`flex flex-col items-center rounded-xl border-2 border-dashed px-6 py-12 text-center transition-colors ${dragging ? 'border-carbon bg-carbon-wash' : 'border-line bg-panel'}`}>
          <FileUp size={28} className="mb-3 text-carbon" aria-hidden />
          <p className="font-medium">{dragging ? 'Drop to upload' : 'Drag PDFs here'}</p>
          <p className="mt-1 mb-4 text-soft">PDF only, up to {fileSize(maxBytes)} and {config.data?.runtime.maxPages ?? 100} pages each</p>
          <Button variant="primary" onClick={() => input.current?.click()}>Choose files</Button>
          <input ref={input} type="file" accept="application/pdf,.pdf" multiple className="sr-only" tabIndex={-1} aria-label="PDF files"
            onChange={(e) => { void add(e.target.files).then(() => { e.target.value = ''; }); }} />
        </div>
        {jobs.length > 0 && (
          <section aria-labelledby="uploads">
            <h2 id="uploads" className="mb-2 font-semibold">This session</h2>
            <ul className="space-y-3">{jobs.map((j) => (
              <JobRow key={j.key} job={j} again={() => { update(j.key, { error: undefined, progress: 0 }); void start(j); }} />
            ))}</ul>
          </section>
        )}
      </div>
    </div>
  );
}

function JobRow({ job, again }: { job: Job; again: () => void }) {
  const client = useQueryClient();
  const status = useQuery({
    queryKey: ['status', job.documentId], queryFn: () => api.status(job.documentId!), enabled: !!job.documentId,
    refetchInterval: (q) => (q.state.data?.terminal ? false : 700),
  });
  const s = status.data;
  const terminal = s?.terminal;
  useEffect(() => {
    if (terminal) void client.invalidateQueries({ queryKey: ['stats'] });
  }, [terminal, client]);
  const invalid = job.error && !job.documentId && job.progress === 0;
  return (
    <li className="panel p-4" aria-live="polite">
      <div className="flex items-center gap-3">
        <Sheet type={job.type} size={24} />
        <div className="min-w-0 flex-1">
          <p className="truncate font-medium">{job.file.name}</p>
          <p className="text-soft">
            {fileSize(job.file.size)}, {job.error ? 'not uploaded'
              : !job.documentId ? `uploading ${Math.round(job.progress * 100)}%`
              : s?.status === 'COMPLETED' ? `processed in ${duration(s.processingMillis)}` : s?.status === 'FAILED' ? 'failed' : 'processing'}
          </p>
        </div>
        {s?.status === 'COMPLETED' && <Link to={`/documents/${job.documentId}`} className={buttonClass('primary')}>Review</Link>}
        {s?.status === 'FAILED' && <Link to={`/documents/${job.documentId}`} className={buttonClass()}>Open</Link>}
      </div>
      {job.error ? (
        <div className="mt-3 flex flex-wrap items-center justify-between gap-2 text-bad" role="alert">
          <span>{job.error}</span>{!invalid && <Button onClick={again}>Try again</Button>}
        </div>
      ) : !job.documentId ? (
        <div className="mt-3 h-1.5 overflow-hidden rounded-full bg-sunken" role="progressbar" aria-label="Upload progress"
          aria-valuenow={Math.round(job.progress * 100)} aria-valuemin={0} aria-valuemax={100}>
          <div className="h-full bg-carbon transition-[width]" style={{ width: `${job.progress * 100}%` }} />
        </div>
      ) : s && <div className="mt-4"><Progress status={s.status} timeline={s.timeline} attempt={s.attempt} /></div>}
      {s?.error && <p className="mt-3 text-bad" role="alert">{s.error.message}</p>}
    </li>
  );
}
