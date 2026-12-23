import { useQuery } from '@tanstack/react-query';
import { ChevronLeft, ChevronRight, ZoomIn, ZoomOut } from 'lucide-react';
import { GlobalWorkerOptions, type PDFDocumentProxy, getDocument } from 'pdfjs-dist';
import workerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import { useEffect, useRef, useState } from 'react';
import { api } from '../lib/api';

GlobalWorkerOptions.workerSrc = workerUrl;
const ASSETS = `${import.meta.env.BASE_URL}pdfjs/`;

export function PdfPreview({ id, filename }: { id: string; filename: string }) {
  const bytes = useQuery({ queryKey: ['pdf', id], queryFn: () => api.pdf(id), staleTime: Infinity, gcTime: 60_000 });
  const [pdf, setPdf] = useState<PDFDocumentProxy | null>(null);
  const [error, setError] = useState(false);
  const [page, setPage] = useState(1);
  const [zoom, setZoom] = useState(1);
  const [width, setWidth] = useState(0);
  const frame = useRef<HTMLDivElement>(null);
  const canvas = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    if (!bytes.data) return;
    // pdf.js takes ownership of the buffer, so it gets a copy and the cached one stays usable.
    const task = getDocument({ data: bytes.data.slice(0), standardFontDataUrl: `${ASSETS}standard_fonts/`, wasmUrl: `${ASSETS}wasm/` });
    let live = true;
    task.promise.then((p) => live && setPdf(p), () => live && setError(true));
    return () => {
      live = false;
      void task.destroy();
    };
  }, [bytes.data]);

  useEffect(() => {
    if (!frame.current) return;
    const o = new ResizeObserver(([e]) => setWidth(Math.floor(e!.contentRect.width)));
    o.observe(frame.current);
    return () => o.disconnect();
  }, []);

  useEffect(() => {
    if (!pdf || !width || !canvas.current) return;
    const target = canvas.current;
    let cancel = () => {};
    let live = true;
    void pdf.getPage(page).then((p) => {
      if (!live) return;
      const fit = Math.min(width, 900) / p.getViewport({ scale: 1 }).width;
      const ratio = Math.min(window.devicePixelRatio || 1, 2);
      const viewport = p.getViewport({ scale: Math.min(fit, 2) * zoom * ratio });
      target.width = viewport.width;
      target.height = viewport.height;
      target.style.width = `${viewport.width / ratio}px`;
      const task = p.render({ canvas: target, viewport });
      cancel = () => task.cancel();
      task.promise.catch(() => { /* Cancelled by a newer render. */ });
    });
    return () => {
      live = false;
      cancel();
    };
  }, [pdf, page, zoom, width]);

  const tool = 'rounded p-2 text-soft hover:bg-sunken hover:text-ink disabled:opacity-40';
  const problem = bytes.error?.message ?? (error ? 'This file cannot be displayed.' : null);
  return (
    <section aria-label="PDF preview" className="panel flex min-h-0 flex-col overflow-hidden">
      <div className="flex items-center justify-between border-b border-line px-2 py-1">
        <span className="flex items-center">
          <button type="button" className={tool} aria-label="Previous page" disabled={page <= 1} onClick={() => setPage(page - 1)}><ChevronLeft size={16} /></button>
          <span className="px-1 text-soft tabular-nums">Page {page} of {pdf?.numPages ?? 1}</span>
          <button type="button" className={tool} aria-label="Next page" disabled={!pdf || page >= pdf.numPages} onClick={() => setPage(page + 1)}><ChevronRight size={16} /></button>
        </span>
        <span className="flex items-center">
          <button type="button" className={tool} aria-label="Zoom out" disabled={zoom <= 0.5} onClick={() => setZoom(zoom - 0.25)}><ZoomOut size={16} /></button>
          <span className="w-11 text-center text-soft tabular-nums">{zoom * 100}%</span>
          <button type="button" className={tool} aria-label="Zoom in" disabled={zoom >= 3} onClick={() => setZoom(zoom + 0.25)}><ZoomIn size={16} /></button>
        </span>
      </div>
      <div className="min-h-0 flex-1 overflow-auto bg-sunken p-4">
        <div ref={frame}>
          {problem ? <p role="alert" className="py-16 text-center text-soft">{problem}</p> : <>
            {!pdf && <div className="skeleton mx-auto aspect-[8.5/11] w-full" />}
            <canvas ref={canvas} role="img" aria-label={`Page ${page} of ${filename}`} className={`mx-auto max-w-none bg-white ${pdf ? '' : 'hidden'}`} />
          </>}
        </div>
      </div>
    </section>
  );
}
