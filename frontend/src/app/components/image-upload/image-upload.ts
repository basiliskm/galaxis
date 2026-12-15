import { Component, ElementRef, computed, input, output, signal, viewChild } from '@angular/core';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { MessageKey } from '../../core/i18n/messages.en';
import { IMAGE_TYPES, MAX_IMAGE_BYTES, imageUrl } from '../../shared/images';

// Η εικόνα ανεβαίνει μόλις διαλεχτεί· ο γονέας κάνει την κλήση και δίνει πίσω busy και error.
@Component({
  selector: 'app-image-upload',
  imports: [TranslatePipe],
  templateUrl: './image-upload.html',
  styleUrl: './image-upload.css',
})
export class ImageUpload {
  readonly label = input.required<MessageKey>();
  readonly image = input<string | null>(null);
  readonly initial = input('');
  // Τι δείχνεται όσο δεν υπάρχει εικόνα (ο αστροναύτης του λογαριασμού)· αλλιώς το αρχικό.
  readonly fallback = input<string | null>(null);
  readonly busy = input(false);
  readonly error = input<string | null>(null);
  // Το λογότυπο μένει ολόκληρο σε λευκό φόντο· το avatar γεμίζει τον κύκλο.
  readonly kind = input<'avatar' | 'logo'>('avatar');

  readonly chosen = output<File>();
  readonly removed = output<void>();

  protected readonly url = computed(() => imageUrl(this.image()));
  protected readonly shown = computed(() => this.url() ?? this.fallback());
  protected readonly accept = IMAGE_TYPES.join(',');
  protected readonly localError = signal<MessageKey | null>(null);
  private readonly fileInput = viewChild.required<ElementRef<HTMLInputElement>>('file');

  pick(): void {
    this.fileInput().nativeElement.click();
  }

  onFile(event: Event): void {
    const field = event.target as HTMLInputElement;
    const file = field.files?.[0];
    field.value = '';
    if (!file) {
      return;
    }
    if (!IMAGE_TYPES.includes(file.type)) {
      this.localError.set('image.invalidType');
      return;
    }
    if (file.size > MAX_IMAGE_BYTES) {
      this.localError.set('image.tooLarge');
      return;
    }
    this.localError.set(null);
    this.chosen.emit(file);
  }

  remove(): void {
    this.localError.set(null);
    this.removed.emit();
  }
}
