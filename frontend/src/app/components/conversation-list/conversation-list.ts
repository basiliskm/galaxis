import { Component, inject, input, output } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';

import { LocalDatePipe, TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { profilePicture } from '../../shared/avatars';
import { Conversation } from '../../shared/interfaces/conversation';

// Οι συνομιλίες: avatar, όνομα, εταιρεία, το τελευταίο μήνυμα και τα αδιάβαστα.
// Στη σελίδα κάθε γραμμή είναι σύνδεσμος· στο μενού της μπάρας ανοίγει παράθυρο κάτω δεξιά.
@Component({
  selector: 'app-conversation-list',
  imports: [NgTemplateOutlet, RouterLink, TranslatePipe, LocalDatePipe],
  templateUrl: './conversation-list.html',
  styleUrl: './conversation-list.css',
})
export class ConversationList {
  private readonly i18n = inject(I18nService);

  readonly conversations = input.required<Conversation[]>();
  readonly loaded = input(false);
  readonly error = input<string | null>(null);
  readonly active = input<string | undefined>();
  readonly links = input(true);
  readonly picked = output<Conversation>();

  protected readonly picture = profilePicture;

  name(conversation: Conversation): string {
    return conversation.other.fullName ?? this.i18n.t('user.deleted');
  }

  // Σήμερα: η ώρα· αλλιώς η ημερομηνία.
  when(value: string | null): string {
    if (!value) {
      return '';
    }
    const date = this.i18n.date(value);
    return date === this.i18n.date(new Date().toISOString()) ? this.i18n.date(value, true).slice(-5) : date;
  }

  // Το τελευταίο μήνυμα είναι δικό μου: το είδε ή όχι ακόμη.
  receipt(conversation: Conversation): 'seen' | 'sent' | null {
    const last = conversation.lastMessage;
    if (!last?.mine) {
      return null;
    }
    const readAt = conversation.otherReadAt;
    return readAt && new Date(readAt).getTime() >= new Date(last.sentAt).getTime() ? 'seen' : 'sent';
  }

  lastLine(conversation: Conversation): string {
    const last = conversation.lastMessage;
    if (!last) {
      return '';
    }
    const text = last.body ?? last.file?.name ?? '';
    return last.mine ? this.i18n.t('chat.you', { text }) : text;
  }
}
