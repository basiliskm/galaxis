import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject, of } from 'rxjs';

import { ChatEventsService } from '../../core/chat/chat-events.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { ChatEvent, ChatMessage, Conversation } from '../../shared/interfaces/conversation';
import { ConversationService } from '../../shared/services/conversation.service';
import { ChatThread, isOnlyEmoji } from './chat-thread';

const ANNA = { uuid: 'u-2', fullName: 'Anna Recruiter', avatar: null };

function msg(id: number, mine: boolean, body: string): ChatMessage {
  return { id, conversation: 'c-1', sender: mine ? 'u-1' : 'u-2', mine, body, file: null, sentAt: '2026-12-14T09:00:00Z' };
}

const CONVERSATION: Conversation = {
  uuid: 'c-1',
  other: ANNA,
  company: { id: 7, name: 'Orbit Pay', logo: null },
  recruiter: false,
  muted: false,
  unread: 1,
  lastMessage: msg(1, false, 'Hello Stef!'),
  lastMessageAt: '2026-12-14T09:00:00Z',
  otherReadAt: null,
};

// Το παράθυρο κάτω δεξιά: διαβάζεται μόνο όταν πάρει focus.
describe('ChatThread in a window', () => {
  let fixture: ComponentFixture<ChatThread>;
  let events: Subject<ChatEvent>;
  let markRead: ReturnType<typeof vi.fn>;

  function render(autofocus: boolean): HTMLElement {
    events = new Subject<ChatEvent>();
    markRead = vi.fn(() => of(undefined));
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [ChatThread],
      providers: [
        provideRouter([]),
        {
          provide: ConversationService,
          useValue: {
            get: () => of(CONVERSATION),
            messages: () => of([msg(1, false, 'Hello Stef!')]),
            markRead,
          },
        },
        { provide: ChatEventsService, useValue: { events$: events, refreshUnread: vi.fn() } },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    fixture = TestBed.createComponent(ChatThread);
    fixture.componentRef.setInput('uuid', 'c-1');
    fixture.componentRef.setInput('mode', 'window');
    fixture.componentRef.setInput('autofocus', autofocus);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the name, minimizes from the name and closes from the ×', () => {
    const host = render(false);
    const minimized = vi.fn();
    const closed = vi.fn();
    fixture.componentInstance.minimized.subscribe(minimized);
    fixture.componentInstance.closed.subscribe(closed);

    expect(host.classList).toContain('window');
    expect(host.querySelector('.head-who')?.textContent).toContain('Anna Recruiter');
    expect(host.querySelector('.head-who')?.textContent).toContain('Orbit Pay');
    host.querySelector<HTMLButtonElement>('.head-who')?.click();
    host.querySelector<HTMLButtonElement>('[aria-label="Close the conversation"]')?.click();

    expect(minimized).toHaveBeenCalledTimes(1);
    expect(closed).toHaveBeenCalledTimes(1);
  });

  it('lights up while unread, and marks read once it gets focus', () => {
    const host = render(false);

    expect(markRead).not.toHaveBeenCalled();
    expect(host.classList).toContain('fresh');

    host.querySelector<HTMLTextAreaElement>('.composer-input')?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();

    expect(markRead).toHaveBeenCalledWith('c-1');
    expect(host.classList).not.toContain('fresh');

    // με focus, ένα νέο μήνυμα διαβάζεται αμέσως
    markRead.mockClear();
    events.next({ name: 'message', conversation: 'c-1', message: msg(2, false, 'Still there?'), from: ANNA, muted: false, reader: null, readAt: null });
    fixture.detectChanges();
    expect(markRead).toHaveBeenCalledWith('c-1');
    expect(host.querySelectorAll('.row-msg').length).toBe(2);
  });

  it('puts an emoji where the cursor is', () => {
    const host = render(false);
    const input = host.querySelector<HTMLTextAreaElement>('.composer-input')!;
    input.value = 'See you';
    input.dispatchEvent(new Event('input'));
    input.setSelectionRange(3, 3);

    host.querySelector<HTMLButtonElement>('.emoji-toggle')?.click();
    fixture.detectChanges();
    host.querySelector<HTMLButtonElement>('.emoji-tab[aria-label="Gestures"]')?.click();
    fixture.detectChanges();
    host.querySelector<HTMLButtonElement>('.emoji')?.click();
    fixture.detectChanges();

    expect(input.value).toBe('See👍 you');
    expect(input.selectionStart).toBe(3 + '👍'.length);
    expect(host.querySelector('.send')?.hasAttribute('disabled')).toBe(false);
  });
});

describe('isOnlyEmoji', () => {
  it('is true for one to three emoji and nothing else', () => {
    expect(isOnlyEmoji('👍')).toBe(true);
    expect(isOnlyEmoji(' 😂🎉 ❤️ ')).toBe(true);
    expect(isOnlyEmoji('🧑‍💻')).toBe(true);
    expect(isOnlyEmoji('👍👍👍👍')).toBe(false);
    expect(isOnlyEmoji('ok 👍')).toBe(false);
    expect(isOnlyEmoji('123')).toBe(false);
    expect(isOnlyEmoji('')).toBe(false);
  });
});
