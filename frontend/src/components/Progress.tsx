import { Check, X } from 'lucide-react';
import { STATUS_LABEL } from '../lib/format';
import type { DocumentStatus, TimelineEvent } from '../lib/types';

const STAGES: DocumentStatus[] = ['UPLOADED', 'QUEUED', 'PROCESSING', 'EXTRACTING', 'VALIDATING', 'COMPLETED'];

/** The document's path through the pipeline. A failure is shown at the stage where it happened. */
export function Progress({ status, timeline, attempt }: { status: DocumentStatus; timeline: TimelineEvent[]; attempt: number }) {
  const seen = new Set(timeline.filter((e) => e.attempt === attempt || e.status === 'UPLOADED').map((e) => e.status));
  const failed = status === 'FAILED';
  const lastReached = STAGES.findLastIndex((s) => seen.has(s));
  return (
    <ol className="flex w-full" aria-label="Processing stages">
      {STAGES.map((stage, i) => {
        const broke = failed && i === Math.max(0, lastReached);
        const done = !broke && seen.has(stage) && (stage !== status || stage === 'COMPLETED');
        const current = stage === status;
        return (
          <li key={stage} aria-current={current ? 'step' : undefined} className="relative flex flex-1 flex-col items-center gap-1.5 text-center">
            {i > 0 && <span aria-hidden className={`absolute top-[9px] right-1/2 h-0.5 w-full ${done || current || broke ? 'bg-carbon' : 'bg-line'}`} />}
            <span aria-hidden className={`relative z-1 grid size-5 place-items-center rounded-full border-2 ${
              broke ? 'border-bad-mark bg-bad-mark text-white' : done ? 'border-carbon bg-carbon text-on-carbon'
              : current ? 'animate-pulse border-carbon bg-panel' : 'border-line bg-panel'}`}>
              {broke ? <X size={12} strokeWidth={3} /> : done && <Check size={12} strokeWidth={3} />}
            </span>
            <span className={`text-xs ${broke ? 'font-medium text-bad' : done || current ? 'text-ink' : 'text-soft'} ${current || broke ? '' : 'max-sm:sr-only'}`}>
              {STATUS_LABEL[stage]}{broke && <span className="sr-only"> failed</span>}
            </span>
          </li>
        );
      })}
    </ol>
  );
}
