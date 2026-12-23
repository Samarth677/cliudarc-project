import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Upload } from 'lucide-react';
import { Link } from 'react-router';
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { Button, DemoTag, Empty, LoadError, Notice, PageHeader, Sheet, StatusLabel, buttonClass } from '../components/ui';
import { api } from '../lib/api';
import { TYPE_LABEL, duration, percent, shortDay, when } from '../lib/format';
import type { DocumentType, Stats } from '../lib/types';

export function useLoadSamples() {
  const client = useQueryClient();
  return useMutation({ mutationFn: api.loadSamples, onSuccess: () => client.invalidateQueries() });
}

export default function Dashboard() {
  const stats = useQuery({
    queryKey: ['stats'], queryFn: api.stats,
    refetchInterval: (q) => (q.state.data?.pending ? 1000 : 15_000),
  });
  const config = useQuery({ queryKey: ['config'], queryFn: api.config, staleTime: Infinity });
  const samples = useLoadSamples();
  const s = stats.data;
  const local = config.data?.runtime.mode === 'local';
  const sampleButton = local && (
    <Button onClick={() => samples.mutate()} disabled={samples.isPending}>Load sample documents</Button>
  );

  return (
    <>
      <PageHeader title="Dashboard">
        {s && s.total > 0 && s.demoCount === 0 && sampleButton}
        <Link to="/upload" className={buttonClass('primary')}><Upload size={16} aria-hidden />Upload document</Link>
      </PageHeader>
      <div className="space-y-6">
        {samples.error && <Notice tone="bad" title="Samples were not loaded">{samples.error.message}</Notice>}
        {stats.error ? <LoadError error={stats.error} retry={() => stats.refetch()} />
          : !s ? <><div className="skeleton h-24" /><div className="skeleton h-72" /></>
          : s.total === 0 ? (
            <div className="panel">
              <Empty title="No documents yet" action={<><Link to="/upload" className={buttonClass('primary')}>Upload a PDF</Link>{sampleButton}</>}>
                Upload an invoice or receipt to see its data here.{local && ' Or load 13 synthetic samples to explore first.'}
              </Empty>
            </div>
          ) : <Loaded s={s} />}
      </div>
    </>
  );
}

function Loaded({ s }: { s: Stats }) {
  return (
    <>
      {s.demoCount > 0 && (
        <p className="text-soft">
          {s.demoCount === s.total ? 'All figures come from synthetic demo documents.'
            : `Figures include ${s.demoCount} synthetic demo ${s.demoCount === 1 ? 'document' : 'documents'} out of ${s.total}.`}
        </p>
      )}
      <Figures s={s} />
      <div className="grid gap-6 xl:grid-cols-[1.6fr_1fr]">
        <Trend s={s} />
        <Mix s={s} />
      </div>
      <Recent s={s} />
      {s.truncated && <p className="text-soft">Figures cover the 2,000 most recent documents.</p>}
    </>
  );
}

/** One ruled strip, like the totals row of a ledger, instead of six separate cards. */
function Figures({ s }: { s: Stats }) {
  const figures: { label: string; value: string | number; to?: string; tone?: string }[] = [
    { label: 'Documents', value: s.total, to: '/documents' },
    { label: 'Completed', value: s.completed, to: '/documents?status=COMPLETED' },
    { label: 'Pending', value: s.pending },
    { label: 'Failed', value: s.failed, to: '/documents?status=FAILED', tone: s.failed ? 'text-bad' : '' },
    { label: 'Average duration', value: duration(s.averageProcessingMillis) },
    { label: 'Average confidence', value: percent(s.averageConfidence) },
  ];
  return (
    <dl className="panel grid grid-cols-2 gap-px overflow-hidden bg-line! sm:grid-cols-3 xl:grid-cols-6">
      {figures.map((f) => (
        <div key={f.label} className="relative bg-panel px-5 py-4">
          <dt className="text-soft">{f.to ? <Link to={f.to} className="after:absolute after:inset-0 hover:text-ink hover:underline">{f.label}</Link> : f.label}</dt>
          <dd className={`mt-1 text-2xl font-semibold tracking-tight tabular-nums ${f.tone ?? ''}`}>{f.value}</dd>
        </div>
      ))}
    </dl>
  );
}

function Trend({ s }: { s: Stats }) {
  const key = (color: string, label: string) => (
    <span className="flex items-center gap-1.5"><span className="size-2.5 rounded-sm" style={{ background: color }} />{label}</span>
  );
  return (
    <section className="panel p-5" aria-labelledby="trend">
      <div className="mb-4 flex flex-wrap items-baseline justify-between gap-2">
        <h2 id="trend" className="font-semibold">Documents processed, last 14 days</h2>
        <div className="flex gap-4 text-soft">{key('var(--c-carbon)', 'Completed')}{key('var(--c-bad-mark)', 'Failed')}</div>
      </div>
      <div className="h-56" aria-hidden>
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={s.trend} margin={{ top: 4, right: 0, bottom: 0, left: -24 }} barCategoryGap="30%">
            <CartesianGrid vertical={false} stroke="var(--c-line)" />
            <XAxis dataKey="date" tickFormatter={shortDay} tickLine={false} axisLine={{ stroke: 'var(--c-line)' }}
              tick={{ fill: 'var(--c-soft)', fontSize: 12 }} minTickGap={24} />
            <YAxis allowDecimals={false} tickLine={false} axisLine={false} tick={{ fill: 'var(--c-soft)', fontSize: 12 }} />
            <Tooltip cursor={{ fill: 'var(--c-sunken)' }} labelFormatter={(d) => shortDay(String(d))}
              contentStyle={{ background: 'var(--c-panel)', border: '1px solid var(--c-line)', borderRadius: 6, color: 'var(--c-ink)' }}
              itemStyle={{ color: 'var(--c-ink)' }} />
            <Bar dataKey="completed" name="Completed" stackId="d" fill="var(--c-carbon)" stroke="var(--c-panel)" maxBarSize={28} isAnimationActive={false} />
            <Bar dataKey="failed" name="Failed" stackId="d" fill="var(--c-bad-mark)" stroke="var(--c-panel)" maxBarSize={28} radius={[4, 4, 0, 0]} isAnimationActive={false} />
          </BarChart>
        </ResponsiveContainer>
      </div>
      <details className="mt-3 text-soft">
        <summary>Show as table</summary>
        <table className="mt-2 w-full tabular-nums">
          <thead><tr className="text-left"><th>Day (UTC)</th><th>Completed</th><th>Failed</th></tr></thead>
          <tbody>{s.trend.map((d) => <tr key={d.date}><td>{shortDay(d.date)}</td><td>{d.completed}</td><td>{d.failed}</td></tr>)}</tbody>
        </table>
      </details>
    </section>
  );
}

function Mix({ s }: { s: Stats }) {
  const rows = (Object.keys(TYPE_LABEL) as DocumentType[]).map((t) => ({ t, n: s.byType[t] ?? 0 }));
  const max = Math.max(1, ...rows.map((r) => r.n));
  return (
    <section className="panel flex flex-col p-5" aria-labelledby="mix">
      <h2 id="mix" className="mb-4 font-semibold">Document types</h2>
      <ul className="space-y-4">
        {rows.map(({ t, n }) => (
          <li key={t}>
            <Link to={`/documents?type=${t}`} className="group block">
              <span className="flex items-center gap-2"><Sheet type={t} size={16} /><span className="flex-1 group-hover:underline">{TYPE_LABEL[t]}</span><span className="tabular-nums">{n}</span></span>
              <span className="mt-1.5 block h-1.5 rounded-full bg-sunken"><span className="block h-full rounded-full bg-carbon" style={{ width: `${(n / max) * 100}%` }} /></span>
            </Link>
          </li>
        ))}
      </ul>
      <p className="mt-auto pt-5 text-soft">
        {s.needsReview === 0 ? 'No completed documents have review warnings.'
          : `${s.needsReview} completed ${s.needsReview === 1 ? 'document has' : 'documents have'} warnings to review.`}
      </p>
    </section>
  );
}

function Recent({ s }: { s: Stats }) {
  return (
    <section className="panel" aria-labelledby="recent">
      <div className="flex items-center justify-between px-5 py-4">
        <h2 id="recent" className="font-semibold">Recent activity</h2>
        <Link to="/documents" className="font-medium text-carbon-strong hover:underline">All documents</Link>
      </div>
      <ul className="divide-y divide-line border-t border-line">
        {s.recent.map((d) => (
          <li key={d.id}>
            <Link to={`/documents/${d.id}`} className="grid grid-cols-[auto_1fr_auto] items-center gap-3 px-5 py-3 hover:bg-sunken sm:grid-cols-[auto_1fr_9rem_10rem]">
              <Sheet type={d.type} />
              <span className="min-w-0">
                <span className="flex items-center gap-2"><span className="truncate font-medium">{d.filename}</span>{d.demo && <DemoTag />}</span>
                <span className="block truncate text-soft">{d.errorMessage ?? d.vendorName ?? TYPE_LABEL[d.type]}</span>
              </span>
              <StatusLabel status={d.status} />
              <span className="hidden text-right text-soft sm:block">{when(d.updatedAt)}</span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
