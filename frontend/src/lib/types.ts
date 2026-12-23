export type DocumentType = 'INVOICE' | 'RECEIPT' | 'FINANCIAL' | 'GENERAL';

export const STATUSES = [
  'PENDING_UPLOAD', 'UPLOADED', 'QUEUED', 'PROCESSING', 'EXTRACTING', 'VALIDATING', 'COMPLETED', 'FAILED',
] as const;
export type DocumentStatus = (typeof STATUSES)[number];

export type FieldName =
  | 'vendorName' | 'customerName' | 'invoiceNumber' | 'invoiceDate' | 'dueDate'
  | 'subtotal' | 'tax' | 'totalAmount' | 'currency';

export interface FieldValue {
  value: string;
  confidence: number | null;
  source: 'EXTRACTED' | 'MANUAL';
}

export interface LineItem {
  description: string | null;
  quantity: string | null;
  unitPrice: string | null;
  amount: string | null;
  confidence: number | null;
}

export interface TimelineEvent {
  status: DocumentStatus;
  at: string;
  attempt: number;
  note: string | null;
}

export interface ProcessingError {
  code: string;
  message: string;
  retryable: boolean;
}

export interface DocumentStatusView {
  id: string;
  status: DocumentStatus;
  terminal: boolean;
  attempt: number;
  error: ProcessingError | null;
  timeline: TimelineEvent[];
  processingMillis: number | null;
}

export interface DocumentRecord {
  id: string;
  type: DocumentType;
  filename: string;
  sizeBytes: number;
  pageCount: number | null;
  status: DocumentStatus;
  fields: Partial<Record<FieldName, FieldValue>>;
  lineItems: LineItem[];
  keyValues: { key: string; value: string; confidence: number | null }[];
  warnings: { code: string; field: FieldName | null; message: string }[];
  confidence: number | null;
  confidenceMethod: 'RULE_SCORE' | 'TEXTRACT' | null;
  engine: string | null;
  error: ProcessingError | null;
  timeline: TimelineEvent[];
  attempt: number;
  version: number;
  demo: boolean;
  edited: boolean;
  createdAt: string;
  updatedAt: string;
  processingMillis: number | null;
  hasText: boolean;
}

export interface DocumentSummary {
  id: string;
  filename: string;
  type: DocumentType;
  status: DocumentStatus;
  sizeBytes: number;
  pageCount: number | null;
  confidence: number | null;
  processingMillis: number | null;
  vendorName: string | null;
  errorMessage: string | null;
  warningCount: number;
  demo: boolean;
  edited: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface DocumentPage {
  items: DocumentSummary[];
  page: number;
  pageSize: number;
  total: number;
  truncated: boolean;
}

export interface Stats {
  total: number;
  completed: number;
  pending: number;
  failed: number;
  averageProcessingMillis: number | null;
  averageConfidence: number | null;
  demoCount: number;
  needsReview: number;
  byType: Partial<Record<DocumentType, number>>;
  trend: { date: string; completed: number; failed: number }[];
  recent: DocumentSummary[];
  truncated: boolean;
}

export interface Config {
  runtime: {
    mode: 'local' | 'aws';
    version: string;
    engine: string;
    ocrAvailable: boolean;
    maxUploadBytes: number;
    maxPages: number;
    uploadUrlSeconds: number;
    integrations: { name: string; active: boolean; detail: string }[];
  };
  documentTypes: { id: DocumentType; label: string; structuredFields: boolean }[];
}

export interface Ticket {
  method: string;
  url: string;
  headers: Record<string, string>;
  expiresAt: string;
}
