import { Component, ElementRef, afterNextRender, input, output, viewChild } from '@angular/core';
import { SafeResourceUrl } from '@angular/platform-browser';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';

export interface FilePreviewItem {
  name: string;
  url: string;
  // μόνο για PDF: το blob URL, εγκεκριμένο για iframe
  frame: SafeResourceUrl | null;
}

// Ένα PDF ή μια εικόνα σε όλη την οθόνη· κλείνει με Escape ή με κλικ έξω.
@Component({
  selector: 'app-file-preview',
  imports: [TranslatePipe],
  templateUrl: './file-preview.html',
  styleUrl: './file-preview.css',
  host: { '(document:keydown.escape)': 'closed.emit()' },
})
export class FilePreview {
  readonly file = input.required<FilePreviewItem>();
  readonly closed = output<void>();
  readonly download = output<void>();

  private readonly closeButton = viewChild.required<ElementRef<HTMLButtonElement>>('closeBtn');

  constructor() {
    afterNextRender(() => this.closeButton().nativeElement.focus());
  }
}
