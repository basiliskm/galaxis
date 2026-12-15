import { Component, ElementRef, inject, input, output, signal, viewChild } from '@angular/core';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';

export interface EmojiGroup {
  key: string;
  icon: string;
  emojis: string[];
}

// Χωρίς σημαίες: στα Windows φαίνονται ως γράμματα.
export const EMOJI_GROUPS: EmojiGroup[] = [
  {
    key: 'chat.emoji.faces',
    icon: '😀',
    emojis: [
      '😀', '😃', '😄', '😁', '😆', '😅', '😂', '🤣', '😊', '😇', '🙂', '😉', '😍', '🥰', '😘', '😋',
      '😜', '🤪', '😎', '🤓', '🥳', '🤩', '🤗', '🤔', '🤨', '😐', '😏', '🙄', '😬', '😴', '😮', '😲',
      '😳', '🥺', '😢', '😭', '😤', '😡', '🤯', '😱', '🤫', '😷',
    ],
  },
  {
    key: 'chat.emoji.hands',
    icon: '👍',
    emojis: [
      '👍', '👎', '👌', '✌️', '🤞', '🤝', '👏', '🙌', '🙏', '💪', '👋', '🤙', '☝️', '👉', '✍️', '👀',
      '🫡', '🤷', '🙋', '🙆', '💁', '🧑‍💻',
    ],
  },
  {
    key: 'chat.emoji.symbols',
    icon: '❤️',
    emojis: [
      '❤️', '🧡', '💛', '💚', '💙', '💜', '🖤', '🤍', '💯', '✨', '🔥', '⭐', '🌟', '💥', '🎉', '🎊',
      '🏆', '🥇', '✅', '❌', '⚡', '💡',
    ],
  },
  {
    key: 'chat.emoji.work',
    icon: '💼',
    emojis: [
      '💼', '💻', '🖥️', '⌨️', '📱', '📄', '📎', '📅', '⏰', '☕', '🍕', '🚀', '🛰️', '🪐', '🌍', '📈',
      '📊', '🐛', '🔧', '⚙️', '🔒', '🔑', '📧', '💬', '🎯', '🧠', '🤖',
    ],
  },
];

// Το κουμπί με τη φατσούλα: ανοίγει τα emoji πάνω από το πεδίο του μηνύματος.
@Component({
  selector: 'app-emoji-picker',
  imports: [TranslatePipe],
  templateUrl: './emoji-picker.html',
  styleUrl: './emoji-picker.css',
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(keydown.escape)': 'close(true, $event)',
  },
})
export class EmojiPicker {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly disabled = input(false);
  readonly picked = output<string>();

  readonly groups = EMOJI_GROUPS;
  readonly open = signal(false);
  readonly group = signal(EMOJI_GROUPS[0]);

  private readonly button = viewChild.required<ElementRef<HTMLButtonElement>>('button');

  toggle(): void {
    this.open.update((open) => !open);
  }

  pick(emoji: string): void {
    this.picked.emit(emoji);
  }

  close(focusButton: boolean, event?: Event): void {
    if (!this.open()) {
      return;
    }
    event?.stopPropagation();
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
}
