import { useQuery, useQueryClient } from '@tanstack/react-query';
import { type FormEvent, type ReactNode, useState } from 'react';
import { Button, LoadError, PageHeader, TypeLabel } from '../components/ui';
import { accessToken, api } from '../lib/api';
import { fileSize } from '../lib/format';

export function Settings() {
  const config = useQuery({ queryKey: ['config'], queryFn: api.config, staleTime: Infinity });
  const r = config.data?.runtime;
  return (
    <div className="max-w-4xl">
      <PageHeader title="Settings" note="These values come from the running server. Credentials are never sent to the browser." />
      {config.error ? <div className="mb-6"><LoadError error={config.error} retry={() => config.refetch()} /></div> : !r && <div className="skeleton h-96" />}
      {(r?.mode === 'aws' || import.meta.env.VITE_API_BASE_URL) && <Token />}
      {r && config.data && (
        <div className="divide-y divide-line">
          <Section title="Operating mode">
            <p className="font-medium">{r.mode === 'local' ? 'Local' : 'AWS'}</p>
            <p className="mt-1 max-w-[60ch] text-soft">
              {r.mode === 'local'
                ? 'Everything runs on this computer. No AWS account is used and no document leaves it. To use AWS mode, deploy the stack and point the web app at its API; the README has the steps.'
                : 'Requests go to the deployed AWS stack.'}
            </p>
          </Section>
          <Section title="AWS services">
            <ul className="space-y-3">
              {r.integrations.map((i) => (
                <li key={i.name} className="grid gap-x-4 sm:grid-cols-[11rem_6rem_1fr]">
                  <span className="font-medium">{i.name}</span>
                  <span className={i.active ? 'text-good' : 'text-soft'}>{i.active ? 'In use' : 'Not in use'}</span>
                  <span className="text-soft">{i.detail}</span>
                </li>
              ))}
            </ul>
          </Section>
          <Section title="Document types">
            <ul className="space-y-3">
              {config.data.documentTypes.map((t) => (
                <li key={t.id} className="grid gap-x-4 sm:grid-cols-[11rem_1fr]">
                  <TypeLabel type={t.id} />
                  <span className="text-soft">{t.structuredFields ? 'Fields, line items and text' : t.id === 'FINANCIAL' ? 'Label and value pairs, and text' : 'Text only'}</span>
                </li>
              ))}
            </ul>
          </Section>
          <Section title="Configuration">
            <dl className="grid gap-x-4 gap-y-3 sm:grid-cols-[11rem_1fr]">
              {([['Version', r.version], ['Extraction engine', r.engine], ['OCR for scans', r.ocrAvailable ? 'Available' : 'Not available'],
                ['Largest file', fileSize(r.maxUploadBytes)], ['Most pages', r.maxPages], ['Upload links expire after', `${r.uploadUrlSeconds / 60} minutes`],
              ] as const).map(([k, v]) => <div key={k} className="contents"><dt className="text-soft">{k}</dt><dd>{v}</dd></div>)}
            </dl>
          </Section>
        </div>
      )}
    </div>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return <section className="grid gap-3 py-6 first:pt-0 md:grid-cols-[12rem_1fr]"><h2 className="font-semibold">{title}</h2><div>{children}</div></section>;
}

function Token() {
  const client = useQueryClient();
  const [value, setValue] = useState(accessToken.get());
  const save = (e: FormEvent) => {
    e.preventDefault();
    accessToken.set(value.trim());
    void client.resetQueries();
  };
  return (
    <form onSubmit={save} className="mb-6 flex flex-wrap items-end gap-2 border-b border-line pb-6">
      <div className="min-w-64 flex-1">
        <label htmlFor="token" className="mb-1 block font-medium">Access token</label>
        <input id="token" type="password" autoComplete="off" className="field" value={value} onChange={(e) => setValue(e.target.value)} />
        <p className="mt-1 text-soft">Kept in this browser tab until you close it.</p>
      </div>
      <Button type="submit" variant="primary" className="mb-6">Save token</Button>
    </form>
  );
}
