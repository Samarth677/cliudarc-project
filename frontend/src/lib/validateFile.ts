import { fileSize } from './format';

/** Checks a file before upload. The server repeats these checks, so this exists for quick feedback only. */
export async function validateFile(file: File, maxBytes: number): Promise<string | null> {
  if (!/\.pdf$/i.test(file.name)) return 'Only PDF files are supported.';
  if (file.size === 0) return 'This file is empty.';
  if (file.size > maxBytes) return `This file is ${fileSize(file.size)}. The limit is ${fileSize(maxBytes)}.`;
  const head = new TextDecoder('latin1').decode(await file.slice(0, 1024).arrayBuffer());
  return head.includes('%PDF-') ? null : 'This file is named .pdf but does not contain PDF data.';
}
