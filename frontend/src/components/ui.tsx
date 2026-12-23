import { AlertTriangle, CheckCircle2, CircleDashed, Loader2, XCircle } from 'lucide-react';
import type { ButtonHTMLAttributes, ReactNode } from 'react';
import { STATUS_LABEL, TYPE_LABEL, isActive, percent } from '../lib/format';
import type { DocumentStatus, DocumentType } from '../lib/types';

type Variant = 'primary' | 'secondary' | 'quiet' | 'danger';
const VARIANTS: Record<Variant, string> = {
  primary: 'bg-carbon text-on-carbon hover:bg-carbon-strong border-transparent',
  secondary: 'bg-panel text-ink border-line hover:border-soft',
  quiet: 'bg-transparent text-soft border-transparent hover:text-ink hover:bg-sunken',
  danger: 'bg-bad-mark text-white border-transparent hover:opacity-90 dark:text-[#1a0b0a]',
};

export function buttonClass(variant: Variant = 'secondary') {
  return `inline-flex min-h-9 items-center justify-center gap-2 rounded-md border px-3 font-medium whitespace-nowrap transition-colors disabled:opacity-50 ${VARIANTS[variant]}`;
}

export function Button({ variant, className = '', ...rest }: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant }) {
  return <button type="button" className={`${buttonClass(variant)} ${className}`} {...rest} />;
}

export function PageHeader({ title, children, note }: { title: string; note?: ReactNode; children?: ReactNode }) {
  return (
    <header className="mb-6 flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
      <div className="min-w-0">
        <h1 className="text-xl font-semibold tracking-tight">{title}</h1>
        {note && <p className="mt-1 max-w-[70ch] text-soft">{note}</p>}
      </div>
      {children && <div className="flex flex-wrap gap-2">{children}</div>}
    </header>
  );
}

export function StatusLabel({ status }: { status: DocumentStatus }) {
  const [Icon, tone] =
    status === 'COMPLETED' ? [CheckCircle2, 'text-good'] as const
    : status === 'FAILED' ? [XCircle, 'text-bad'] as const
    : isActive(status) ? [Loader2, 'text-carbon-strong dark:text-carbon'] as const
    : [CircleDashed, 'text-soft'] as const;
  return (
    <span className={`inline-flex items-center gap-1.5 font-medium whitespace-nowrap ${tone}`}>
      <Icon size={15} aria-hidden className={isActive(status) ? 'animate-spin' : ''} />
      {STATUS_LABEL[status]}
    </span>
  );
}

/** A sheet from the carbon-copy pad. The colour repeats what the label already says. */
export function Sheet({ type, size = 18 }: { type: DocumentType; size?: number }) {
  return (
    <svg width={size * 0.8} height={size} viewBox="0 0 16 20" aria-hidden className="shrink-0">
      <path d="M1 2a1 1 0 0 1 1-1h8l5 5v12a1 1 0 0 1-1 1H2a1 1 0 0 1-1-1z" fill={`var(--sheet-${type.toLowerCase()})`} />
      <path d="M10 1v5h5" fill="none" stroke="#182036" strokeOpacity=".35" />
      <path d="M4 10h8M4 13h8M4 16h5" stroke="#182036" strokeOpacity=".45" />
    </svg>
  );
}

export function TypeLabel({ type }: { type: DocumentType }) {
  return <span className="inline-flex items-center gap-2 whitespace-nowrap"><Sheet type={type} size={16} />{TYPE_LABEL[type]}</span>;
}

export function DemoTag() {
  return <span className="rounded border border-line px-1.5 text-xs text-soft" title="Synthetic sample, not a real document">Demo</span>;
}

/** The bar is a reading aid; the number carries the information. */
export function Confidence({ value }: { value: number | null }) {
  if (value == null) return <span className="text-soft">n/a</span>;
  const low = value < 0.75;
  return (
    <span className="inline-flex items-center gap-2 tabular-nums" title={low ? 'Low: check this value' : undefined}>
      <span className="h-1.5 w-10 overflow-hidden rounded-full bg-sunken" aria-hidden>
        <span className={`block h-full ${low ? 'bg-warn' : 'bg-carbon'}`} style={{ width: `${value * 100}%` }} />
      </span>
      {percent(value)}
      {low && <AlertTriangle size={13} className="text-warn" aria-label="Low confidence" />}
    </span>
  );
}

export function Notice({ tone, title, children, action }: {
  tone: 'bad' | 'warn' | 'info'; title: string; children?: ReactNode; action?: ReactNode;
}) {
  const style = { bad: 'bg-bad-wash text-bad', warn: 'bg-warn-wash text-warn', info: 'bg-carbon-wash text-carbon-strong' }[tone];
  return (
    <div role={tone === 'bad' ? 'alert' : 'status'} className={`flex flex-wrap items-center justify-between gap-3 rounded-lg px-4 py-3 ${style}`}>
      <div className="min-w-0 flex-1 basis-64">
        <p className="font-semibold">{title}</p>
        {children && <div className="mt-0.5 text-ink">{children}</div>}
      </div>
      {action}
    </div>
  );
}

export function LoadError({ error, retry }: { error: Error; retry: () => void }) {
  return <Notice tone="bad" title="This page could not load" action={<Button onClick={retry}>Try again</Button>}>{error.message}</Notice>;
}

export function Empty({ title, children, action }: { title: string; children: ReactNode; action?: ReactNode }) {
  return (
    <div className="flex flex-col items-center px-6 py-14 text-center">
      <div className="mb-5 flex -space-x-2" aria-hidden>
        {(['GENERAL', 'RECEIPT', 'INVOICE'] as const).map((t, i) => (
          <span key={t} style={{ transform: `rotate(${(i - 1) * 8}deg)` }}><Sheet type={t} size={44} /></span>
        ))}
      </div>
      <h2 className="text-base font-semibold">{title}</h2>
      <p className="mt-1 max-w-[46ch] text-soft">{children}</p>
      {action && <div className="mt-5 flex flex-wrap justify-center gap-2">{action}</div>}
    </div>
  );
}
