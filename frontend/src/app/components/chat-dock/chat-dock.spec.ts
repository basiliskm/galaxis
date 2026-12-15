import { computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { ChatDockService, DockChat } from '../../core/chat/chat-dock.service';
import { ChatEventsService } from '../../core/chat/chat-events.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { ConversationService } from '../../shared/services/conversation.service';
import { ChatDock } from './chat-dock';

const ANNA = { uuid: 'u-2', fullName: 'Anna Recruiter', avatar: null };

describe('ChatDock', () => {
  function render(chats: DockChat[], onMessagesPage = false) {
    const state = signal(chats);
    const dock = {
      chats: state,
      windows: computed(() => state().filter((c) => !c.minimized)),
      heads: computed(() => state().filter((c) => c.minimized)),
      enabled: signal(true),
      onMessagesPage: signal(onMessagesPage),
      open: vi.fn(),
      close: vi.fn(),
      minimize: vi.fn(),
      remember: vi.fn(),
    };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [ChatDock],
      providers: [
        provideRouter([]),
        { provide: ChatDockService, useValue: dock },
        { provide: ChatEventsService, useValue: { unread: signal(0) } },
        { provide: ConversationService, useValue: {} },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(ChatDock);
    fixture.detectChanges();
    return { page: fixture.nativeElement as HTMLElement, dock };
  }

  const head: DockChat = { uuid: 'c-1', person: ANNA, minimized: true, byUser: false, unread: 2, preview: 'Hello!', focusAt: 0 };

  it('shows a chat head with the unread count and the new message beside it', () => {
    const { page, dock } = render([head]);

    expect(page.querySelector('.head-badge')?.textContent?.trim()).toBe('2');
    expect(page.querySelector('.head-btn')?.getAttribute('aria-label')).toBe('Anna Recruiter: 2 new, open the conversation');
    expect(page.querySelector('.head-preview')?.textContent).toContain('Hello!');

    page.querySelector<HTMLButtonElement>('.head-btn')?.click();
    page.querySelector<HTMLButtonElement>('.head-close')?.click();
    expect(dock.open).toHaveBeenCalledWith('c-1', ANNA);
    expect(dock.close).toHaveBeenCalledWith('c-1');
  });

  it('has the conversations button even with no chat open', () => {
    const { page } = render([]);

    expect(page.querySelector('.rail app-chat-menu .chat-link')?.getAttribute('aria-label')).toBe('Messages');
    expect(page.querySelector('.heads')).toBeNull();
  });

  it('hides everything on the messages page', () => {
    expect(render([head], true).page.querySelector('.dock')).toBeNull();
  });
});
