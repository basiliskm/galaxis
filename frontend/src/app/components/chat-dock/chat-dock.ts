import { Component, computed, inject } from '@angular/core';

import { ChatDockService, DockChat } from '../../core/chat/chat-dock.service';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { profilePicture } from '../../shared/avatars';
import { ChatMenu } from '../chat-menu/chat-menu';
import { ChatThread } from '../chat-thread/chat-thread';

// Κάτω δεξιά: τα ανοιχτά παράθυρα και, στην άκρη, τα κεφάλια όσων κατέβηκαν και το κουμπί των συνομιλιών.
@Component({
  selector: 'app-chat-dock',
  imports: [TranslatePipe, ChatMenu, ChatThread],
  templateUrl: './chat-dock.html',
  styleUrl: './chat-dock.css',
})
export class ChatDock {
  protected readonly dock = inject(ChatDockService);
  private readonly i18n = inject(I18nService);

  readonly visible = computed(() => this.dock.enabled() && !this.dock.onMessagesPage());

  name(chat: DockChat): string {
    return chat.person?.fullName ?? this.i18n.t('user.deleted');
  }

  avatar(chat: DockChat): string {
    return profilePicture(chat.person ?? { uuid: chat.uuid, avatar: null });
  }

  headLabel(chat: DockChat): string {
    const name = this.name(chat);
    return chat.unread
      ? this.i18n.t('chat.headUnread', { name, count: chat.unread })
      : this.i18n.t('chat.openChat', { name });
  }
}
