import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import type { ReactNode } from 'react';
import { MemoryRouter } from 'react-router';
import type { Config, DocumentRecord, DocumentSummary } from '../lib/types';

export function show(ui: ReactNode, url = '/') {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={[url]}>{ui}</MemoryRouter></QueryClientProvider>);
}

export const config: Config = {
  runtime: { mode: 'local', version: '1', engine: 'e', ocrAvailable: false, maxUploadBytes: 1000, maxPages: 100, uploadUrlSeconds: 300, integrations: [] },
  documentTypes: [],
};

export const summary = (over: Partial<DocumentSummary> = {}): DocumentSummary => ({
  id: 'a', filename: 'a.pdf', type: 'INVOICE', status: 'COMPLETED', sizeBytes: 10, pageCount: 1, confidence: 0.9, processingMillis: 42,
  vendorName: 'Acme', errorMessage: null, warningCount: 0, demo: false, edited: false, createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z', ...over,
});

export const record = (over: Partial<DocumentRecord> = {}): DocumentRecord => ({
  id: 'a', type: 'INVOICE', filename: 'a.pdf', sizeBytes: 10, pageCount: 1, status: 'COMPLETED',
  fields: { vendorName: { value: 'Acme', confidence: 0.6, source: 'EXTRACTED' }, totalAmount: { value: '10.00', confidence: 0.95, source: 'EXTRACTED' } },
  lineItems: [{ description: 'Thing', quantity: '1', unitPrice: '10.00', amount: '10.00', confidence: 0.9 }], keyValues: [],
  warnings: [{ code: 'LOW_CONFIDENCE', field: 'vendorName', message: 'Check this' }], confidence: 0.8, confidenceMethod: 'RULE_SCORE', engine: 'e',
  error: null, timeline: [], attempt: 1, version: 7, demo: false, edited: false, createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z',
  processingMillis: 42, hasText: true, ...over,
});
