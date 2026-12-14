import { DialogRef } from '@angular/cdk/dialog';
import { Component, inject, signal } from '@angular/core';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { AVATARS, AvatarLook, avatarDataUrl } from '../../shared/avatars';

// Popup με τα 12 έτοιμα avatar. Κλείνει με το avatar που διαλέχτηκε, ή χωρίς τίποτα στην ακύρωση.
@Component({
  selector: 'app-avatar-picker',
  imports: [TranslatePipe],
  templateUrl: './avatar-picker.html',
  styleUrl: './avatar-picker.css',
})
export class AvatarPicker {
  private readonly dialogRef = inject<DialogRef<AvatarLook, AvatarPicker>>(DialogRef);

  protected readonly avatars = AVATARS.map((look) => ({ look, url: avatarDataUrl(look) }));
  readonly selected = signal<AvatarLook | null>(null);

  select(look: AvatarLook): void {
    this.selected.set(look);
  }

  choose(look: AvatarLook | null = this.selected()): void {
    if (look) {
      this.dialogRef.close(look);
    }
  }

  cancel(): void {
    this.dialogRef.close();
  }
}
