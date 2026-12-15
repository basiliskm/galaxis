import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Subject } from 'rxjs';

import { ChatEvent, ChatMessage } from '../../shared/interfaces/conversation';
import { AuthService } from '../auth/auth.service';
import { User } from '../../shared/interfaces/user';
import { ChatDockService, DOCK_STORAGE_KEY, PREVIEW_MS } from './chat-dock.service';
import { ChatEventsService } from './chat-events.service';

@Component({ template: '' })
class Blank {}

const ANNA = { uuid: 'u-2', fullName: 'Anna Recruiter', avatar: null };
const STEF = { uuid: 'u-1', type: 'CANDIDATE', admin: false } as User;

function incoming(conversation: string, options: Partial<ChatEvent> = {}): ChatEvent {
  const message: ChatMessage = { id: 1, conversation, sender: 'u-2', mine: false, body: 'Hello!', file: null, sentAt: '2026-12-15T09:00:00Z' };
  return { name: 'message', conversation, message, from: ANNA, muted: false, reader: null, readAt: null, ...options };
}

describe('ChatDockService', () => {
  let events: Subject<ChatEvent>;
  let user: ReturnType<typeof signal<User | null>>;

  function create(width = 1440): ChatDockService {
    Object.defineProperty(window, 'innerWidth', { value: width, configurable: true });
    events = new Subject<ChatEvent>();
    user = signal<User | null>(STEF);
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'messages', component: Blank }]),
        { provide: AuthService, useValue: { user } },
        { provide: ChatEventsService, useValue: { events$: events } },
      ],
    });
    const dock = TestBed.inject(ChatDockService);
    TestBed.tick();
    return dock;
  }

  beforeEach(() => sessionStorage.clear());
  afterEach(() => vi.useRealTimers());

  it('opens up to three windows, and the oldest one becomes a chat head', () => {
    const dock = create(1440);
    ['c-1', 'c-2', 'c-3', 'c-4'].forEach((uuid) => dock.open(uuid, ANNA));

    expect(dock.windows().map((c) => c.uuid)).toEqual(['c-2', 'c-3', 'c-4']);
    expect(dock.heads().map((c) => c.uuid)).toEqual(['c-1']);

    dock.open('c-1');
    expect(dock.windows().map((c) => c.uuid)).toEqual(['c-3', 'c-4', 'c-1']);
    expect(dock.heads()[0].person).toEqual(ANNA);
  });

  it('pops a window open for a new message, but not for my own, a muted one or on the messages page', async () => {
    const dock = create(1440);
    events.next(incoming('c-1', { message: { ...incoming('c-1').message!, mine: true } }));
    events.next(incoming('c-2', { muted: true }));
    expect(dock.chats()).toEqual([]);

    events.next(incoming('c-3'));
    expect(dock.windows().map((c) => c.uuid)).toEqual(['c-3']);
    expect(dock.windows()[0].byUser).toBe(false);

    await TestBed.inject(Router).navigateByUrl('/messages');
    events.next(incoming('c-4'));
    expect(dock.chats().map((c) => c.uuid)).toEqual(['c-3']);
  });

  it('on a phone, a new message waits as a chat head with the text beside it', () => {
    vi.useFakeTimers();
    const dock = create(375);
    events.next(incoming('c-1'));
    events.next(incoming('c-1', { message: { ...incoming('c-1').message!, id: 2, body: 'Are you there?' } }));

    expect(dock.windows()).toEqual([]);
    expect(dock.heads()[0]).toMatchObject({ uuid: 'c-1', unread: 2, preview: 'Are you there?' });

    vi.advanceTimersByTime(PREVIEW_MS);
    expect(dock.heads()[0].preview).toBeNull();

    dock.open('c-1');
    expect(dock.windows()[0]).toMatchObject({ uuid: 'c-1', unread: 0 });
  });

  it('remembers the windows of the same user after a reload, and forgets them on logout', () => {
    let dock = create();
    dock.open('c-1', ANNA);
    dock.open('c-2', ANNA);
    dock.minimize('c-1');
    TestBed.tick();

    dock = create();
    expect(dock.windows().map((c) => c.uuid)).toEqual(['c-2']);
    expect(dock.heads().map((c) => c.uuid)).toEqual(['c-1']);

    user.set(null);
    TestBed.tick();
    expect(dock.chats()).toEqual([]);
    expect(sessionStorage.getItem(DOCK_STORAGE_KEY)).toBeNull();
  });
});
