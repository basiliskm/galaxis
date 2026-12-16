import { computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { I18nService } from '../../core/i18n/i18n.service';
import { NotificationCenterService } from '../../core/notifications/notification-center.service';
import { AppNotification } from '../../shared/interfaces/notification';
import { NotificationMenu } from './notification-menu';

const ANNA = { uuid: 'u-2', fullName: 'Anna Papa', avatar: null };
const NEW = {
  uuid: 'n-1', type: 'NEW_APPLICATION', status: 'SUBMITTED', postingUuid: 'p-1', postingTitle: 'Java Developer',
  company: { id: 7, name: 'Orbit Pay', logo: null }, applicationUuid: 'a-1', candidate: ANNA, interviewAt: null,
  createdAt: '2026-12-16T09:00:00Z', read: false,
} as AppNotification;

describe('NotificationMenu', () => {
  let fixture: ComponentFixture<NotificationMenu>;
  let center: Record<string, unknown> & { open: ReturnType<typeof vi.fn>; markAllRead: ReturnType<typeof vi.fn>;
    load: ReturnType<typeof vi.fn> };

  function render(unread: number): HTMLElement {
    const recent = signal<AppNotification[]>([NEW, { ...NEW, uuid: 'n-0', read: true }]);
    center = {
      unread: signal(unread),
      recent,
      recentUnread: computed(() => recent().filter((item) => !item.read)),
      loaded: signal(true),
      error: signal(null),
      load: vi.fn(),
      open: vi.fn(),
      markAllRead: vi.fn(),
      text: (notification: AppNotification) => `text ${notification.uuid}`,
    };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [NotificationMenu],
      providers: [provideRouter([]), { provide: NotificationCenterService, useValue: center }],
    });
    TestBed.inject(I18nService).setLang('en');
    fixture = TestBed.createComponent(NotificationMenu);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the number of unread notifications on the bell', () => {
    const button = render(3).querySelector('.bell');
    expect(button?.querySelector('.bell-badge')?.textContent?.trim()).toBe('3');
    expect(button?.getAttribute('aria-label')).toBe('Notifications: 3 unread');
    expect(render(1).querySelector('.bell')?.getAttribute('aria-label')).toBe('Notifications: 1 unread');
    expect(render(12).querySelector('.bell-badge')?.textContent?.trim()).toBe('9+');
    expect(render(0).querySelector('.bell-badge')).toBeNull();
  });

  it('lists the recent ones, unread first in bold, and opens the one picked', () => {
    const menu = render(1);
    menu.querySelector<HTMLButtonElement>('.bell')?.click();
    fixture.detectChanges();

    expect(center.load).toHaveBeenCalled();
    const items = menu.querySelectorAll('.note-item');
    expect(items.length).toBe(2);
    expect(items[0].classList).toContain('unread');
    expect(items[0].textContent).toContain('text n-1');
    expect(items[1].classList).not.toContain('unread');
    expect(menu.querySelector('.panel-all')?.getAttribute('href')).toBe('/notifications');

    (items[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(center.open).toHaveBeenCalledWith(NEW);
    expect(menu.querySelector('.note-panel')).toBeNull();
  });

  it('marks all read, and the button is there only with unread ones', () => {
    let menu = render(2);
    menu.querySelector<HTMLButtonElement>('.bell')?.click();
    fixture.detectChanges();
    menu.querySelector<HTMLButtonElement>('.panel-action')?.click();
    expect(center.markAllRead).toHaveBeenCalled();

    menu = render(0);
    menu.querySelector<HTMLButtonElement>('.bell')?.click();
    fixture.detectChanges();
    expect(menu.querySelector('.panel-action')).toBeNull();
  });

  it('closes with Escape', () => {
    const menu = render(0);
    menu.querySelector<HTMLButtonElement>('.bell')?.click();
    fixture.detectChanges();
    menu.querySelector('.note-panel')?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(menu.querySelector('.note-panel')).toBeNull();
  });
});
