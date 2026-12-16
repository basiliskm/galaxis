import { DestroyRef, Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { Router } from '@angular/router';
import { Subject, debounceTime } from 'rxjs';

import { AppNotification } from '../../shared/interfaces/notification';
import { NotificationService } from '../../shared/services/notification.service';
import { AuthService } from '../auth/auth.service';
import { ChatEventsService } from '../chat/chat-events.service';
import { I18nService } from '../i18n/i18n.service';

// Πόσες κρατάμε για την αρχική και το καμπανάκι· οι υπόλοιπες στη σελίδα /notifications.
export const RECENT = 10;

/**
 * Το κέντρο ειδοποιήσεων (docs/02 §29): ο αριθμός στο καμπανάκι και οι πιο πρόσφατες ειδοποιήσεις.
 * Οι νέες φτάνουν ζωντανά από το /api/events· σε κάθε (επανα)σύνδεση ξαναδιαβάζει από τον server.
 */
@Injectable({ providedIn: 'root' })
export class NotificationCenterService {
  private readonly auth = inject(AuthService);
  private readonly service = inject(NotificationService);
  private readonly events = inject(ChatEventsService);
  private readonly i18n = inject(I18nService);
  private readonly router = inject(Router);

  readonly unread = signal(0);
  readonly recent = signal<AppNotification[]>([]);
  readonly loaded = signal(false);
  readonly error = signal<unknown>(null);
  readonly recentUnread = computed(() => this.recent().filter((notification) => !notification.read));

  // Μόνο υποψήφιοι και recruiters έχουν ειδοποιήσεις.
  private readonly owner = computed(() => {
    const user = this.auth.user();
    return user && (user.type === 'CANDIDATE' || user.type === 'RECRUITER') ? user.uuid : null;
  });

  private readonly sync = new Subject<void>();

  constructor() {
    const syncs = this.sync.pipe(debounceTime(300)).subscribe(() => this.load());
    const live = this.events.notifications$.subscribe((event) => {
      if (!this.owner()) {
        return;
      }
      if (event.kind === 'new') {
        this.arrived(event.notification);
      } else {
        this.sync.next();
      }
    });
    inject(DestroyRef).onDestroy(() => {
      syncs.unsubscribe();
      live.unsubscribe();
    });

    // Άλλος χρήστης: τίποτα από τον προηγούμενο δεν μένει στην οθόνη.
    effect(() => {
      const uuid = this.owner();
      untracked(() => {
        this.clear();
        if (uuid) {
          this.load();
        }
      });
    });
  }

  load(): void {
    if (!this.owner()) {
      return;
    }
    this.error.set(null);
    this.service.list(0, RECENT).subscribe({
      next: (page) => {
        this.recent.set(page.content);
        this.loaded.set(true);
      },
      error: (error: unknown) => {
        this.error.set(error);
        this.loaded.set(true);
      },
    });
    this.service.unread().subscribe({ next: (count) => this.unread.set(count), error: () => undefined });
  }

  // Ανοίγει ό,τι αφορά η ειδοποίηση και τη σημειώνει διαβασμένη.
  open(notification: AppNotification): void {
    this.markRead(notification);
    void this.router.navigate(notification.applicationUuid
      ? ['/applications', notification.applicationUuid]
      : ['/jobs', notification.postingUuid]);
  }

  markRead(notification: AppNotification): void {
    if (notification.read) {
      return;
    }
    this.setRead((item) => item.uuid === notification.uuid);
    this.unread.update((count) => Math.max(0, count - 1));
    this.service.markRead(notification.uuid).subscribe({ error: () => this.sync.next() });
  }

  markAllRead(): void {
    this.setRead(() => true);
    this.unread.set(0);
    this.service.markAllRead().subscribe({ error: () => this.sync.next() });
  }

  // Το κείμενο της ειδοποίησης, στη γλώσσα του χρήστη.
  text(notification: AppNotification): string {
    const params = {
      job: notification.postingTitle,
      company: notification.company.name,
      name: notification.candidate?.fullName ?? this.i18n.t('user.deleted'),
      date: this.i18n.date(notification.interviewAt, true),
    };
    switch (notification.type) {
      case 'NEW_APPLICATION':
        return this.i18n.t('notifications.NEW_APPLICATION', params);
      case 'POSTING_FILLED':
        return this.i18n.t(notification.applicationUuid ? 'notifications.filledCandidate' : 'notifications.filled', params);
      default: {
        const key = `notifications.status.${notification.status}`;
        return this.i18n.has(key) ? this.i18n.t(key, params) : this.i18n.t('notifications.status', params);
      }
    }
  }

  private arrived(notification: AppNotification): void {
    if (this.recent().some((item) => item.uuid === notification.uuid)) {
      return;
    }
    this.recent.update((list) => [notification, ...list].slice(0, RECENT));
    if (!notification.read) {
      this.unread.update((count) => count + 1);
    }
  }

  private setRead(which: (notification: AppNotification) => boolean): void {
    this.recent.update((list) => list.map((item) => (which(item) && !item.read ? { ...item, read: true } : item)));
  }

  private clear(): void {
    this.unread.set(0);
    this.recent.set([]);
    this.loaded.set(false);
    this.error.set(null);
  }
}
