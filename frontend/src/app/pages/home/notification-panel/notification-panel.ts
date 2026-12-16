import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { NotificationList } from '../../../components/notification-list/notification-list';
import { apiErrorMessage } from '../../../core/http/api-error';
import { TranslatePipe } from '../../../core/i18n/i18n.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { NotificationCenterService } from '../../../core/notifications/notification-center.service';
import { AppNotification } from '../../../shared/interfaces/notification';

// Πόσες αδιάβαστες χωράνε στην αρχική· οι υπόλοιπες στο «Όλες οι ειδοποιήσεις».
export const HOME_LIMIT = 5;

// Το κέντρο ειδοποιήσεων στην κορυφή της αρχικής: οι αδιάβαστες, μόλις μπει ο χρήστης.
@Component({
  selector: 'app-notification-panel',
  imports: [RouterLink, TranslatePipe, NotificationList],
  templateUrl: './notification-panel.html',
  styleUrl: './notification-panel.css',
})
export class NotificationPanel {
  protected readonly center = inject(NotificationCenterService);
  private readonly i18n = inject(I18nService);

  readonly shown = computed(() => this.center.recentUnread().slice(0, HOME_LIMIT));
  readonly errorMessage = computed(() => (this.center.error() ? apiErrorMessage(this.center.error(), this.i18n) : null));

  pick(notification: AppNotification): void {
    this.center.open(notification);
  }
}
