import { Component, inject, input, output } from '@angular/core';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { NotificationCenterService } from '../../core/notifications/notification-center.service';
import { profilePicture } from '../../shared/avatars';
import { imageUrl } from '../../shared/images';
import { AppNotification } from '../../shared/interfaces/notification';

// Το εικονίδιο πάνω στο avatar: τι συνέβη, με μια ματιά.
const ICONS: Record<string, string> = {
  NEW_APPLICATION: 'person_add',
  POSTING_FILLED: 'task_alt',
  SCREENING: 'fact_check',
  INTERVIEW: 'event',
  OFFERED: 'handshake',
  REJECTED: 'block',
  HIRED: 'celebration',
  DECLINED: 'do_not_disturb_on',
  WITHDRAWN: 'undo',
};

// Οι ειδοποιήσεις: ποιος / ποια εταιρεία, τι συνέβη, πότε, και αν είναι αδιάβαστη.
// Ίδια λίστα στο καμπανάκι, στην αρχική και στη σελίδα /notifications.
@Component({
  selector: 'app-notification-list',
  imports: [TranslatePipe],
  templateUrl: './notification-list.html',
  styleUrl: './notification-list.css',
})
export class NotificationList {
  protected readonly center = inject(NotificationCenterService);
  private readonly i18n = inject(I18nService);

  readonly notifications = input.required<AppNotification[]>();
  readonly loaded = input(false);
  readonly error = input<string | null>(null);
  readonly picked = output<AppNotification>();

  // Η εταιρεία βλέπει τον υποψήφιο· ο υποψήφιος το λογότυπο της εταιρείας.
  picture(notification: AppNotification): string | null {
    return notification.candidate ? profilePicture(notification.candidate) : imageUrl(notification.company.logo);
  }

  icon(notification: AppNotification): string {
    return ICONS[notification.type === 'APPLICATION_STATUS' ? (notification.status ?? '') : notification.type] ?? 'notifications';
  }

  // Σήμερα: η ώρα· αλλιώς η ημερομηνία.
  when(value: string): string {
    const date = this.i18n.date(value);
    return date === this.i18n.date(new Date().toISOString()) ? this.i18n.date(value, true).slice(-5) : date;
  }
}
