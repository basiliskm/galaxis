import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';

import { User } from '../../shared/interfaces/user';
import { ChatEvent } from '../../shared/interfaces/conversation';
import { NotificationLive } from '../../shared/interfaces/notification';
import { ConversationService } from '../../shared/services/conversation.service';
import { AuthService } from '../auth/auth.service';
import { CHAT_FETCH, ChatEventsService, RECONNECT_MS } from './chat-events.service';

const STEF = { uuid: 'u-1', type: 'CANDIDATE', admin: false } as User;
const ADMIN = { uuid: 'u-0', type: null, admin: true } as User;

// Μια απάντηση SSE που στέλνει τα κομμάτια ένα ένα και μετά μένει ανοιχτή.
function stream(chunks: string[]): Response {
  const encoder = new TextEncoder();
  const body = new ReadableStream<Uint8Array>({
    start(controller) {
      chunks.forEach((chunk) => controller.enqueue(encoder.encode(chunk)));
    },
  });
  return new Response(body, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
}

describe('ChatEventsService', () => {
  let user: ReturnType<typeof signal<User | null>>;
  let fetchFn: ReturnType<typeof vi.fn>;
  let unread: ReturnType<typeof vi.fn>;

  function setUp(): ChatEventsService {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        { provide: AuthService, useValue: { user, token: () => (user() ? 'token-1' : null) } },
        { provide: ConversationService, useValue: { unread } },
        { provide: CHAT_FETCH, useValue: fetchFn },
      ],
    });
    const service = TestBed.inject(ChatEventsService);
    service.start();
    TestBed.tick();
    return service;
  }

  beforeEach(() => {
    user = signal<User | null>(STEF);
    unread = vi.fn(() => of(2));
    fetchFn = vi.fn();
  });

  afterEach(() => vi.useRealTimers());

  it('connects with the token in the header and passes on every event, even one split in two', async () => {
    const message = {
      conversation: 'c-1',
      message: { id: 5, conversation: 'c-1', sender: 'u-2', mine: false, body: 'Hello', file: null, sentAt: '2026-12-15T09:00:00Z' },
      from: { uuid: 'u-2', fullName: 'Anna R', avatar: null },
      muted: false,
    };
    const json = JSON.stringify(message);
    fetchFn.mockResolvedValue(stream([
      'event:ready\ndata:{}\n\n',
      ':ping\n\n',
      `event:message\ndata:${json.slice(0, 20)}`,
      `${json.slice(20)}\n\nevent:read\ndata:{"conversation":"c-1","reader":"u-2","readAt":"2026-12-15T09:01:00Z"}\n\n`,
    ]));
    const service = setUp();
    const events: ChatEvent[] = [];
    service.events$.subscribe((event) => events.push(event));

    await vi.waitFor(() => expect(events.length).toBe(2));
    const [url, init] = fetchFn.mock.calls[0] as [string, RequestInit];
    expect(url).toMatch(/\/api\/events$/);
    expect((init.headers as Record<string, string>)['Authorization']).toBe('Bearer token-1');
    expect(events[0]).toMatchObject({ name: 'message', conversation: 'c-1', message: { body: 'Hello' } });
    expect(events[1]).toMatchObject({ name: 'read', readAt: '2026-12-15T09:01:00Z' });
    // Το «ready» φέρνει το σήμα της μπάρας.
    expect(service.unread()).toBe(2);
  });

  it('passes the notifications on their own stream: a new one, and a sync at the connection and after a read', async () => {
    const notification = { uuid: 'n-1', type: 'NEW_APPLICATION', status: 'SUBMITTED', read: false };
    fetchFn.mockResolvedValue(stream([
      'event:ready\ndata:{}\n\n',
      `event:notification\ndata:${JSON.stringify(notification)}\n\n`,
      'event:notifications\ndata:{}\n\n',
      'event:notification\ndata:{broken\n\n',
    ]));
    const service = setUp();
    const live: NotificationLive[] = [];
    const chat: ChatEvent[] = [];
    service.notifications$.subscribe((event) => live.push(event));
    service.events$.subscribe((event) => chat.push(event));

    await vi.waitFor(() => expect(live.length).toBe(3));
    expect(live[0]).toEqual({ kind: 'sync' });
    expect(live[1]).toEqual({ kind: 'new', notification });
    expect(live[2]).toEqual({ kind: 'sync' });
    // Δεν μπερδεύονται με τα μηνύματα των συνομιλιών.
    expect(chat).toEqual([]);
  });

  it('does not connect for a visitor or an administrator, and stops at the logout', () => {
    fetchFn.mockReturnValue(new Promise(() => undefined));
    user.set(null);
    setUp();
    expect(fetchFn).not.toHaveBeenCalled();

    user.set(ADMIN);
    TestBed.tick();
    expect(fetchFn).not.toHaveBeenCalled();

    user.set(STEF);
    TestBed.tick();
    expect(fetchFn).toHaveBeenCalledTimes(1);
    const signalOf = (fetchFn.mock.calls[0][1] as RequestInit).signal as AbortSignal;

    user.set(null);
    TestBed.tick();
    expect(signalOf.aborted).toBe(true);
  });

  it('tries again after a lost connection, but not after a 401', async () => {
    vi.useFakeTimers();
    fetchFn.mockRejectedValueOnce(new TypeError('offline')).mockReturnValue(new Promise(() => undefined));
    setUp();
    await vi.advanceTimersByTimeAsync(RECONNECT_MS[0] - 1);
    expect(fetchFn).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(fetchFn).toHaveBeenCalledTimes(2);

    fetchFn.mockReset();
    fetchFn.mockResolvedValue(new Response(null, { status: 401 }));
    user.set({ ...STEF, uuid: 'u-3' });
    TestBed.tick();
    await vi.advanceTimersByTimeAsync(RECONNECT_MS[RECONNECT_MS.length - 1] * 2);
    expect(fetchFn).toHaveBeenCalledTimes(1);
  });
});
