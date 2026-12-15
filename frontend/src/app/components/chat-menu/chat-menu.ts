import { Component, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ChatDockService } from '../../core/chat/chat-dock.service';
import { ChatEventsService } from '../../core/chat/chat-events.service';
import { apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { Conversation } from '../../shared/interfaces/conversation';
import { ConversationService } from '../../shared/services/conversation.service';
import { ConversationList } from '../conversation-list/conversation-list';

// Το κουμπί κάτω δεξιά: ανοίγει το συρτάρι με τις συνομιλίες, και κάθε μία ανοίγει σε παράθυρο.
@Component({
  selector: 'app-chat-menu',
  imports: [RouterLink, TranslatePipe, ConversationList],
  templateUrl: './chat-menu.html',
  styleUrl: './chat-menu.css',
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(keydown.escape)': 'close(true)',
    '(focusout)': 'onFocusOut($event)',
  },
})
export class ChatMenu {
  protected readonly chat = inject(ChatEventsService);
  private readonly dock = inject(ChatDockService);
  private readonly service = inject(ConversationService);
  private readonly i18n = inject(I18nService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly open = signal(false);
  readonly conversations = signal<Conversation[]>([]);
  readonly loaded = signal(false);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  private readonly button = viewChild.required<ElementRef<HTMLButtonElement>>('button');

  toggle(): void {
    if (this.open()) {
      this.close(false);
      return;
    }
    this.open.set(true);
    this.loaded.set(false);
    this.error.set(null);
    this.service.list().subscribe({
      next: (list) => {
        this.conversations.set(list);
        this.loaded.set(true);
      },
      error: (error: unknown) => {
        this.error.set(error);
        this.loaded.set(true);
      },
    });
  }

  pick(conversation: Conversation): void {
    this.open.set(false);
    this.dock.open(conversation.uuid, conversation.other);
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
