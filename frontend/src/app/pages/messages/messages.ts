import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { Subject, debounceTime } from 'rxjs';

import { ChatEventsService } from '../../core/chat/chat-events.service';
import { apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { ChatThread } from '../../components/chat-thread/chat-thread';
import { ConversationList } from '../../components/conversation-list/conversation-list';
import { ChatEvent, ChatMessage, Conversation } from '../../shared/interfaces/conversation';
import { ConversationService } from '../../shared/services/conversation.service';

// Όλες οι συνομιλίες σε μία σελίδα: η λίστα αριστερά και η ανοιχτή δεξιά.
@Component({
  selector: 'app-messages',
  imports: [TranslatePipe, ConversationList, ChatThread],
  templateUrl: './messages.html',
  styleUrl: './messages.css',
})
export class MessagesPage {
  private readonly service = inject(ConversationService);
  private readonly chat = inject(ChatEventsService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nService);

  // Από το URL: /messages/:uuid
  readonly uuid = input<string>();

  readonly conversations = signal<Conversation[]>([]);
  readonly listLoaded = signal(false);
  private readonly listError = signal<unknown>(null);
  readonly listErrorMessage = computed(() => (this.listError() ? apiErrorMessage(this.listError(), this.i18n) : null));

  // Μια καινούργια συνομιλία, χωρίς μηνύματα, δεν είναι ακόμη στη λίστα.
  private readonly active = signal<Conversation | null>(null);

  readonly shownConversations = computed(() => {
    const list = this.conversations();
    const active = this.active();
    return active && !list.some((c) => c.uuid === active.uuid) ? [active, ...list] : list;
  });

  private readonly reloadList = new Subject<void>();

  constructor() {
    this.loadList();
    this.reloadList.pipe(debounceTime(400), takeUntilDestroyed()).subscribe(() => this.loadList());
    this.chat.events$.pipe(takeUntilDestroyed()).subscribe((event) => this.onEvent(event));

    effect(() => {
      const uuid = this.uuid() ?? null;
      untracked(() => {
        this.active.set(null);
        if (uuid) {
          this.update(uuid, (c) => ({ ...c, unread: 0 }));
        }
      });
    });
  }

  // Ό,τι άλλαξε στην ανοιχτή (σίγαση, «το είδε», νέο μήνυμα) περνά και στη λίστα.
  onChanged(conversation: Conversation): void {
    const fresh = { ...conversation, unread: 0 };
    this.active.set(fresh);
    const index = this.conversations().findIndex((c) => c.uuid === conversation.uuid);
    if (index < 0) {
      return;
    }
    const moved = this.conversations()[index].lastMessageAt !== conversation.lastMessageAt;
    this.conversations.update((list) =>
      moved ? [fresh, ...list.filter((c) => c.uuid !== fresh.uuid)] : list.map((c) => (c.uuid === fresh.uuid ? fresh : c)),
    );
  }

  onRemoved(uuid: string): void {
    this.active.set(null);
    this.conversations.update((list) => list.filter((c) => c.uuid !== uuid));
    void this.router.navigate(['/messages']);
  }

  private loadList(): void {
    this.service.list().subscribe({
      next: (list) => {
        const open = this.uuid();
        this.conversations.set(list.map((c) => (c.uuid === open ? { ...c, unread: 0 } : c)));
        this.listLoaded.set(true);
        this.listError.set(null);
      },
      error: (error: unknown) => {
        this.listLoaded.set(true);
        this.listError.set(error);
      },
    });
  }

  private onEvent(event: ChatEvent): void {
    if (event.name === 'message' && event.message) {
      if (!this.shownConversations().some((c) => c.uuid === event.conversation)) {
        this.reloadList.next();
      } else if (event.conversation !== this.uuid()) {
        this.touch(event.conversation, event.message);
      }
    } else if (event.name === 'read' && event.readAt) {
      this.update(event.conversation, (c) => ({ ...c, otherReadAt: event.readAt }));
    } else if (event.name === 'changed') {
      this.reloadList.next();
    }
  }

  // Το τελευταίο μήνυμα μιας άλλης συνομιλίας: πάει πρώτη στη λίστα.
  private touch(uuid: string, message: ChatMessage): void {
    const current = this.conversations().find((c) => c.uuid === uuid);
    if (!current) {
      return;
    }
    const updated: Conversation = {
      ...current,
      lastMessage: message,
      lastMessageAt: message.sentAt,
      unread: message.mine ? current.unread : current.unread + 1,
    };
    this.conversations.update((list) => [updated, ...list.filter((c) => c.uuid !== uuid)]);
  }

  private update(uuid: string, change: (c: Conversation) => Conversation): void {
    this.conversations.update((list) => list.map((c) => (c.uuid === uuid ? change(c) : c)));
  }
}
