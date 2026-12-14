import { MessageKey } from '../core/i18n/messages.en';

export const MAX_CV_BYTES = 5 * 1024 * 1024;

export function cvProblem(file: File | null): MessageKey | null {
  if (!file) {
    return 'apply.chooseFile';
  }
  if (file.type !== 'application/pdf' && !file.name.toLowerCase().endsWith('.pdf')) {
    return 'apply.notPdf';
  }
  return file.size > MAX_CV_BYTES ? 'apply.tooLarge' : null;
}

/** «240 KB», «1,2 MB»: με τη μορφή αριθμών της γλώσσας. */
export function fileSize(bytes: number, lang: string): string {
  const number = new Intl.NumberFormat(lang === 'el' ? 'el-GR' : 'en-GB', { maximumFractionDigits: 1 });
  return bytes < 1024 * 1024 ? `${number.format(Math.max(1, Math.round(bytes / 1024)))} KB` : `${number.format(bytes / 1024 / 1024)} MB`;
}

/** Κατεβάζει ένα αρχείο που ήρθε από το API με το όνομα που είχε όταν ανέβηκε. */
export function saveFile(blob: Blob, name: string, document: Document): void {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
  URL.revokeObjectURL(url);
}
