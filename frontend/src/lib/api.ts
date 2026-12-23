import type { Config, DocumentPage, DocumentRecord, DocumentStatusView, DocumentType, Stats, Ticket } from './types';

const BASE = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '');
const TOKEN_KEY = 'cloudarc-access-token';

/** The AWS deployment asks for an access token. It is kept for this browser tab only. */
export const accessToken = {
  get: () => sessionStorage.getItem(TOKEN_KEY) ?? '',
  set: (v: string) => (v ? sessionStorage.setItem(TOKEN_KEY, v) : sessionStorage.removeItem(TOKEN_KEY)),
};

export class ApiError extends Error {
  constructor(message: string, readonly status: number, readonly code: string, readonly field: string | null = null) {
    super(message);
  }
}

async function request(path: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers);
  if (init.body) headers.set('Content-Type', 'application/json');
  if (accessToken.get()) headers.set('Authorization', accessToken.get());
  let res: Response;
  try {
    res = await fetch(BASE + path, { ...init, headers });
  } catch {
    throw new ApiError('Could not reach the CloudArc API. Check that the server is running.', 0, 'OFFLINE');
  }
  if (res.ok) return res;
  if (res.status === 401 || (res.status === 403 && BASE)) {
    throw new ApiError('The API refused access. Enter your access token in Settings.', res.status, 'ACCESS_DENIED');
  }
  const body = await res.json().catch(() => null);
  const e = body?.error;
  throw new ApiError(e?.message ?? `The server returned an error (${res.status}).`, res.status, e?.code ?? 'UNKNOWN', e?.field ?? null);
}

const json = async <T,>(path: string, init?: RequestInit) => (await request(path, init)).json() as Promise<T>;

export const api = {
  config: () => json<Config>('/api/config'),
  stats: () => json<Stats>('/api/dashboard/stats?days=14'),
  list: (params: URLSearchParams) => json<DocumentPage>(`/api/documents?${params}`),
  get: (id: string) => json<DocumentRecord>(`/api/documents/${id}`),
  status: (id: string) => json<DocumentStatusView>(`/api/documents/${id}/status`),
  text: (id: string) => json<{ text: string; truncated: boolean }>(`/api/documents/${id}/text`),
  retry: (id: string) => json<DocumentRecord>(`/api/documents/${id}/retry`, { method: 'POST' }),
  remove: async (id: string) => void (await request(`/api/documents/${id}`, { method: 'DELETE' })),
  edit: (id: string, body: unknown) =>
    json<DocumentRecord>(`/api/documents/${id}`, { method: 'PATCH', body: JSON.stringify(body) }),
  loadSamples: () => json<{ queued: number }>('/api/local/samples', { method: 'POST' }),

  async pdf(id: string): Promise<ArrayBuffer> {
    const ticket = await json<Ticket>(`/api/documents/${id}/content-url`);
    const res = await fetch(resolveUrl(ticket.url));
    if (!res.ok) throw new ApiError('The PDF could not be loaded.', res.status, 'PDF_UNAVAILABLE');
    return res.arrayBuffer();
  },

  /** Fetched rather than linked so that the access token goes along in AWS mode. */
  async download(id: string, format: 'json' | 'csv', filename: string) {
    const res = await request(`/api/documents/${id}/export?format=${format}`);
    const url = URL.createObjectURL(await res.blob());
    const a = document.createElement('a');
    a.href = url;
    a.download = `${filename.replace(/\.pdf$/i, '')}.${format}`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  },

  async upload(file: File, documentType: DocumentType, onProgress: (fraction: number) => void) {
    const created = await json<{ document: DocumentRecord; upload: Ticket }>('/api/documents/upload', {
      method: 'POST',
      body: JSON.stringify({
        filename: file.name, contentType: 'application/pdf', sizeBytes: file.size, documentType,
      }),
    });
    await send(created.upload, file, onProgress);
    return created.document;
  },
};

/** Local tickets are relative paths; S3 presigned URLs are absolute. */
function resolveUrl(url: string) {
  return url.startsWith('/') ? BASE + url : url;
}

/** XMLHttpRequest because fetch cannot report upload progress. */
function send(ticket: Ticket, file: File, onProgress: (fraction: number) => void) {
  return new Promise<void>((done, fail) => {
    const x = new XMLHttpRequest();
    x.open(ticket.method, resolveUrl(ticket.url));
    Object.entries(ticket.headers).forEach(([k, v]) => x.setRequestHeader(k, v));
    x.upload.onprogress = (e) => e.lengthComputable && onProgress(e.loaded / e.total);
    x.onload = () => (x.status < 300 ? done() : fail(new ApiError('Storage rejected the upload. Try again.', x.status, 'UPLOAD_REJECTED')));
    x.onerror = () => fail(new ApiError('The connection dropped during the upload. Try again.', 0, 'UPLOAD_FAILED'));
    x.send(file);
  });
}
