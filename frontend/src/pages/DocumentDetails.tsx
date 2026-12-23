import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowLeft, Download, Plus, RotateCw, Trash2, X } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { ConfirmDelete } from '../components/ConfirmDelete';
import { PdfPreview } from '../components/PdfPreview';
import { Progress } from '../components/Progress';
import { Button, Confidence, DemoTag, LoadError, Notice, StatusLabel, TypeLabel } from '../components/ui';
import { api } from '../lib/api';
import { FIELDS, STATUS_LABEL, duration, fileSize, isActive, preciseTime, when } from '../lib/format';
import type { DocumentRecord, FieldName } from '../lib/types';

type Row = { description: string; quantity: string; unitPrice: string; amount: string };
const TABS = ['Fields', 'Line items', 'Text', 'Timeline'] as const;
type Tab = (typeof TABS)[number];

export default function DocumentDetails() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const client = useQueryClient();
  const [deleting, setDeleting] = useState(false);
  const doc = useQuery({
    queryKey: ['document', id], queryFn: () => api.get(id),
    refetchInterval: (q) => (q.state.data && isActive(q.state.data.status) ? 700 : false),
  });
  const retry = useMutation({
    mutationFn: () => api.retry(id),
    onSuccess: (d) => client.setQueryData(['document', id], d),
  });
  const download = useMutation({ mutationFn: (f: 'json' | 'csv') => api.download(id, f, doc.data!.filename) });

  if (doc.error) return <LoadError error={doc.error} retry={() => doc.refetch()} />;
  if (!doc.data) return <div className="space-y-4"><div className="skeleton h-14" /><div className="grid gap-5 lg:grid-cols-2"><div className="skeleton h-[70vh]" /><div className="skeleton h-[70vh]" /></div></div>;
  const d = doc.data;
  const problem = retry.error ?? download.error;

  return (
    <div className="flex flex-col gap-5 lg:h-[calc(100dvh-3.5rem)]">
      <header className="flex flex-wrap items-center justify-between gap-x-6 gap-y-3">
        <div className="min-w-0">
          <Link to="/documents" className="mb-1 inline-flex items-center gap-1 text-soft hover:text-ink"><ArrowLeft size={14} aria-hidden />Documents</Link>
          <h1 className="flex items-center gap-2 text-lg font-semibold tracking-tight"><span className="truncate">{d.filename}</span>{d.demo && <DemoTag />}</h1>
          <div className="mt-1 flex flex-wrap items-center gap-x-5 gap-y-1 text-soft">
            <StatusLabel status={d.status} /><TypeLabel type={d.type} />
            <span>{fileSize(d.sizeBytes)}{d.pageCount ? `, ${d.pageCount} ${d.pageCount === 1 ? 'page' : 'pages'}` : ''}</span>
            {d.processingMillis != null && <span>{duration(d.processingMillis)}</span>}
          </div>
        </div>
        <div className="flex flex-wrap gap-2">
          {d.status === 'COMPLETED' && <>
            <Button onClick={() => download.mutate('json')}><Download size={15} aria-hidden />JSON</Button>
            <Button onClick={() => download.mutate('csv')}><Download size={15} aria-hidden />CSV</Button>
          </>}
          <Button variant="quiet" aria-label="Delete document" onClick={() => setDeleting(true)}><Trash2 size={16} /></Button>
        </div>
      </header>
      {problem && <Notice tone="bad" title="That did not work">{problem.message}</Notice>}
      {d.error && (
        <Notice tone="bad" title="Processing failed" action={<Button onClick={() => retry.mutate()} disabled={retry.isPending}><RotateCw size={15} aria-hidden />Retry</Button>}>
          {d.error.message}{!d.error.retryable && ' Retrying the same file here will probably give the same result.'}
        </Notice>
      )}
      <div className="grid min-h-0 flex-1 gap-5 lg:grid-cols-2">
        {d.status === 'PENDING_UPLOAD'
          ? <Notice tone="info" title="Waiting for the file">The upload did not finish. Delete this entry and upload the file again.</Notice>
          : <PdfPreview id={d.id} filename={d.filename} />}
        {d.status === 'COMPLETED' ? <Results key={`${d.id}-${d.version}`} d={d} />
          : <section className="panel overflow-auto p-5"><div className="mb-8"><Progress status={d.status} timeline={d.timeline} attempt={d.attempt} /></div><Timeline d={d} /></section>}
      </div>
      {deleting && <ConfirmDelete id={d.id} filename={d.filename} close={() => setDeleting(false)} deleted={() => navigate('/documents')} />}
    </div>
  );
}

const initialFields = (d: DocumentRecord) => Object.fromEntries(FIELDS.map((f) => [f.name, d.fields[f.name]?.value ?? ''])) as Record<FieldName, string>;
const initialRows = (d: DocumentRecord): Row[] => d.lineItems.map((i) => ({
  description: i.description ?? '', quantity: i.quantity ?? '', unitPrice: i.unitPrice ?? '', amount: i.amount ?? '',
}));

/** Remounted whenever a new version is saved, so its state always starts from the stored record. */
export function Results({ d }: { d: DocumentRecord }) {
  const client = useQueryClient();
  const structured = d.type === 'INVOICE' || d.type === 'RECEIPT';
  const tabs = TABS.filter((t) => t !== 'Line items' || structured);
  const [tab, setTab] = useState<Tab>(d.type === 'GENERAL' ? 'Text' : 'Fields');
  const [fields, setFields] = useState(() => initialFields(d));
  const [rows, setRows] = useState(() => initialRows(d));
  const changed = FIELDS.filter((f) => fields[f.name] !== (d.fields[f.name]?.value ?? ''));
  const rowsChanged = JSON.stringify(rows) !== JSON.stringify(initialRows(d));
  const dirty = changed.length > 0 || rowsChanged;
  const save = useMutation({
    mutationFn: () => api.edit(d.id, {
      version: d.version,
      fields: Object.fromEntries(changed.map((f) => [f.name, fields[f.name] || null])),
      ...(rowsChanged && { lineItems: rows }),
    }),
    onSuccess: (next) => {
      client.setQueryData(['document', d.id], next);
      void client.invalidateQueries({ queryKey: ['documents'] });
      void client.invalidateQueries({ queryKey: ['stats'] });
    },
  });
  useEffect(() => {
    if (!dirty) return;
    const warn = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [dirty]);

  return (
    <section aria-label="Extracted information" className="panel flex min-h-0 flex-col overflow-hidden">
      <div role="tablist" aria-label="Extracted information" className="flex gap-1 overflow-x-auto border-b border-line px-3"
        onKeyDown={(e) => {
          const step = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
          if (!step) return;
          const next = tabs[(tabs.indexOf(tab) + step + tabs.length) % tabs.length]!;
          setTab(next);
          document.getElementById(`tab-${next}`)?.focus();
        }}>
        {tabs.map((t) => (
          <button key={t} id={`tab-${t}`} type="button" role="tab" aria-selected={tab === t} aria-controls="tabpanel" tabIndex={tab === t ? 0 : -1} onClick={() => setTab(t)}
            className={`-mb-px border-b-2 px-3 py-2.5 font-medium whitespace-nowrap ${tab === t ? 'border-carbon text-ink' : 'border-transparent text-soft hover:text-ink'}`}>
            {t}{t === 'Line items' && <span className="ml-1.5 text-soft tabular-nums">{rows.length}</span>}
          </button>
        ))}
      </div>
      <div id="tabpanel" role="tabpanel" aria-labelledby={`tab-${tab}`} tabIndex={0} className="min-h-0 flex-1 overflow-auto p-5 -outline-offset-2">
        {tab === 'Fields' && (structured
          ? <Fields d={d} values={fields} set={(name, v) => setFields({ ...fields, [name]: v })} errorField={(save.error as { field?: string } | null)?.field ?? null} />
          : <KeyValues d={d} />)}
        {tab === 'Line items' && <LineItems rows={rows} setRows={setRows} />}
        {tab === 'Text' && <RawText d={d} />}
        {tab === 'Timeline' && <Timeline d={d} />}
      </div>
      {(dirty || save.error) && (
        <div className="flex flex-wrap items-center justify-between gap-2 border-t border-line bg-carbon-wash px-5 py-3">
          <span role={save.error ? 'alert' : 'status'} className={save.error ? 'text-bad' : ''}>{save.error?.message ?? 'You have unsaved changes.'}</span>
          <span className="flex gap-2">
            <Button variant="quiet" onClick={() => { setFields(initialFields(d)); setRows(initialRows(d)); save.reset(); }}>Discard</Button>
            <Button variant="primary" disabled={save.isPending} onClick={() => save.mutate()}>Save changes</Button>
          </span>
        </div>
      )}
    </section>
  );
}

function Fields({ d, values, set, errorField }: {
  d: DocumentRecord; values: Record<FieldName, string>; set: (n: FieldName, v: string) => void; errorField: string | null;
}) {
  const general = d.warnings.filter((w) => !w.field);
  return (
    <>
      <p className="mb-5 flex flex-wrap items-center gap-x-3 gap-y-1 text-soft">
        <span className="flex items-center gap-2">Average {d.confidenceMethod === 'TEXTRACT' ? 'OCR confidence' : 'rule score'} <Confidence value={d.confidence} /></span>
        {d.confidenceMethod === 'RULE_SCORE' && <span>Scores show how direct the match was. They are not probabilities.</span>}
      </p>
      {general.map((w) => <div key={w.code} className="mb-4"><Notice tone="warn" title={w.message} /></div>)}
      <div className="grid gap-x-5 gap-y-5 sm:grid-cols-2">
        {FIELDS.map((f) => {
          const stored = d.fields[f.name];
          const edited = values[f.name] !== (stored?.value ?? '');
          const warnings = edited ? [] : d.warnings.filter((w) => w.field === f.name);
          return (
            <div key={f.name}>
              <div className="mb-1 flex items-center justify-between gap-2">
                <label htmlFor={f.name} className="font-medium">{f.label}</label>
                <span className="text-xs text-soft">
                  {edited ? 'Unsaved' : stored?.source === 'MANUAL' ? 'Edited by you' : stored ? <Confidence value={stored.confidence} /> : null}
                </span>
              </div>
              <input id={f.name} value={values[f.name]} onChange={(e) => set(f.name, e.target.value)} placeholder={stored ? f.hint : 'Not found'}
                inputMode={f.numeric ? 'decimal' : undefined} autoComplete="off" aria-invalid={errorField === f.name} aria-describedby={warnings.length ? `${f.name}-w` : undefined}
                className={`field ${f.numeric ? 'tabular-nums' : ''} ${errorField === f.name ? 'border-bad-mark!' : warnings.length ? 'border-warn!' : ''}`} />
              {warnings.length > 0 && <div id={`${f.name}-w`} className="mt-1 space-y-0.5 text-warn">{warnings.map((w) => <p key={w.code}>{w.message}</p>)}</div>}
            </div>
          );
        })}
      </div>
    </>
  );
}

function KeyValues({ d }: { d: DocumentRecord }) {
  if (d.keyValues.length === 0) return <p className="text-soft">{d.type === 'GENERAL' ? 'General PDFs are read as text only. Open the Text tab.' : 'No label and value pairs were found. The full text is in the Text tab.'}</p>;
  return (
    <dl className="divide-y divide-line">
      {d.keyValues.map((k) => (
        <div key={k.key} className="grid grid-cols-[1fr_1fr_auto] items-center gap-3 py-2.5">
          <dt className="text-soft">{k.key}</dt><dd className="font-medium tabular-nums">{k.value}</dd><dd><Confidence value={k.confidence} /></dd>
        </div>
      ))}
    </dl>
  );
}

function LineItems({ rows, setRows }: { rows: Row[]; setRows: (r: Row[]) => void }) {
  const cells: { key: keyof Row; label: string; width: string }[] = [
    { key: 'description', label: 'Description', width: 'w-1/2' }, { key: 'quantity', label: 'Qty', width: 'w-16' },
    { key: 'unitPrice', label: 'Unit price', width: 'w-24' }, { key: 'amount', label: 'Amount', width: 'w-28' },
  ];
  return (
    <>
      {rows.length === 0 ? <p className="mb-4 text-soft">No line items were found in this document.</p> : (
        <div className="-mx-1 mb-4 overflow-x-auto px-1 pb-1">
          <table className="w-full min-w-[460px]">
            <thead className="text-left text-soft"><tr>{cells.map((c) => <th key={c.key} className={`pr-2 pb-2 font-medium ${c.width} ${c.key === 'description' ? '' : 'text-right'}`}>{c.label}</th>)}<th><span className="sr-only">Remove</span></th></tr></thead>
            <tbody>
              {rows.map((r, i) => (
                <tr key={i}>
                  {cells.map((c) => (
                    <td key={c.key} className="pr-2 pb-2">
                      <input aria-label={`${c.label}, row ${i + 1}`} value={r[c.key]} inputMode={c.key === 'description' ? undefined : 'decimal'}
                        onChange={(e) => setRows(rows.map((x, n) => (n === i ? { ...x, [c.key]: e.target.value } : x)))}
                        className={`field ${c.key === 'description' ? '' : 'text-right tabular-nums'}`} />
                    </td>
                  ))}
                  <td className="pb-2"><button type="button" aria-label={`Remove row ${i + 1}`} className="rounded p-2 text-soft hover:bg-sunken hover:text-bad" onClick={() => setRows(rows.filter((_, n) => n !== i))}><X size={15} /></button></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <Button onClick={() => setRows([...rows, { description: '', quantity: '', unitPrice: '', amount: '' }])}><Plus size={15} aria-hidden />Add row</Button>
    </>
  );
}

function RawText({ d }: { d: DocumentRecord }) {
  const text = useQuery({ queryKey: ['text', d.id], queryFn: () => api.text(d.id), staleTime: Infinity });
  if (text.error) return <LoadError error={text.error} retry={() => text.refetch()} />;
  if (!text.data) return <div className="skeleton h-64" />;
  return <>
    {text.data.truncated && <p className="mb-3 text-soft">Showing the first 2 MB.</p>}
    <pre className="font-sans leading-relaxed break-words whitespace-pre-wrap [tab-size:6]">{text.data.text}</pre>
  </>;
}

function Timeline({ d }: { d: DocumentRecord }) {
  return (
    <ol className="space-y-0">
      {d.timeline.map((e, i) => {
        const before = d.timeline[i - 1];
        const gap = before && new Date(e.at).getTime() - new Date(before.at).getTime();
        return (
          <li key={i} className="grid grid-cols-[auto_1fr_auto] gap-x-3 pb-4">
            <span aria-hidden className={`mt-1.5 size-2.5 rounded-full ${e.status === 'FAILED' ? 'bg-bad-mark' : 'bg-carbon'}`} />
            <span><span className="font-medium">{STATUS_LABEL[e.status]}</span>{d.attempt > 1 && <span className="text-soft"> (attempt {e.attempt})</span>}{e.note && <span className="block text-soft">{e.note}</span>}</span>
            <time dateTime={e.at} title={when(e.at)} className="text-right text-soft tabular-nums">{preciseTime(e.at)}{gap != null && <span className="block">+{duration(gap)}</span>}</time>
          </li>
        );
      })}
    </ol>
  );
}
