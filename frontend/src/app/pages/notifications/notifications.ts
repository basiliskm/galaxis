import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { NotificationList } from '../../components/notification-list/notification-list';
import { ChatEventsService } from '../../core/chat/chat-events.service';
import { apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { NotificationCenterService } from '../../core/notifications/notification-center.service';
import { AppNotification } from '../../shared/interfaces/notification';
import { NotificationService } from '../../shared/services/notification.service';

export const PAGE_SIZE = 20;

// Όλες οι ειδοποιήσεις, η νεότερη πρώτη, με «Περισσότερες» και φίλτρο «Μόνο αδιάβαστες».
@Component({
  selector: 'app-notifications-page',
  imports: [TranslatePipe, NotificationList],
  templateUrl: './notifications.html',
  styleUrl: './notifications.css',
})
export class NotificationsPage implements OnInit {
  protected readonly center = inject(NotificationCenterService);
  private readonly service = inject(NotificationService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);

  readonly notifications = signal<AppNotification[]>([]);
  readonly loaded = signal(false);
  readonly unreadOnly = signal(false);
  readonly more = signal(false);
  readonly loadingMore = signal(false);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));
  private page = 0;

  constructor() {
    inject(ChatEventsService).notifications$.pipe(takeUntilDestroyed()).subscribe((event) => {
      if (event.kind === 'new' && !this.notifications().some((item) => item.uuid === event.notification.uuid)) {
        this.notifications.update((list) => [event.notification, ...list]);
      }
    });
  }

  ngOnInit(): void {
    this.reload();
  }

  setUnreadOnly(value: boolean): void {
    this.unreadOnly.set(value);
    this.reload();
  }

  loadMore(): void {
    this.fetch(this.page + 1);
  }

  pick(notification: AppNotification): void {
    this.center.open(notification);
  }

  markAllRead(): void {
    this.center.markAllRead();
    this.notifications.update((list) => list.map((item) => (item.read ? item : { ...item, read: true })));
  }

  private reload(): void {
    this.notifications.set([]);
    this.loaded.set(false);
    this.error.set(null);
    this.fetch(0);
  }

  private fetch(page: number): void {
    this.loadingMore.set(page > 0);
    this.service.list(page, PAGE_SIZE, this.unreadOnly())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (result) => {
          this.page = result.page;
          this.notifications.update((list) => [
            ...list,
            ...result.content.filter((item) => !list.some((shown) => shown.uuid === item.uuid)),
          ]);
          this.more.set(result.page + 1 < result.totalPages);
          this.loaded.set(true);
          this.loadingMore.set(false);
        },
        error: (error: unknown) => {
          this.error.set(error);
          this.loaded.set(true);
          this.loadingMore.set(false);
        },
      });
  }
}
