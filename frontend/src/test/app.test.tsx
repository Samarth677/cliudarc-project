import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { Progress } from '../components/Progress';
import { ApiError, api } from '../lib/api';
import { duration, fileSize, percent, shortDay } from '../lib/format';
import { validateFile } from '../lib/validateFile';
import { Documents } from '../pages/Documents';
import { UploadPage } from '../pages/Upload';
import { config, record, show, summary } from './helpers';

vi.mock('../components/PdfPreview', () => ({ PdfPreview: () => null }));
const { Results } = await import('../pages/DocumentDetails');

const pdf = (name = 'a.pdf', body = '%PDF-1.7 hello') => new File([body], name, { type: 'application/pdf' });

describe('formatting', () => {
  it('never shows a number for a missing value', () => {
    expect([duration(null), percent(null)]).toEqual(['n/a', 'n/a']);
    expect([duration(0), duration(1500), duration(61_000)]).toEqual(['0 ms', '1.5 s', '1 min 1 s']);
    expect(fileSize(1536)).toBe('1.5 KB');
    expect(shortDay('2026-03-01')).toMatch(/1/);
  });
});

describe('file validation', () => {
  it.each([
    [pdf(), null], [pdf('a.txt'), /Only PDF/], [pdf('a.pdf', ''), /empty/],
    [pdf('a.pdf', '%PDF-' + 'x'.repeat(2000)), /limit/], [pdf('a.pdf', '<html>'), /does not contain PDF/],
  ])('checks %o', async (file, expected) => {
    const result = await validateFile(file, 1000);
    if (expected) expect(result).toMatch(expected);
    else expect(result).toBeNull();
  });
});

describe('upload page', () => {
  it('uploads with the chosen type and follows the document until it completes', async () => {
    vi.spyOn(api, 'config').mockResolvedValue(config);
    const upload = vi.spyOn(api, 'upload').mockResolvedValue(record({ status: 'PENDING_UPLOAD' }));
    vi.spyOn(api, 'status')
      .mockResolvedValueOnce({ id: 'a', status: 'EXTRACTING', terminal: false, attempt: 1, error: null, timeline: [], processingMillis: null })
      .mockResolvedValue({ id: 'a', status: 'COMPLETED', terminal: true, attempt: 1, error: null, timeline: [], processingMillis: 84 });
    show(<UploadPage />);
    await userEvent.click(screen.getByRole('radio', { name: /Receipt/ }));
    await userEvent.upload(screen.getByLabelText('PDF files'), pdf());
    expect(await screen.findByRole('link', { name: 'Review' }, { timeout: 3000 })).toHaveAttribute('href', '/documents/a');
    expect(screen.getByText(/processed in 84 ms/)).toBeInTheDocument();
    expect(upload.mock.calls[0]![1]).toBe('RECEIPT');
  });

  it('refuses a bad file without calling the API, and offers another try after a network error', async () => {
    vi.spyOn(api, 'config').mockResolvedValue(config);
    const upload = vi.spyOn(api, 'upload').mockRejectedValue(new ApiError('Connection dropped', 0, 'X'));
    show(<UploadPage />);
    await userEvent.upload(screen.getByLabelText('PDF files'), pdf('fake.pdf', 'nope'));
    expect(await screen.findByText(/does not contain PDF data/)).toBeInTheDocument();
    expect(upload).not.toHaveBeenCalled();
    await userEvent.upload(screen.getByLabelText('PDF files'), pdf());
    expect(await screen.findByText('Connection dropped')).toBeInTheDocument();
  });
});

describe('documents table', () => {
  it('sends search, filter and sort to the API', async () => {
    const list = vi.spyOn(api, 'list').mockResolvedValue({ items: [summary()], page: 1, pageSize: 10, total: 1, truncated: false });
    show(<Documents />);
    await screen.findAllByText('a.pdf');
    await userEvent.selectOptions(screen.getByLabelText('Status'), 'FAILED');
    await userEvent.type(screen.getByLabelText('Search name or vendor'), 'acme');
    await userEvent.click(screen.getByRole('button', { name: 'Confidence' }));
    await waitFor(() => {
      const last = list.mock.calls.at(-1)![0];
      expect([last.get('status'), last.get('search'), last.get('sort'), last.get('order')]).toEqual(['FAILED', 'acme', 'confidence', 'desc']);
    });
  });

  it('asks before deleting', async () => {
    vi.spyOn(api, 'list').mockResolvedValue({ items: [summary()], page: 1, pageSize: 10, total: 1, truncated: false });
    const remove = vi.spyOn(api, 'remove').mockResolvedValue(undefined);
    show(<Documents />);
    await userEvent.click((await screen.findAllByRole('button', { name: 'Delete a.pdf' }))[0]!);
    expect(remove).not.toHaveBeenCalled();
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete' }));
    expect(remove).toHaveBeenCalledWith('a');
  });

  it('explains an empty search', async () => {
    vi.spyOn(api, 'list').mockResolvedValue({ items: [], page: 1, pageSize: 10, total: 0, truncated: false });
    show(<Documents />, '/?search=zzz');
    expect(await screen.findByText('No matching documents')).toBeInTheDocument();
  });
});

describe('reviewing results', () => {
  it('shows missing fields as not found and saves only what changed, with the version', async () => {
    const edit = vi.spyOn(api, 'edit').mockResolvedValue(record());
    show(<Results d={record()} />);
    expect(screen.getByLabelText('Due date')).toHaveAttribute('placeholder', 'Not found');
    expect(screen.getByText('Check this')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Save changes' })).not.toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Due date'), '2026-02-01');
    await userEvent.clear(screen.getByLabelText('Vendor'));
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }));
    expect(edit).toHaveBeenCalledWith('a', { version: 7, fields: { vendorName: null, dueDate: '2026-02-01' } });
  });

  it('keeps the edit on screen when saving fails, and can discard it', async () => {
    vi.spyOn(api, 'edit').mockRejectedValue(new ApiError('totalAmount must be a number', 400, 'VALIDATION_FAILED', 'totalAmount'));
    show(<Results d={record()} />);
    const total = screen.getByLabelText('Total amount');
    await userEvent.clear(total);
    await userEvent.type(total, 'abc');
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('must be a number');
    expect(total).toHaveValue('abc');
    expect(total).toBeInvalid();
    await userEvent.click(screen.getByRole('button', { name: 'Discard' }));
    expect(total).toHaveValue('10.00');
  });
});

describe('progress', () => {
  it('marks the stage where processing failed', () => {
    const at = '2026-01-01T00:00:00Z';
    show(<Progress status="FAILED" attempt={1} timeline={(['UPLOADED', 'QUEUED', 'PROCESSING', 'EXTRACTING', 'FAILED'] as const).map((status) => ({ status, at, attempt: 1, note: null }))} />);
    expect(screen.getByText(/failed/).parentElement).toHaveTextContent('Extracting failed');
  });
});
