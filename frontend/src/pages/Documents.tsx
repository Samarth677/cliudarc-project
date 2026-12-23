import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowDown, ArrowUp, ChevronLeft, ChevronRight, RotateCw, Search, Trash2, TriangleAlert, Upload } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { ConfirmDelete } from '../components/ConfirmDelete';
import { Confidence, DemoTag, Empty, LoadError, Notice, PageHeader, StatusLabel, TypeLabel, Button, buttonClass } from '../components/ui';
import { api } from '../lib/api';
import { STATUS_LABEL, TYPE_LABEL, duration, isActive, when } from '../lib/format';
import { type DocumentSummary, type DocumentType, STATUSES } from '../lib/types';

const PAGE_SIZE = 10;
const COLUMNS = [
  { key: 'filename', label: 'Document' }, { key: 'type', label: 'Type' }, { key: 'createdAt', label: 'Uploaded' },
  { key: 'status', label: 'Status' }, { key: 'processingMillis', label: 'Duration' }, { key: 'confidence', label: 'Confidence' },
];

export function Documents() {
  const [params, setParams] = useSearchParams();
  const client = useQueryClient();
  const [deleting, setDeleting] = useState<DocumentSummary | null>(null);
  const urlSearch = params.get('search') ?? '';
  const [search, setSearch] = useState(urlSearch);
  const sort = params.get('sort') ?? 'createdAt';
  const order = params.get('order') ?? 'desc';
  const page = Math.max(1, Number(params.get('page')) || 1);

  /** Filters live in the address bar, so a filtered view can be bookmarked and Back works. */
  const set = (changes: Record<string, string>) => setParams((prev) => {
    const next = new URLSearchParams(prev);
    if (!('page' in changes)) next.delete('page');
    Object.entries(changes).forEach(([k, v]) => (v ? next.set(k, v) : next.delete(k)));
    return next;
  }, { replace: true });

  useEffect(() => {
    if (search === urlSearch) return;
    const t = setTimeout(() => set({ search }), 250);
    return () => clearTimeout(t);
  });

  const query = new URLSearchParams({ sort, order, page: String(page), pageSize: String(PAGE_SIZE) });
  for (const k of ['search', 'status', 'type']) if (params.get(k)) query.set(k, params.get(k)!);
  const docs = useQuery({
    queryKey: ['documents', query.toString()], queryFn: () => api.list(query), placeholderData: keepPreviousData,
    refetchInterval: (q) => (q.state.data?.items.some((d) => isActive(d.status)) ? 1000 : false),
  });
  const retry = useMutation({ mutationFn: api.retry, onSettled: () => client.invalidateQueries() });

  const filtered = !!(urlSearch || params.get('status') || params.get('type'));
  const data = docs.data;
  const pages = data ? Math.max(1, Math.ceil(data.total / PAGE_SIZE)) : 1;

  const actions = (d: DocumentSummary) => (
    <span className="flex justify-end">
      {d.status === 'FAILED' && (
        <button type="button" className="rounded p-2 text-soft hover:bg-sunken hover:text-ink" aria-label={`Retry ${d.filename}`} title="Retry" onClick={() => retry.mutate(d.id)}><RotateCw size={16} /></button>
      )}
      <button type="button" className="rounded p-2 text-soft hover:bg-sunken hover:text-bad" aria-label={`Delete ${d.filename}`} title="Delete" onClick={() => setDeleting(d)}><Trash2 size={16} /></button>
    </span>
  );

  return (
    <>
      <PageHeader title="Documents"><Link to="/upload" className={buttonClass('primary')}><Upload size={16} aria-hidden />Upload document</Link></PageHeader>
      <div className="mb-4 flex flex-wrap gap-2">
        <div className="relative min-w-56 flex-1 sm:max-w-xs">
          <Search size={16} className="pointer-events-none absolute top-2.5 left-3 text-soft" aria-hidden />
          <input type="search" value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Search name or vendor" aria-label="Search name or vendor" className="field pl-9!" />
        </div>
        <select aria-label="Status" className="field w-auto!" value={params.get('status') ?? ''} onChange={(e) => set({ status: e.target.value })}>
          <option value="">All statuses</option>
          {STATUSES.map((s) => <option key={s} value={s}>{STATUS_LABEL[s]}</option>)}
        </select>
        <select aria-label="Type" className="field w-auto!" value={params.get('type') ?? ''} onChange={(e) => set({ type: e.target.value })}>
          <option value="">All types</option>
          {(Object.keys(TYPE_LABEL) as DocumentType[]).map((t) => <option key={t} value={t}>{TYPE_LABEL[t]}</option>)}
        </select>
        {filtered && <Button variant="quiet" onClick={() => { setSearch(''); set({ search: '', status: '', type: '' }); }}>Clear filters</Button>}
      </div>
      {retry.error && <div className="mb-4"><Notice tone="bad" title="Retry failed">{retry.error.message}</Notice></div>}
      {docs.error ? <LoadError error={docs.error} retry={() => docs.refetch()} /> : (
        <div className="panel overflow-hidden">
          {!data ? <div className="space-y-3 p-5">{Array.from({ length: 6 }, (_, i) => <div key={i} className="skeleton h-9" />)}</div>
            : data.total === 0 ? (filtered
              ? <Empty title="No matching documents">Try a shorter search, or clear the filters.</Empty>
              : <Empty title="No documents yet" action={<Link to="/upload" className={buttonClass('primary')}>Upload a PDF</Link>}>Uploaded documents appear here with their status and confidence.</Empty>)
            : <>
              <table className="hidden w-full md:table">
                <thead className="border-b border-line text-left text-soft">
                  <tr>
                    {COLUMNS.map((c) => (
                      <th key={c.key} className="px-4 py-3 font-medium" aria-sort={sort === c.key ? (order === 'asc' ? 'ascending' : 'descending') : 'none'}>
                        <button type="button" className="inline-flex items-center gap-1 whitespace-nowrap hover:text-ink"
                          onClick={() => set({ sort: c.key, order: sort === c.key && order === 'desc' ? 'asc' : 'desc' })}>
                          {c.label}{sort === c.key && (order === 'asc' ? <ArrowUp size={14} aria-hidden /> : <ArrowDown size={14} aria-hidden />)}
                        </button>
                      </th>
                    ))}
                    <th className="px-4 py-3"><span className="sr-only">Actions</span></th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-line">
                  {data.items.map((d) => (
                    <tr key={d.id} className="hover:bg-canvas">
                      <td className="max-w-80 px-4 py-3">
                        <span className="flex items-center gap-2"><Link to={`/documents/${d.id}`} className="truncate font-medium hover:underline">{d.filename}</Link>{d.demo && <DemoTag />}<Warnings n={d.warningCount} /></span>
                        <span className="block truncate text-soft">{d.errorMessage ?? d.vendorName ?? '\u00a0'}</span>
                      </td>
                      <td className="px-4 py-3"><TypeLabel type={d.type} /></td>
                      <td className="px-4 py-3 whitespace-nowrap text-soft">{when(d.createdAt)}</td>
                      <td className="px-4 py-3"><StatusLabel status={d.status} /></td>
                      <td className="px-4 py-3 whitespace-nowrap tabular-nums">{duration(d.processingMillis)}</td>
                      <td className="px-4 py-3"><Confidence value={d.confidence} /></td>
                      <td className="px-2 py-3">{actions(d)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <ul className="divide-y divide-line md:hidden">
                {data.items.map((d) => (
                  <li key={d.id} className="flex items-start gap-2 p-4">
                    <div className="min-w-0 flex-1 space-y-1.5">
                      <span className="flex items-center gap-2"><Link to={`/documents/${d.id}`} className="truncate font-medium">{d.filename}</Link>{d.demo && <DemoTag />}<Warnings n={d.warningCount} /></span>
                      <span className="flex flex-wrap gap-x-4 gap-y-1"><StatusLabel status={d.status} /><Confidence value={d.confidence} /></span>
                      <span className="block text-soft">{TYPE_LABEL[d.type]}, {when(d.createdAt)}</span>
                    </div>
                    {actions(d)}
                  </li>
                ))}
              </ul>
              <div className="flex items-center justify-between border-t border-line px-4 py-3 text-soft">
                <span>{(page - 1) * PAGE_SIZE + 1} to {Math.min(page * PAGE_SIZE, data.total)} of {data.total}{data.truncated && ' (newest 2,000 only)'}</span>
                <span className="flex gap-1">
                  <Button disabled={page <= 1} aria-label="Previous page" onClick={() => set({ page: String(page - 1) })}><ChevronLeft size={16} /></Button>
                  <Button disabled={page >= pages} aria-label="Next page" onClick={() => set({ page: String(page + 1) })}><ChevronRight size={16} /></Button>
                </span>
              </div>
            </>}
        </div>
      )}
      {deleting && <ConfirmDelete id={deleting.id} filename={deleting.filename} close={() => setDeleting(null)} />}
    </>
  );
}

function Warnings({ n }: { n: number }) {
  return n === 0 ? null : <span title={`${n} to review`} className="inline-flex items-center gap-1 text-warn"><TriangleAlert size={14} aria-hidden />{n}<span className="sr-only"> warnings</span></span>;
}
