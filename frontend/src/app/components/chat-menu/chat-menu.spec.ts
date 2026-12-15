import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { ChatDockService } from '../../core/chat/chat-dock.service';
import { ChatEventsService } from '../../core/chat/chat-events.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { Conversation } from '../../shared/interfaces/conversation';
import { ConversationService } from '../../shared/services/conversation.service';
import { ChatMenu } from './chat-menu';

const ANNA = { uuid: 'u-2', fullName: 'Anna Recruiter', avatar: null };
const CONVERSATION = {
  uuid: 'c-1', other: ANNA, company: { id: 7, name: 'Orbit Pay', logo: null }, recruiter: false, muted: false,
  unread: 1, lastMessage: null, lastMessageAt: null, otherReadAt: null,
} as Conversation;

describe('ChatMenu', () => {
  let fixture: ComponentFixture<ChatMenu>;
  let open: ReturnType<typeof vi.fn>;

  function render(unread: number): HTMLElement {
    open = vi.fn();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [ChatMenu],
      providers: [
        provideRouter([]),
        { provide: ChatEventsService, useValue: { unread: signal(unread) } },
        { provide: ChatDockService, useValue: { open } },
        { provide: ConversationService, useValue: { list: () => of([CONVERSATION]) } },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    fixture = TestBed.createComponent(ChatMenu);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the number of conversations that have unread messages', () => {
    const button = render(3).querySelector('.chat-link');

    expect(button?.querySelector('.nav-badge')?.textContent?.trim()).toBe('3');
    expect(button?.getAttribute('aria-label')).toBe('Messages: 3 unread');
    expect(render(12).querySelector('.nav-badge')?.textContent?.trim()).toBe('9+');
    expect(render(0).querySelector('.nav-badge')).toBeNull();
  });

  it('lists the conversations and opens one in a window at the bottom right', () => {
    const menu = render(1);
    menu.querySelector<HTMLButtonElement>('.chat-link')?.click();
    fixture.detectChanges();

    expect(menu.querySelector('.chat-link')?.getAttribute('aria-expanded')).toBe('true');
    expect(menu.querySelector('.panel-all')?.getAttribute('href')).toBe('/messages');
    menu.querySelector<HTMLButtonElement>('button.chat-item')?.click();
    fixture.detectChanges();

    expect(open).toHaveBeenCalledWith('c-1', ANNA);
    expect(menu.querySelector('.chat-panel')).toBeNull();
  });

  it('closes with Escape', () => {
    const menu = render(0);
    menu.querySelector<HTMLButtonElement>('.chat-link')?.click();
    fixture.detectChanges();
    menu.querySelector('.chat-panel')?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();

    expect(menu.querySelector('.chat-panel')).toBeNull();
  });
});
