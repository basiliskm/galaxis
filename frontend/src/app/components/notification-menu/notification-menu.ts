import { Component, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';

import { apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { NotificationCenterService } from '../../core/notifications/notification-center.service';
import { AppNotification } from '../../shared/interfaces/notification';
import { NotificationList } from '../notification-list/notification-list';

// Το καμπανάκι στη μπάρα: ο αριθμός των αδιάβαστων, και με κλικ οι πιο πρόσφατες ειδοποιήσεις.
@Component({
  selector: 'app-notification-menu',
  imports: [RouterLink, TranslatePipe, NotificationList],
  templateUrl: './notification-menu.html',
  styleUrl: './notification-menu.css',
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(keydown.escape)': 'close(true)',
    '(focusout)': 'onFocusOut($event)',
  },
})
export class NotificationMenu {
  protected readonly center = inject(NotificationCenterService);
  private readonly i18n = inject(I18nService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly open = signal(false);
  readonly errorMessage = computed(() => (this.center.error() ? apiErrorMessage(this.center.error(), this.i18n) : null));

  private readonly button = viewChild.required<ElementRef<HTMLButtonElement>>('button');

  toggle(): void {
    if (this.open()) {
      this.close(false);
      return;
    }
    this.open.set(true);
    this.center.load();
  }

  pick(notification: AppNotification): void {
    this.open.set(false);
    this.center.open(notification);
  }

  close(focusButton: boolean): void {
    if (!this.open()) {
      return;
    }
    this.open.set(false);
    if (focusButton) {
      this.button().nativeElement.focus();
    }
  }

  onDocumentClick(event: MouseEvent): void {
    if (this.open() && !this.host.nativeElement.contains(event.target as Node)) {
      this.close(false);
    }
  }

  onFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (next && !this.host.nativeElement.contains(next)) {
      this.close(false);
    }
  }
}
