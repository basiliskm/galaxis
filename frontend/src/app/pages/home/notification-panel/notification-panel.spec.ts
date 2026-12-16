import { computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { I18nService } from '../../../core/i18n/i18n.service';
import { NotificationCenterService } from '../../../core/notifications/notification-center.service';
import { AppNotification } from '../../../shared/interfaces/notification';
import { NotificationPanel } from './notification-panel';

function note(uuid: string, read = false): AppNotification {
  return {
    uuid, type: 'APPLICATION_STATUS', status: 'SCREENING', postingUuid: 'p-1', postingTitle: 'Java Developer',
    company: { id: 7, name: 'Orbit Pay', logo: null }, applicationUuid: 'a-1', candidate: null, interviewAt: null,
    createdAt: '2026-12-16T09:00:00Z', read,
  };
}

describe('NotificationPanel', () => {
  function render(list: AppNotification[], unread: number): HTMLElement {
    const recent = signal(list);
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [NotificationPanel],
      providers: [
        provideRouter([]),
        {
          provide: NotificationCenterService,
          useValue: {
            unread: signal(unread), recent, recentUnread: computed(() => recent().filter((item) => !item.read)),
            loaded: signal(true), error: signal(null), open: vi.fn(), markAllRead: vi.fn(),
            text: (notification: AppNotification) => `text ${notification.uuid}`,
          },
        },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(NotificationPanel);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows at most five unread ones with their number as soon as the user arrives', () => {
    const list = [1, 2, 3, 4, 5, 6].map((i) => note(`n-${i}`)).concat(note('n-0', true));
    const panel = render(list, 6);
    expect(panel.querySelectorAll('.note-item').length).toBe(5);
    expect(panel.querySelector('.new-count')?.textContent?.trim()).toBe('6 new');
    expect(panel.querySelector('a.panel-link')?.getAttribute('href')).toBe('/notifications');
  });

  it('does not show at all when nothing is unread', () => {
    const panel = render([note('n-0', true)], 0);
    expect(panel.querySelector('.notes-panel')).toBeNull();
  });
});
