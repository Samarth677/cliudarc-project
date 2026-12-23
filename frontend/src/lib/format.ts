import type { DocumentStatus, DocumentType, FieldName } from './types';

export const TYPE_LABEL: Record<DocumentType, string> = {
  INVOICE: 'Invoice', RECEIPT: 'Receipt', FINANCIAL: 'Financial document', GENERAL: 'General PDF',
};

export const STATUS_LABEL: Record<DocumentStatus, string> = {
  PENDING_UPLOAD: 'Awaiting upload', UPLOADED: 'Uploaded', QUEUED: 'Queued', PROCESSING: 'Processing',
  EXTRACTING: 'Extracting', VALIDATING: 'Validating', COMPLETED: 'Completed', FAILED: 'Failed',
};

export const FIELDS: { name: FieldName; label: string; hint?: string; numeric?: boolean }[] = [
  { name: 'vendorName', label: 'Vendor' },
  { name: 'customerName', label: 'Customer' },
  { name: 'invoiceNumber', label: 'Invoice number' },
  { name: 'currency', label: 'Currency', hint: 'USD' },
  { name: 'invoiceDate', label: 'Invoice date', hint: 'YYYY-MM-DD' },
  { name: 'dueDate', label: 'Due date', hint: 'YYYY-MM-DD' },
  { name: 'subtotal', label: 'Subtotal', numeric: true },
  { name: 'tax', label: 'Tax', numeric: true },
  { name: 'totalAmount', label: 'Total amount', numeric: true },
];

export const isActive = (s: DocumentStatus) => s !== 'COMPLETED' && s !== 'FAILED' && s !== 'PENDING_UPLOAD';

export function duration(ms: number | null | undefined) {
  if (ms == null) return 'n/a';
  if (ms < 1000) return `${ms} ms`;
  if (ms < 60_000) return `${(ms / 1000).toFixed(1)} s`;
  return `${Math.floor(ms / 60_000)} min ${Math.round((ms % 60_000) / 1000)} s`;
}

export function fileSize(bytes: number) {
  if (bytes < 1024) return `${bytes} B`;
  return bytes < 1024 * 1024 ? `${(bytes / 1024).toFixed(1)} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}

export const percent = (v: number | null | undefined) => (v == null ? 'n/a' : `${Math.round(v * 100)}%`);

const dateTime = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
export const when = (iso: string) => dateTime.format(new Date(iso));

const clock = new Intl.DateTimeFormat(undefined, {
  hour: '2-digit', minute: '2-digit', second: '2-digit', fractionalSecondDigits: 3,
});
export const preciseTime = (iso: string) => clock.format(new Date(iso));

/** Chart dates are UTC calendar days, so they must not shift with the viewer's time zone. */
export const shortDay = (iso: string) =>
  new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', timeZone: 'UTC' }).format(new Date(`${iso}T00:00:00Z`));
