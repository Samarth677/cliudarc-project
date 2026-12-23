import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef } from 'react';
import { api } from '../lib/api';
import { Button } from './ui';

export function ConfirmDelete({ id, filename, close, deleted }: { id: string; filename: string; close: () => void; deleted?: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const client = useQueryClient();
  const remove = useMutation({
    mutationFn: () => api.remove(id),
    onSuccess: () => {
      close();
      deleted?.();
      void client.invalidateQueries({ queryKey: ['documents'] });
      void client.invalidateQueries({ queryKey: ['stats'] });
    },
  });
  useEffect(() => dialog.current?.showModal(), []);
  return (
    <dialog ref={dialog} onClose={close} aria-labelledby="delete-title" className="panel m-auto w-[min(26rem,calc(100%-2rem))] p-5 text-ink backdrop:bg-black/50">
      <h2 id="delete-title" className="text-base font-semibold">Delete this document?</h2>
      <p className="mt-2 break-words text-soft">{filename}, its extracted data and your edits will be removed. This cannot be undone.</p>
      {remove.error && <p role="alert" className="mt-3 text-bad">{remove.error.message}</p>}
      <div className="mt-5 flex justify-end gap-2">
        <Button onClick={close} autoFocus>Keep</Button>
        <Button variant="danger" disabled={remove.isPending} onClick={() => remove.mutate()}>Delete</Button>
      </div>
    </dialog>
  );
}
