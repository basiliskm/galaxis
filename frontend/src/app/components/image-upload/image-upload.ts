import { Dialog } from '@angular/cdk/dialog';
import { Component, ElementRef, computed, inject, input, output, signal, viewChild } from '@angular/core';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { MessageKey } from '../../core/i18n/messages.en';
import { IMAGE_TYPES, MAX_IMAGE_BYTES, imageUrl } from '../../shared/images';
import { AvatarLook, avatarPng } from '../../shared/avatars';
import { AvatarPicker } from '../avatar-picker/avatar-picker';

// Η εικόνα ανεβαίνει μόλις διαλεχτεί· ο γονέας κάνει την κλήση και δίνει πίσω busy και error.
@Component({
  selector: 'app-image-upload',
  imports: [TranslatePipe],
  templateUrl: './image-upload.html',
  styleUrl: './image-upload.css',
})
export class ImageUpload {
  private readonly dialog = inject(Dialog);

  readonly label = input.required<MessageKey>();
  readonly image = input<string | null>(null);
  readonly initial = input('');
  readonly busy = input(false);
  readonly error = input<string | null>(null);
  // Το λογότυπο μένει ολόκληρο σε λευκό φόντο· το avatar γεμίζει τον κύκλο.
  readonly kind = input<'avatar' | 'logo'>('avatar');

  readonly chosen = output<File>();
  readonly removed = output<void>();

  protected readonly url = computed(() => imageUrl(this.image()));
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

  // Μόνο για τη φωτογραφία προφίλ: ένα έτοιμο avatar, που ανεβαίνει ως PNG όπως μια φωτογραφία.
  pickAvatar(): void {
    this.dialog
      .open<AvatarLook, unknown, AvatarPicker>(AvatarPicker, {
        ariaLabelledBy: 'avatar-picker-title',
        width: '30rem',
        maxWidth: 'calc(100vw - 2rem)',
      })
      .closed.subscribe((look) => {
        if (!look) {
          return;
        }
        this.localError.set(null);
        avatarPng(look).then(
          (file) => this.chosen.emit(file),
          () => this.localError.set('avatar.failed'),
        );
      });
  }

  remove(): void {
    this.localError.set(null);
    this.removed.emit();
  }
}
