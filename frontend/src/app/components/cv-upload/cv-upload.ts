import { Component, ElementRef, computed, inject, input, output, signal, viewChild } from '@angular/core';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/messages.en';
import { cvProblem, fileSize } from '../../shared/cv';

// Το βιογραφικό (PDF ως 5 MB): δείχνει το τρέχον αρχείο και βγάζει ό,τι διάλεξε ο χρήστης.
// Ο γονέας κάνει την κλήση (λογαριασμός) ή κρατά το αρχείο ως το τέλος (εγγραφή).
@Component({
  selector: 'app-cv-upload',
  imports: [TranslatePipe],
  templateUrl: './cv-upload.html',
  styleUrl: './cv-upload.css',
})
export class CvUpload {
  private readonly i18n = inject(I18nService);

  readonly fileName = input<string | null>(null);
  readonly sizeBytes = input<number | null>(null);
  readonly busy = input(false);
  readonly error = input<string | null>(null);
  // Στην εγγραφή το αρχείο δεν έχει ανέβει ακόμη: δεν κατεβαίνει.
  readonly downloadable = input(true);

  readonly chosen = output<File>();
  readonly removed = output<void>();
  readonly download = output<void>();

  protected readonly size = computed(() => {
    const bytes = this.sizeBytes();
    return bytes ? fileSize(bytes, this.i18n.lang()) : '';
  });
  protected readonly localError = signal<MessageKey | null>(null);
  private readonly fileInput = viewChild.required<ElementRef<HTMLInputElement>>('file');

  pick(): void {
    this.fileInput().nativeElement.click();
  }

  onFile(event: Event): void {
    const field = event.target as HTMLInputElement;
    const file = field.files?.[0] ?? null;
    field.value = '';
    if (!file) {
      return;
    }
    const problem = cvProblem(file);
    this.localError.set(problem);
    if (!problem) {
      this.chosen.emit(file);
    }
  }

  remove(): void {
    this.localError.set(null);
    this.removed.emit();
  }
}
