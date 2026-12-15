import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Subject, of } from 'rxjs';

import { ChatEventsService } from '../../core/chat/chat-events.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { ChatEvent, ChatMessage, Conversation } from '../../shared/interfaces/conversation';
import { ConversationService } from '../../shared/services/conversation.service';
import { MessagesPage } from './messages';

const ANNA = { uuid: 'u-2', fullName: 'Anna Recruiter', avatar: null };

function msg(id: number, mine: boolean, body: string | null, sentAt = '2026-12-14T09:00:00Z'): ChatMessage {
  return { id, conversation: 'c-1', sender: mine ? 'u-1' : 'u-2', mine, body, file: null, sentAt };
}

function conversation(uuid: string, options: Partial<Conversation> = {}): Conversation {
  return {
    uuid,
    other: ANNA,
    company: { id: 7, name: 'Orbit Pay', logo: null },
    recruiter: false,
    muted: false,
    unread: 0,
    lastMessage: msg(2, true, 'Thank you!'),
    lastMessageAt: '2026-12-14T09:05:00Z',
    otherReadAt: null,
    ...options,
  };
}

describe('MessagesPage', () => {
  let fixture: ComponentFixture<MessagesPage>;
  let events: Subject<ChatEvent>;
  let service: Record<string, ReturnType<typeof vi.fn>>;
  let thread: ChatMessage[];

  function render(uuid?: string, list: Conversation[] = [conversation('c-1', { unread: 2 }), conversation('c-2', { muted: true })]) {
    events = new Subject<ChatEvent>();
    service = {
      list: vi.fn(() => of(list)),
      get: vi.fn((id: string) => of(list.find((c) => c.uuid === id) ?? conversation(id))),
      messages: vi.fn(() => of(thread)),
      send: vi.fn((_: string, body: string) => of(msg(10, true, body, new Date().toISOString()))),
      markRead: vi.fn(() => of(undefined)),
      mute: vi.fn((id: string, muted: boolean) => of(conversation(id, { muted }))),
      remove: vi.fn(() => of(undefined)),
      file: vi.fn(() => of(new Blob(['x']))),
    };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [MessagesPage],
      providers: [
        provideRouter([]),
        { provide: ConversationService, useValue: service },
        {
          provide: ChatEventsService,
          useValue: { events$: events, refreshUnread: vi.fn() },
        },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    fixture = TestBed.createComponent(MessagesPage);
    if (uuid) {
      fixture.componentRef.setInput('uuid', uuid);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    thread = [msg(1, false, 'Hello Stef!', '2026-12-14T09:00:00Z'), msg(2, true, 'Thank you!', '2026-12-14T09:05:00Z')];
  });

  it('lists the conversations, the unread ones in bold and the muted ones with a bell', () => {
    const page = render();
    const items = page.querySelectorAll('.chat-item');

    expect(items.length).toBe(2);
    expect(items[0].classList).toContain('unread');
    expect(items[0].textContent).toContain('Anna Recruiter');
    expect(items[0].textContent).toContain('Orbit Pay');
    expect(items[0].textContent).toContain('You: Thank you!');
    expect(items[0].querySelector('.unread-count')?.textContent?.trim()).toBe('2');
    expect(items[1].querySelector('.muted-icon')).not.toBeNull();
    expect(page.querySelector('.thread-empty')?.textContent).toContain('Choose a conversation.');
    expect(page.querySelector('.messenger')?.classList).not.toContain('has-open');
  });

  it('shows the thread, mine on the right, and marks it read', () => {
    const page = render('c-1');
    const rows = page.querySelectorAll('.row-msg');

    expect(rows.length).toBe(2);
    expect(rows[0].classList).not.toContain('mine');
    expect(rows[0].querySelector('.bubble-avatar')).not.toBeNull();
    expect(rows[1].classList).toContain('mine');
    expect(page.querySelector('.day')?.textContent).toContain('14/12/2026');
    expect(service['markRead']).toHaveBeenCalledWith('c-1');
    expect(page.querySelector('.chat-item.active')?.classList).not.toContain('unread');
    expect(page.querySelector('.messenger')?.classList).toContain('has-open');
  });

  it('shows the photo of the other person under what they read, and ✓ under what they have not read yet', () => {
    thread = [...thread, msg(3, true, 'Talk soon', '2026-12-14T09:07:00Z')];
    const page = render('c-1', [
      conversation('c-1', { otherReadAt: '2026-12-14T09:06:00Z', lastMessage: msg(3, true, 'Talk soon', '2026-12-14T09:07:00Z') }),
    ]);
    const mine = () => page.querySelectorAll('.row-msg.mine');

    expect(mine()[0].querySelector('.seen-avatar')?.getAttribute('alt')).toContain('Seen by Anna Recruiter');
    expect(mine()[1].querySelector('.seen-avatar')).toBeNull();
    expect(mine()[1].querySelector('.sent-icon')?.getAttribute('aria-label')).toBe('Sent');
    expect(page.querySelector('.chat-item .sent-icon')).not.toBeNull();

    // το διάβασε τώρα: η φωτογραφία κατεβαίνει στο τελευταίο, και στη λίστα
    events.next({ name: 'read', conversation: 'c-1', message: null, from: null, muted: false, reader: 'u-2', readAt: '2026-12-14T09:08:00Z' });
    fixture.detectChanges();

    expect(page.querySelectorAll('.row-msg.mine .seen-avatar').length).toBe(1);
    expect(mine()[1].querySelector('.seen-avatar')).not.toBeNull();
    expect(page.querySelector('.row-msg .sent-icon')).toBeNull();
    expect(page.querySelector('.chat-item .seen-avatar')).not.toBeNull();
  });

  it('shows no mark once the other person answered', () => {
    thread = [msg(2, true, 'Thank you!', '2026-12-14T09:05:00Z'), msg(4, false, 'Welcome', '2026-12-14T09:06:00Z')];
    const page = render('c-1', [conversation('c-1')]);

    expect(page.querySelector('.row-msg .seen-avatar, .row-msg .sent-icon')).toBeNull();
  });

  it('sends with Enter and adds a message that arrives live', () => {
    const page = render('c-1');
    const input = page.querySelector<HTMLTextAreaElement>('.composer-input')!;
    input.value = 'See you on Monday';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    fixture.detectChanges();

    expect(service['send']).toHaveBeenCalledWith('c-1', 'See you on Monday', null);
    expect(page.querySelectorAll('.row-msg').length).toBe(3);
    expect(input.value).toBe('');

    service['markRead'].mockClear();
    events.next({
      name: 'message', conversation: 'c-1', message: { ...msg(11, false, 'Great!'), sentAt: new Date().toISOString() },
      from: ANNA, muted: false, reader: null, readAt: null,
    });
    // το ίδιο μήνυμα δεύτερη φορά δεν διπλασιάζεται
    events.next({
      name: 'message', conversation: 'c-1', message: msg(10, true, 'See you on Monday'),
      from: ANNA, muted: false, reader: null, readAt: null,
    });
    fixture.detectChanges();

    expect(page.querySelectorAll('.row-msg').length).toBe(4);
    expect(page.querySelector('.row-msg:last-child .bubble')?.textContent).toContain('Great!');
    expect(service['markRead']).toHaveBeenCalledWith('c-1');
  });

  it('refuses a file of the wrong type before sending it', () => {
    const page = render('c-1');
    const picker = page.querySelector<HTMLInputElement>('input[type=file]')!;
    Object.defineProperty(picker, 'files', { value: [new File(['MZ'], 'setup.exe', { type: 'application/x-msdownload' })] });
    picker.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(page.querySelector('.composer-error')?.textContent).toContain('PDF, an image');
    expect(page.querySelector('.chosen')).toBeNull();
    expect(page.querySelector<HTMLButtonElement>('.send')?.disabled).toBe(true);
  });

  it('mutes, and deletes for me only after a confirmation', () => {
    const page = render('c-1');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const [mute, trash] = Array.from(page.querySelectorAll<HTMLButtonElement>('.head-actions .icon-btn'));

    mute.click();
    fixture.detectChanges();
    expect(service['mute']).toHaveBeenCalledWith('c-1', true);
    expect(page.querySelector('.head-actions .icon-btn')?.getAttribute('aria-pressed')).toBe('true');

    trash.click();
    fixture.detectChanges();
    expect(service['remove']).not.toHaveBeenCalled();
    expect(page.querySelector('.confirm-text')?.textContent).toContain('Delete this conversation?');

    page.querySelector<HTMLButtonElement>('.confirm-bar .btn-danger')?.click();
    fixture.detectChanges();
    expect(service['remove']).toHaveBeenCalledWith('c-1');
    expect(navigate).toHaveBeenCalledWith(['/messages']);
    expect(page.querySelectorAll('.chat-item').length).toBe(1);
  });

  it('moves another conversation to the top when a message arrives in it', () => {
    const page = render('c-1', [conversation('c-1'), conversation('c-2', { lastMessage: null })]);
    events.next({
      name: 'message', conversation: 'c-2', message: { ...msg(20, false, 'Any news?'), conversation: 'c-2' },
      from: ANNA, muted: false, reader: null, readAt: null,
    });
    fixture.detectChanges();
    const first = page.querySelector('.chat-item');

    expect(first?.getAttribute('href')).toBe('/messages/c-2');
    expect(first?.textContent).toContain('Any news?');
    expect(first?.querySelector('.unread-count')?.textContent?.trim()).toBe('1');
  });

  it('opens a PDF in the preview and closes it with Escape', () => {
    thread = [{ ...msg(3, false, null), file: { name: 'offer.pdf', contentType: 'application/pdf', sizeBytes: 2048 } }];
    const page = render('c-1');
    globalThis.URL.createObjectURL ??= () => 'blob:x';
    globalThis.URL.revokeObjectURL ??= () => undefined;

    expect(page.querySelector('.att-file')?.textContent).toContain('offer.pdf');
    expect(page.querySelector('.att-size')?.textContent).toContain('2 KB');
    page.querySelector<HTMLButtonElement>('.att-file')?.click();
    fixture.detectChanges();
    expect(page.querySelector('app-file-preview iframe')).not.toBeNull();

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(page.querySelector('app-file-preview')).toBeNull();
  });
});
