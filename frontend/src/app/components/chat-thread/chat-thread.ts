import {
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DomSanitizer } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';

import { ChatEventsService } from '../../core/chat/chat-events.service';
import { apiErrorMessage } from '../../core/http/api-error';
import { LocalDatePipe, TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { profilePicture } from '../../shared/avatars';
import {
  ATTACHMENT_ACCEPT,
  ATTACHMENT_TYPES,
  ChatEvent,
  ChatMessage,
  ChatPerson,
  Conversation,
  MAX_ATTACHMENT_BYTES,
  MAX_MESSAGE_LENGTH,
  MessageFile,
  previewable,
} from '../../shared/interfaces/conversation';
import { ConversationService } from '../../shared/services/conversation.service';
import { EmojiPicker } from '../emoji-picker/emoji-picker';
import { FilePreview, FilePreviewItem } from '../file-preview/file-preview';

export const PAGE_SIZE = 30;

// Τύπος από την κατάληξη, όταν ο browser δεν δίνει (π.χ. .docx στα Windows χωρίς Office).
const EXTENSION_TYPES: Record<string, string> = {
  pdf: 'application/pdf',
  png: 'image/png',
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  webp: 'image/webp',
  docx: ATTACHMENT_TYPES[4],
  xlsx: ATTACHMENT_TYPES[5],
};

interface MessageRow {
  message: ChatMessage;
  // η ημερομηνία πάνω από το πρώτο μήνυμα κάθε μέρας
  day: string | null;
  // το τελευταίο μιας σειράς από τον ίδιο: εκεί μπαίνει το avatar
  last: boolean;
  // όπως στο Messenger: η φωτογραφία του άλλου κάτω από ό,τι διάβασε, ✓ κάτω από ό,τι δεν διάβασε ακόμη
  seen: boolean;
  sent: boolean;
}

const EMOJI_ONLY = /^(?:\p{Extended_Pictographic}|\p{Emoji_Modifier}|\u200d|\ufe0f|\s)+$/u;

// Όπως στο Messenger: ένα μήνυμα με 1–3 emoji μόνο φαίνεται μεγάλο, χωρίς φούσκα.
export function isOnlyEmoji(body: string | null | undefined): boolean {
  const text = body?.trim() ?? '';
  if (!text || !EMOJI_ONLY.test(text)) {
    return false;
  }
  const count = [...new Intl.Segmenter().segment(text)].filter((part) => part.segment.trim()).length;
  return count <= 3;
}

/**
 * Μία συνομιλία: κεφαλίδα, μηνύματα και συντάκτης.
 * Στη σελίδα (page) διαβάζεται μόλις φανεί· στο παράθυρο κάτω δεξιά (window) μόλις πάρει focus.
 */
@Component({
  selector: 'app-chat-thread',
  imports: [RouterLink, TranslatePipe, LocalDatePipe, FilePreview, EmojiPicker],
  templateUrl: './chat-thread.html',
  styleUrl: './chat-thread.css',
  host: {
    '[class.window]': "mode() === 'window'",
    '[class.fresh]': 'pendingRead()',
    '(focusin)': 'onFocusIn()',
    '(focusout)': 'onFocusOut($event)',
  },
})
export class ChatThread {
  private readonly service = inject(ConversationService);
  private readonly chat = inject(ChatEventsService);
  private readonly i18n = inject(I18nService);
  private readonly sanitizer = inject(DomSanitizer);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly uuid = input.required<string>();
  readonly mode = input<'page' | 'window'>('page');
  // Ό,τι ξέρουμε ήδη για τον άλλον, μέχρι να φορτώσει η συνομιλία.
  readonly person = input<ChatPerson | null>(null);
  // Το παράθυρο ανοίχτηκε από τον χρήστη: παίρνει focus.
  readonly autofocus = input(true);
  readonly focusAt = input(0);

  readonly changed = output<Conversation>();
  readonly removed = output<string>();
  readonly minimized = output<void>();
  readonly closed = output<void>();

  protected readonly picture = profilePicture;
  protected readonly accept = ATTACHMENT_ACCEPT;
  protected readonly maxLength = MAX_MESSAGE_LENGTH;
  protected readonly previewable = previewable;

  readonly conversation = signal<Conversation | null>(null);
  readonly messages = signal<ChatMessage[]>([]);
  readonly hasOlder = signal(false);
  readonly loading = signal(false);
  readonly loadingOlder = signal(false);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));
  // Στο παράθυρο: ήρθαν μηνύματα που δεν έχει δει ακόμη.
  readonly pendingRead = signal(false);
  private focused = false;
  // Ανοίχτηκε από τον χρήστη: το focus πάει στον συντάκτη μόλις εμφανιστεί.
  private wantFocus = false;

  readonly other = computed(() => this.conversation()?.other ?? this.person());

  readonly seenBy = computed(() => {
    const conversation = this.conversation();
    if (!conversation?.otherReadAt) {
      return null;
    }
    const other = conversation.other;
    const name = other?.fullName ?? this.i18n.t('user.deleted');
    return {
      src: profilePicture(other ?? { uuid: conversation.uuid, avatar: null }),
      label: this.i18n.t('chat.seenBy', { name, time: this.i18n.date(conversation.otherReadAt, true) }),
    };
  });

  readonly rows = computed<MessageRow[]>(() => {
    const list = this.messages();
    const readAt = this.conversation()?.otherReadAt;
    const read = readAt ? new Date(readAt).getTime() : -Infinity;
    const lastOne = list.at(-1);
    let seenId: number | null = null;
    // Μόνο στα δικά μου μηνύματα στο τέλος· αν απάντησε, τα είδε.
    for (let i = list.length - 1; i >= 0 && list[i].mine; i--) {
      if (new Date(list[i].sentAt).getTime() <= read) {
        seenId = list[i].id;
        break;
      }
    }
    const sentId = lastOne?.mine && lastOne.id !== seenId ? lastOne.id : null;
    return list.map((message, index) => {
      const day = this.i18n.date(message.sentAt);
      const previousDay = index > 0 ? this.i18n.date(list[index - 1].sentAt) : null;
      const next = list[index + 1];
      return {
        message,
        day: day !== previousDay ? day : null,
        last: !next || next.mine !== message.mine || this.i18n.date(next.sentAt) !== day,
        seen: message.id === seenId,
        sent: message.id === sentId,
      };
    });
  });

  // ο συντάκτης
  readonly text = signal('');
  readonly file = signal<File | null>(null);
  readonly sending = signal(false);
  private readonly sendError = signal<unknown>(null);
  readonly fileError = signal<string | null>(null);
  readonly sendErrorMessage = computed(
    () => this.fileError() ?? (this.sendError() ? apiErrorMessage(this.sendError(), this.i18n) : null),
  );
  readonly canSend = computed(() => !this.sending() && (!!this.text().trim() || !!this.file()));

  readonly confirmDelete = signal(false);
  readonly working = signal(false);

  // Μικρογραφίες εικόνων και η προβολή αρχείου.
  readonly images = signal<Record<number, string>>({});
  readonly preview = signal<FilePreviewItem | null>(null);
  private readonly urls = new Set<string>();

  private readonly body = viewChild<ElementRef<HTMLElement>>('body');
  private readonly input = viewChild<ElementRef<HTMLTextAreaElement>>('composer');
  private requested: string | null = null;

  constructor() {
    this.chat.events$.pipe(takeUntilDestroyed()).subscribe((event) => this.onEvent(event));

    effect(() => {
      const uuid = this.uuid();
      untracked(() => this.load(uuid));
    });

    effect(() => {
      if (this.focusAt()) {
        untracked(() => setTimeout(() => this.focus()));
      }
    });

    // Οι εικόνες των μηνυμάτων φορτώνουν με το token, όχι με σκέτο <img src>.
    effect(() => {
      const uuid = this.uuid();
      for (const message of this.messages()) {
        if (message.file?.contentType.startsWith('image/')) {
          untracked(() => this.loadImage(uuid, message));
        }
      }
    });

    inject(DestroyRef).onDestroy(() => this.urls.forEach((url) => URL.revokeObjectURL(url)));
  }

  name(person: { fullName: string | null } | null): string {
    return person?.fullName ?? this.i18n.t('user.deleted');
  }

  time(value: string): string {
    return this.i18n.date(value, true).slice(-5);
  }

  focus(): void {
    this.input()?.nativeElement.focus();
  }

  onFocusIn(): void {
    this.focused = true;
    if (this.pendingRead()) {
      this.markRead();
    }
  }

  onFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (!next || !this.host.nativeElement.contains(next)) {
      this.focused = false;
    }
  }

  // μηνύματα

  loadOlder(): void {
    const uuid = this.uuid();
    const first = this.messages()[0];
    if (!first || this.loadingOlder() || !this.hasOlder()) {
      return;
    }
    this.loadingOlder.set(true);
    const element = this.body()?.nativeElement;
    const before = element ? element.scrollHeight - element.scrollTop : 0;
    this.service.messages(uuid, first.id).subscribe({
      next: (older) => {
        if (this.uuid() !== uuid) {
          return;
        }
        this.hasOlder.set(older.length >= PAGE_SIZE);
        this.messages.update((list) => [...older.filter((m) => !list.some((x) => x.id === m.id)), ...list]);
        this.loadingOlder.set(false);
        // Η θέση μένει εκεί που ήταν· τα παλιά μηνύματα μπαίνουν από πάνω.
        setTimeout(() => {
          if (element) {
            element.scrollTop = element.scrollHeight - before;
          }
        });
      },
      error: () => this.loadingOlder.set(false),
    });
  }

  // Μια εικόνα που φόρτωσε μεγαλώνει τη συνομιλία· όποιος ήταν στο τέλος μένει εκεί.
  onImageLoad(): void {
    const element = this.body()?.nativeElement;
    if (element && element.scrollHeight - element.scrollTop - element.clientHeight < 320) {
      element.scrollTop = element.scrollHeight;
    }
  }

  onScroll(): void {
    const element = this.body()?.nativeElement;
    if (element && element.scrollTop < 60) {
      this.loadOlder();
    }
  }

  onKey(event: KeyboardEvent): void {
    // Enter στέλνει, Shift+Enter αλλάζει γραμμή.
    if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      event.preventDefault();
      this.send();
    }
  }

  insertEmoji(emoji: string): void {
    const element = this.input()?.nativeElement;
    const value = this.text();
    const start = element?.selectionStart ?? value.length;
    const end = element?.selectionEnd ?? value.length;
    const next = value.slice(0, start) + emoji + value.slice(end);
    if (next.length > this.maxLength) {
      return;
    }
    this.onText(next);
    if (element) {
      element.value = next;
      element.setSelectionRange(start + emoji.length, start + emoji.length);
    }
  }

  onlyEmoji(body: string): boolean {
    return isOnlyEmoji(body);
  }

  onText(value: string): void {
    this.text.set(value);
    this.sendError.set(null);
  }

  pickFile(event: Event): void {
    const target = event.target as HTMLInputElement;
    const file = target.files?.[0] ?? null;
    target.value = '';
    this.sendError.set(null);
    if (!file) {
      return;
    }
    if (!this.typeOf(file)) {
      this.fileError.set(this.i18n.t('chat.fileType'));
      return;
    }
    if (file.size > MAX_ATTACHMENT_BYTES) {
      this.fileError.set(this.i18n.t('chat.fileSize'));
      return;
    }
    this.fileError.set(null);
    this.file.set(file);
    this.focus();
  }

  removeFile(): void {
    this.file.set(null);
    this.fileError.set(null);
  }

  send(): void {
    const uuid = this.uuid();
    if (!this.conversation() || !this.canSend()) {
      return;
    }
    this.sending.set(true);
    this.sendError.set(null);
    this.service.send(uuid, this.text(), this.file()).subscribe({
      next: (message) => {
        this.sending.set(false);
        this.text.set('');
        this.file.set(null);
        this.add(message);
        const input = this.input()?.nativeElement;
        if (input) {
          input.value = '';
          input.focus();
        }
      },
      error: (error: unknown) => {
        this.sending.set(false);
        this.sendError.set(error);
      },
    });
  }

  toggleMute(): void {
    const conversation = this.conversation();
    if (!conversation || this.working()) {
      return;
    }
    this.working.set(true);
    this.service.mute(conversation.uuid, !conversation.muted).subscribe({
      next: (updated) => {
        this.working.set(false);
        this.setConversation(updated);
        this.chat.refreshUnread();
      },
      error: (error: unknown) => {
        this.working.set(false);
        this.error.set(error);
      },
    });
  }

  remove(): void {
    const uuid = this.uuid();
    if (this.working()) {
      return;
    }
    this.working.set(true);
    this.service.remove(uuid).subscribe({
      next: () => {
        this.working.set(false);
        this.confirmDelete.set(false);
        this.chat.refreshUnread();
        this.removed.emit(uuid);
      },
      error: (error: unknown) => {
        this.working.set(false);
        this.error.set(error);
      },
    });
  }

  // αρχεία

  fileIcon(file: MessageFile): string {
    if (file.contentType === 'application/pdf') return 'picture_as_pdf';
    if (file.contentType.startsWith('image/')) return 'image';
    return file.contentType.includes('spreadsheet') ? 'table_chart' : 'description';
  }

  size(bytes: number): string {
    return bytes >= 1024 * 1024
      ? this.i18n.t('chat.sizeMb', { size: this.i18n.percent(Math.round((bytes / 1024 / 1024) * 10) / 10) })
      : this.i18n.t('chat.sizeKb', { size: Math.max(1, Math.round(bytes / 1024)) });
  }

  // PDF και εικόνες ανοίγουν εδώ· Word και Excel κατεβαίνουν.
  openFile(message: ChatMessage): void {
    const file = message.file;
    if (!file) {
      return;
    }
    this.service.file(this.uuid(), message.id).subscribe({
      next: (blob) => {
        const url = this.objectUrl(new Blob([blob], { type: file.contentType }));
        if (previewable(file)) {
          const frame =
            file.contentType === 'application/pdf' ? this.sanitizer.bypassSecurityTrustResourceUrl(url) : null;
          this.preview.set({ name: file.name, url, frame });
        } else {
          this.download(url, file.name);
        }
      },
      error: (error: unknown) => this.error.set(error),
    });
  }

  downloadPreview(): void {
    const preview = this.preview();
    if (preview) {
      this.download(preview.url, preview.name);
    }
  }

  closePreview(): void {
    this.preview.set(null);
  }

  // εσωτερικά

  private load(uuid: string): void {
    this.requested = uuid;
    this.confirmDelete.set(false);
    this.error.set(null);
    this.sendError.set(null);
    this.fileError.set(null);
    this.closePreview();
    this.conversation.set(null);
    this.messages.set([]);
    this.text.set('');
    this.file.set(null);
    this.pendingRead.set(false);
    this.wantFocus = this.autofocus();
    this.loading.set(true);
    // Η κύλιση στο τέλος, όταν έρθουν και τα δύο: ο συντάκτης εμφανίζεται με τη συνομιλία.
    let pending = 2;
    const done = () => {
      if (--pending === 0 && this.requested === uuid) {
        this.scrollToEnd();
      }
    };
    this.service.get(uuid).subscribe({
      next: (conversation) => {
        if (this.requested === uuid) {
          this.setConversation(conversation);
          if (this.mode() === 'window' && conversation.unread > 0) {
            this.seen();
          }
          this.focusWhenReady();
        }
        done();
      },
      error: (error: unknown) => {
        if (this.requested === uuid) {
          this.loading.set(false);
          this.error.set(error);
        }
        done();
      },
    });
    this.service.messages(uuid).subscribe({
      next: (messages) => {
        if (this.requested !== uuid) {
          return;
        }
        this.messages.set(messages);
        this.hasOlder.set(messages.length >= PAGE_SIZE);
        this.loading.set(false);
        if (this.mode() === 'page') {
          this.markRead();
        }
        this.scrollToEnd();
        this.focusWhenReady();
        done();
      },
      error: () => {
        this.loading.set(false);
        done();
      },
    });
  }

  private onEvent(event: ChatEvent): void {
    if (event.conversation !== this.uuid()) {
      return;
    }
    if (event.name === 'message' && event.message) {
      this.add(event.message);
      if (!event.message.mine) {
        this.seen();
      }
    } else if (event.name === 'read' && event.readAt) {
      const conversation = this.conversation();
      if (conversation) {
        this.setConversation({ ...conversation, otherReadAt: event.readAt });
      }
    } else if (event.name === 'changed') {
      this.service.get(this.uuid()).subscribe({ next: (c) => this.setConversation(c), error: () => undefined });
    }
  }

  private add(message: ChatMessage): void {
    if (this.messages().some((m) => m.id === message.id)) {
      return;
    }
    const element = this.body()?.nativeElement;
    const atEnd = !element || element.scrollHeight - element.scrollTop - element.clientHeight < 120;
    this.messages.update((list) => [...list, message]);
    const conversation = this.conversation();
    if (conversation) {
      this.setConversation({ ...conversation, lastMessage: message, lastMessageAt: message.sentAt });
    }
    if (atEnd || message.mine) {
      this.scrollToEnd();
    }
  }

  private focusWhenReady(): void {
    setTimeout(() => {
      const input = this.input()?.nativeElement;
      if (this.wantFocus && input) {
        this.wantFocus = false;
        input.focus();
      }
    });
  }

  // Η σελίδα διαβάζει αμέσως· το παράθυρο όταν έχει focus ή το άνοιξε ο χρήστης.
  private seen(): void {
    if (this.mode() === 'page' || this.focused || this.wantFocus) {
      this.markRead();
    } else {
      this.pendingRead.set(true);
    }
  }

  private markRead(): void {
    if (typeof document !== 'undefined' && document.visibilityState === 'hidden') {
      this.pendingRead.set(true);
      return;
    }
    this.pendingRead.set(false);
    const conversation = this.conversation();
    if (conversation?.unread) {
      this.setConversation({ ...conversation, unread: 0 });
    }
    this.service.markRead(this.uuid()).subscribe({ next: () => this.chat.refreshUnread(), error: () => undefined });
  }

  private setConversation(conversation: Conversation): void {
    this.conversation.set(conversation);
    this.changed.emit(conversation);
  }

  private loadImage(uuid: string, message: ChatMessage): void {
    if (this.images()[message.id] !== undefined) {
      return;
    }
    this.images.update((map) => ({ ...map, [message.id]: '' }));
    this.service.file(uuid, message.id).subscribe({
      next: (blob) => {
        const url = this.objectUrl(new Blob([blob], { type: message.file?.contentType }));
        this.images.update((map) => ({ ...map, [message.id]: url }));
      },
      error: () => undefined,
    });
  }

  private objectUrl(blob: Blob): string {
    const url = URL.createObjectURL(blob);
    this.urls.add(url);
    return url;
  }

  private download(url: string, name: string): void {
    const link = document.createElement('a');
    link.href = url;
    link.download = name;
    link.click();
  }

  private typeOf(file: File): string | null {
    if (ATTACHMENT_TYPES.includes(file.type)) {
      return file.type;
    }
    const extension = file.name.split('.').pop()?.toLowerCase() ?? '';
    return EXTENSION_TYPES[extension] ?? null;
  }

  private scrollToEnd(): void {
    setTimeout(() => {
      const element = this.body()?.nativeElement;
      if (element) {
        element.scrollTop = element.scrollHeight;
      }
    });
  }
}
