import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';

import { AppNotification, NotificationLive } from '../../shared/interfaces/notification';
import { User } from '../../shared/interfaces/user';
import { NotificationService } from '../../shared/services/notification.service';
import { AuthService } from '../auth/auth.service';
import { ChatEventsService } from '../chat/chat-events.service';
import { I18nService } from '../i18n/i18n.service';
import { NotificationCenterService } from './notification-center.service';

const STEF = { uuid: 'u-1', type: 'CANDIDATE', admin: false } as User;
const ADMIN = { uuid: 'u-0', type: null, admin: true } as User;
const COMPANY = { id: 7, name: 'Orbit Pay', logo: null };

function note(uuid: string, extra: Partial<AppNotification> = {}): AppNotification {
  return {
    uuid, type: 'APPLICATION_STATUS', status: 'SCREENING', postingUuid: 'p-1', postingTitle: 'Java Developer',
    company: COMPANY, applicationUuid: 'a-1', candidate: null, interviewAt: null,
    createdAt: '2026-12-16T09:00:00Z', read: false, ...extra,
  };
}

describe('NotificationCenterService', () => {
  let user: ReturnType<typeof signal<User | null>>;
  let live: Subject<NotificationLive>;
  let api: { list: ReturnType<typeof vi.fn>; unread: ReturnType<typeof vi.fn>;
    markRead: ReturnType<typeof vi.fn>; markAllRead: ReturnType<typeof vi.fn> };
  let navigate: ReturnType<typeof vi.fn>;

  function setUp(): NotificationCenterService {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        { provide: AuthService, useValue: { user } },
        { provide: ChatEventsService, useValue: { notifications$: live.asObservable() } },
        { provide: NotificationService, useValue: api },
        { provide: Router, useValue: { navigate } },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    const center = TestBed.inject(NotificationCenterService);
    TestBed.tick();
    return center;
  }

  beforeEach(() => {
    user = signal<User | null>(STEF);
    live = new Subject<NotificationLive>();
    navigate = vi.fn(() => Promise.resolve(true));
    api = {
      list: vi.fn(() => of({ content: [note('n-2'), note('n-1', { read: true })], page: 0, size: 10, totalElements: 2, totalPages: 1 })),
      unread: vi.fn(() => of(1)),
      markRead: vi.fn(() => of(note('n-2', { read: true }))),
      markAllRead: vi.fn(() => of(undefined)),
    };
  });

  afterEach(() => vi.useRealTimers());

  it('loads the recent ones and the count for a candidate, and nothing for an administrator', () => {
    const center = setUp();
    expect(api.list).toHaveBeenCalledWith(0, 10);
    expect(center.recent().map((item) => item.uuid)).toEqual(['n-2', 'n-1']);
    expect(center.recentUnread().map((item) => item.uuid)).toEqual(['n-2']);
    expect(center.unread()).toBe(1);
    expect(center.loaded()).toBe(true);

    user.set(ADMIN);
    TestBed.tick();
    expect(center.recent()).toEqual([]);
    expect(center.unread()).toBe(0);
    expect(api.list).toHaveBeenCalledTimes(1);
  });

  it('puts a live notification on top once, and reloads after a sync', () => {
    vi.useFakeTimers();
    const center = setUp();
    live.next({ kind: 'new', notification: note('n-3') });
    live.next({ kind: 'new', notification: note('n-3') });
    expect(center.recent().map((item) => item.uuid)).toEqual(['n-3', 'n-2', 'n-1']);
    expect(center.unread()).toBe(2);

    live.next({ kind: 'sync' });
    live.next({ kind: 'sync' });
    vi.advanceTimersByTime(300);
    expect(api.list).toHaveBeenCalledTimes(2);
    expect(center.unread()).toBe(1);
  });

  it('opens the application and marks it read at once; a notification about the posting opens the job', () => {
    const center = setUp();
    center.open(center.recent()[0]);
    expect(api.markRead).toHaveBeenCalledWith('n-2');
    expect(navigate).toHaveBeenCalledWith(['/applications', 'a-1']);
    expect(center.unread()).toBe(0);
    expect(center.recent()[0].read).toBe(true);

    // ήδη διαβασμένη: καμία κλήση
    center.open(center.recent()[1]);
    expect(api.markRead).toHaveBeenCalledTimes(1);

    center.open(note('n-9', { type: 'POSTING_FILLED', applicationUuid: null, status: null, read: true }));
    expect(navigate).toHaveBeenLastCalledWith(['/jobs', 'p-1']);
  });

  it('marks all read and reloads when the server says no', () => {
    vi.useFakeTimers();
    api.markAllRead.mockReturnValue(throwError(() => new Error('offline')));
    const center = setUp();
    center.markAllRead();
    expect(center.unread()).toBe(0);
    expect(center.recentUnread()).toEqual([]);
    vi.advanceTimersByTime(300);
    expect(api.list).toHaveBeenCalledTimes(2);
  });

  it('writes each notification in words', () => {
    const center = setUp();
    const anna = { uuid: 'u-2', fullName: 'Anna Papa', avatar: null };
    expect(center.text(note('a', { type: 'NEW_APPLICATION', status: 'SUBMITTED', candidate: anna })))
      .toBe('Anna Papa applied for «Java Developer»');
    expect(center.text(note('b', { status: 'OFFERED' }))).toBe('Orbit Pay made you an offer for «Java Developer»');
    expect(center.text(note('c', { status: 'INTERVIEW', interviewAt: '2026-12-20T10:30:00Z' })))
      .toMatch(/^Interview for «Java Developer» at Orbit Pay on 20\/12\/2026 \d\d:30$/);
    expect(center.text(note('d', { status: 'WITHDRAWN', candidate: { ...anna, fullName: null } })))
      .toContain('withdrew the application for «Java Developer»');
    expect(center.text(note('e', { type: 'POSTING_FILLED', status: 'REJECTED' })))
      .toBe('«Java Developer» at Orbit Pay was filled, so your application closed');
    expect(center.text(note('f', { type: 'POSTING_FILLED', status: null, applicationUuid: null })))
      .toBe('Every opening of «Java Developer» is filled; the job posting closed');
  });
});
