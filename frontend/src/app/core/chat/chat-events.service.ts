import { DestroyRef, Injectable, InjectionToken, Injector, computed, effect, inject, signal, untracked } from '@angular/core';
import { Subject, debounceTime } from 'rxjs';

import { environment } from '../../../environments/environment';
import { ChatEvent, ChatEventName } from '../../shared/interfaces/conversation';
import { AppNotification, NotificationLive } from '../../shared/interfaces/notification';
import { ConversationService } from '../../shared/services/conversation.service';
import { AuthService } from '../auth/auth.service';

// Στα tests μπαίνει ψεύτικο fetch.
export const CHAT_FETCH = new InjectionToken<typeof fetch>('CHAT_FETCH', {
  providedIn: 'root',
  factory: () => (input, init) => fetch(input, init),
});

const EVENT_NAMES: readonly string[] = ['message', 'read', 'changed'];
export const RECONNECT_MS = [1000, 2000, 5000, 10000, 30000];

/**
 * Οι ζωντανές ειδοποιήσεις (SSE) για υποψηφίους και recruiters.
 * Με fetch και όχι EventSource, ώστε το token να πηγαίνει στο header και όχι στο URL.
 */
@Injectable({ providedIn: 'root' })
export class ChatEventsService {
  private readonly auth = inject(AuthService);
  private readonly conversations = inject(ConversationService);
  private readonly fetchFn = inject(CHAT_FETCH);
  private readonly injector = inject(Injector);

  private readonly stream = new Subject<ChatEvent>();
  readonly events$ = this.stream.asObservable();

  // Οι ειδοποιήσεις (V33) περνούν από την ίδια σύνδεση· τις κρατά το NotificationCenterService.
  private readonly notificationStream = new Subject<NotificationLive>();
  readonly notifications$ = this.notificationStream.asObservable();

  // Πόσες συνομιλίες έχουν αδιάβαστα (χωρίς τις σε σίγαση): το σήμα της μπάρας.
  readonly unread = signal(0);

  private readonly recount = new Subject<void>();
  private controller: AbortController | null = null;
  private retryTimer: ReturnType<typeof setTimeout> | null = null;
  private attempt = 0;
  private started = false;

  constructor() {
    const subscription = this.recount.pipe(debounceTime(300)).subscribe(() => this.refreshUnread());
    inject(DestroyRef).onDestroy(() => {
      subscription.unsubscribe();
      this.stop();
    });
  }

  // Μία φορά, από το App: ακολουθεί τη σύνδεση του χρήστη.
  start(): void {
    if (this.started) {
      return;
    }
    this.started = true;
    // Μόνο όταν αλλάζει ο χρήστης: μια ανανέωση των στοιχείων του δεν κόβει τη σύνδεση.
    const owner = computed(() => {
      const user = this.auth.user();
      return user && (user.type === 'CANDIDATE' || user.type === 'RECRUITER') ? user.uuid : null;
    });
    effect(() => {
      const uuid = owner();
      untracked(() => {
        this.stop();
        if (uuid) {
          this.connect();
        } else {
          this.unread.set(0);
        }
      });
    }, { injector: this.injector });
  }

  refreshUnread(): void {
    if (!this.auth.token()) {
      return;
    }
    this.conversations.unread().subscribe({ next: (count) => this.unread.set(count), error: () => undefined });
  }

  private connect(): void {
    const token = this.auth.token();
    if (!token) {
      return;
    }
    const controller = new AbortController();
    this.controller = controller;
    this.fetchFn(`${environment.apiUrl}/events`, {
      headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream' },
      signal: controller.signal,
      cache: 'no-store',
    })
      .then(async (response) => {
        // 401 / 403: το token δεν ισχύει πια· δεν ξαναδοκιμάζουμε.
        if (response.status === 401 || response.status === 403) {
          return;
        }
        if (!response.ok || !response.body) {
          throw new Error(`events: ${response.status}`);
        }
        await this.read(response.body, controller);
        this.retry(controller);
      })
      .catch(() => this.retry(controller));
  }

  private async read(body: ReadableStream<Uint8Array>, controller: AbortController): Promise<void> {
    const reader = body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    while (!controller.signal.aborted) {
      const { value, done } = await reader.read();
      if (done) {
        return;
      }
      buffer += decoder.decode(value, { stream: true }).replace(/\r\n?/g, '\n');
      let end = buffer.indexOf('\n\n');
      while (end >= 0) {
        this.dispatch(buffer.slice(0, end));
        buffer = buffer.slice(end + 2);
        end = buffer.indexOf('\n\n');
      }
    }
  }

  private dispatch(block: string): void {
    let name = 'message';
    const data: string[] = [];
    for (const line of block.split('\n')) {
      if (line.startsWith('event:')) {
        name = line.slice(6).trim();
      } else if (line.startsWith('data:')) {
        data.push(line.slice(5).replace(/^ /, ''));
      }
    }
    if (name === 'ready') {
      this.attempt = 0;
      this.refreshUnread();
      // ό,τι ήρθε όσο η σύνδεση ήταν κομμένη
      this.notificationStream.next({ kind: 'sync' });
      return;
    }
    if (name === 'notifications') {
      this.notificationStream.next({ kind: 'sync' });
      return;
    }
    if (name === 'notification') {
      try {
        this.notificationStream.next({ kind: 'new', notification: JSON.parse(data.join('\n')) as AppNotification });
      } catch {
        // ένα χαλασμένο μήνυμα δεν σταματά τη ροή
      }
      return;
    }
    if (!EVENT_NAMES.includes(name) || !data.length) {
      return;
    }
    try {
      const payload = JSON.parse(data.join('\n')) as Omit<ChatEvent, 'name'>;
      this.stream.next({ ...payload, name: name as ChatEventName });
      this.recount.next();
    } catch {
      // ένα χαλασμένο μήνυμα δεν σταματά τη ροή
    }
  }

  private retry(controller: AbortController): void {
    if (controller.signal.aborted || this.controller !== controller) {
      return;
    }
    const delay = RECONNECT_MS[Math.min(this.attempt, RECONNECT_MS.length - 1)];
    this.attempt++;
    this.retryTimer = setTimeout(() => {
      this.retryTimer = null;
      if (this.controller === controller) {
        this.connect();
      }
    }, delay);
  }

  private stop(): void {
    if (this.retryTimer) {
      clearTimeout(this.retryTimer);
      this.retryTimer = null;
    }
    this.controller?.abort();
    this.controller = null;
    this.attempt = 0;
  }
}
