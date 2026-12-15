import { DestroyRef, Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router } from '@angular/router';
import { filter, map } from 'rxjs';

import { ChatEvent, ChatPerson, Conversation } from '../../shared/interfaces/conversation';
import { AuthService } from '../auth/auth.service';
import { ChatEventsService } from './chat-events.service';

export interface DockChat {
  uuid: string;
  person: ChatPerson | null;
  // ως εικονίδιο (κεφάλι) στη δεξιά άκρη
  minimized: boolean;
  // ανοίχτηκε από τον χρήστη: παίρνει focus
  byUser: boolean;
  unread: number;
  // το νέο μήνυμα δίπλα στο κεφάλι, για λίγα δευτερόλεπτα
  preview: string | null;
  // αλλάζει όταν ένα ήδη ανοιχτό παράθυρο πρέπει να πάρει focus
  focusAt: number;
}

export const DOCK_STORAGE_KEY = 'gx.chatDock';
export const PREVIEW_MS = 6000;
const MAX_HEADS = 6;
const WINDOW_PX = 340;
const HEADS_PX = 90;
export const MOBILE_PX = 768;

// Όπως στο Messenger: οι συνομιλίες ανοίγουν σε παράθυρα κάτω δεξιά, και όσες κατεβαίνουν μένουν ως κεφάλια.
@Injectable({ providedIn: 'root' })
export class ChatDockService {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly chat = inject(ChatEventsService);

  private readonly state = signal<DockChat[]>([]);
  readonly chats = this.state.asReadonly();
  // από τα αριστερά προς τα δεξιά· το πιο πρόσφατο πιο κοντά στην άκρη
  readonly windows = computed(() => this.state().filter((c) => !c.minimized));
  readonly heads = computed(() => this.state().filter((c) => c.minimized));

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      map(() => this.router.url),
    ),
    { initialValue: this.router.url },
  );
  // Στη σελίδα των συνομιλιών τα παράθυρα κρύβονται.
  readonly onMessagesPage = computed(() => this.url().startsWith('/messages'));
  readonly enabled = computed(() => {
    const user = this.auth.user();
    return !!user && (user.type === 'CANDIDATE' || user.type === 'RECRUITER');
  });

  private readonly timers = new Map<string, ReturnType<typeof setTimeout>>();
  private owner: string | null = null;
  private ready = false;

  constructor() {
    this.chat.events$.pipe(takeUntilDestroyed()).subscribe((event) => this.onEvent(event));

    // Άλλος χρήστης ή αποσύνδεση: τα παράθυρα του προηγούμενου κλείνουν.
    effect(() => {
      const uuid = this.enabled() ? (this.auth.user()?.uuid ?? null) : null;
      untracked(() => this.restore(uuid));
    });
    effect(() => {
      const chats = this.state();
      untracked(() => this.save(chats));
    });

    if (typeof window !== 'undefined') {
      const onResize = () => this.fit();
      window.addEventListener('resize', onResize);
      inject(DestroyRef).onDestroy(() => {
        window.removeEventListener('resize', onResize);
        this.timers.forEach((timer) => clearTimeout(timer));
      });
    }
  }

  open(uuid: string, person: ChatPerson | null = null): void {
    if (this.onMessagesPage()) {
      void this.router.navigate(['/messages', uuid]);
      return;
    }
    const existing = this.state().find((c) => c.uuid === uuid);
    this.clearPreview(uuid);
    const chat: DockChat = {
      uuid,
      person: person ?? existing?.person ?? null,
      minimized: false,
      byUser: true,
      unread: 0,
      preview: null,
      focusAt: existing && !existing.minimized ? Date.now() : 0,
    };
    this.state.update((list) => [...list.filter((c) => c.uuid !== uuid), chat]);
    this.fit(uuid);
  }

  minimize(uuid: string): void {
    this.state.update((list) => list.map((c) => (c.uuid === uuid ? { ...c, minimized: true, unread: 0 } : c)));
    this.trimHeads();
  }

  close(uuid: string): void {
    this.clearPreview(uuid);
    this.state.update((list) => list.filter((c) => c.uuid !== uuid));
  }

  // Το όνομα και η φωτογραφία μένουν για το κεφάλι.
  remember(conversation: Conversation): void {
    this.state.update((list) =>
      list.map((c) => (c.uuid === conversation.uuid ? { ...c, person: conversation.other } : c)),
    );
  }

  private onEvent(event: ChatEvent): void {
    const message = event.message;
    if (event.name !== 'message' || !message || message.mine || event.muted || !this.enabled()) {
      return;
    }
    if (this.onMessagesPage()) {
      return;
    }
    const existing = this.state().find((c) => c.uuid === event.conversation);
    if (existing && !existing.minimized) {
      return;
    }
    const preview = message.body ?? message.file?.name ?? '';
    const person = event.from ?? existing?.person ?? null;
    // Στο κινητό δεν σκεπάζει την οθόνη: μένει κεφάλι με το μήνυμα δίπλα.
    const asHead = !!existing || this.mobile();
    const chat: DockChat = {
      uuid: event.conversation,
      person,
      minimized: asHead,
      byUser: false,
      unread: asHead ? (existing?.unread ?? 0) + 1 : 0,
      preview: asHead ? preview : null,
      focusAt: 0,
    };
    this.state.update((list) => [...list.filter((c) => c.uuid !== chat.uuid), chat]);
    if (asHead) {
      clearTimeout(this.timers.get(chat.uuid));
      this.timers.set(
        chat.uuid,
        setTimeout(() => this.clearPreview(chat.uuid), PREVIEW_MS),
      );
      this.trimHeads();
    } else {
      this.fit(chat.uuid);
    }
  }

  // Όσα παράθυρα δεν χωρούν κατεβαίνουν, από το παλιότερο.
  private fit(keep?: string): void {
    const max = this.maxWindows();
    const open = this.windows();
    if (open.length <= max) {
      return;
    }
    const extra = open.filter((c) => c.uuid !== keep).slice(0, open.length - max).map((c) => c.uuid);
    this.state.update((list) => {
      const moved = list.filter((c) => extra.includes(c.uuid)).map((c) => ({ ...c, minimized: true }));
      return [...moved, ...list.filter((c) => !extra.includes(c.uuid))];
    });
    this.trimHeads();
  }

  private trimHeads(): void {
    const heads = this.heads();
    if (heads.length > MAX_HEADS) {
      const drop = heads.slice(0, heads.length - MAX_HEADS).map((c) => c.uuid);
      this.state.update((list) => list.filter((c) => !drop.includes(c.uuid)));
    }
  }

  private maxWindows(): number {
    if (typeof window === 'undefined' || this.mobile()) {
      return 1;
    }
    return Math.min(3, Math.max(1, Math.floor((window.innerWidth - HEADS_PX) / WINDOW_PX)));
  }

  private mobile(): boolean {
    return typeof window !== 'undefined' && window.innerWidth < MOBILE_PX;
  }

  private clearPreview(uuid: string): void {
    clearTimeout(this.timers.get(uuid));
    this.timers.delete(uuid);
    if (this.state().some((c) => c.uuid === uuid && c.preview)) {
      this.state.update((list) => list.map((c) => (c.uuid === uuid ? { ...c, preview: null } : c)));
    }
  }

  // Μετά από ανανέωση της σελίδας τα παράθυρα ξαναβγαίνουν, για τον ίδιο χρήστη.
  private restore(owner: string | null): void {
    if (this.ready && owner === this.owner) {
      return;
    }
    this.owner = owner;
    this.ready = true;
    this.timers.forEach((timer) => clearTimeout(timer));
    this.timers.clear();
    let chats: DockChat[] = [];
    try {
      const saved = JSON.parse(sessionStorage.getItem(DOCK_STORAGE_KEY) ?? 'null') as {
        owner: string;
        chats: DockChat[];
      } | null;
      if (owner && saved?.owner === owner && Array.isArray(saved.chats)) {
        chats = saved.chats.map((c) => ({ ...c, byUser: false, unread: 0, preview: null, focusAt: 0 }));
      }
    } catch {
      // χαλασμένη αποθήκευση: ξεκινά άδειο
    }
    this.state.set(chats);
    this.fit();
  }

  private save(chats: DockChat[]): void {
    if (!this.ready) {
      return;
    }
    try {
      if (!this.owner) {
        sessionStorage.removeItem(DOCK_STORAGE_KEY);
      } else {
        const stored = chats.map(({ uuid, person, minimized }) => ({ uuid, person, minimized }));
        sessionStorage.setItem(DOCK_STORAGE_KEY, JSON.stringify({ owner: this.owner, chats: stored }));
      }
    } catch {
      // χωρίς sessionStorage απλώς δεν θυμάται
    }
  }
}
