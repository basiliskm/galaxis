import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { User } from '../../shared/interfaces/user';
import { AccountMenu } from './account-menu';

const MARIA: User = {
  uuid: 'u-1', username: 'maria', email: 'maria@example.com', firstname: 'Maria', lastname: 'Papadopoulou',
  type: 'RECRUITER', admin: true, active: true, avatar: null, company: { id: 1, name: 'Acme', hr: true },
};

describe('AccountMenu', () => {
  function render(user: User) {
    TestBed.resetTestingModule();
    const logout = vi.fn();
    TestBed.configureTestingModule({
      imports: [AccountMenu],
      providers: [provideRouter([]), { provide: AuthService, useValue: { user: signal(user), logout } }],
    });
    TestBed.inject(I18nService).setLang('en');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(AccountMenu);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const click = (element: HTMLElement) => {
      element.click();
      fixture.detectChanges();
    };
    return { fixture, host, logout, navigate, click };
  }

  afterEach(() => document.body.querySelectorAll('app-account-menu').forEach((node) => node.remove()));

  it('shows only the picture and the caret, closed, and names the user for screen readers', () => {
    const { host } = render(MARIA);
    const toggle = host.querySelector<HTMLButtonElement>('.account-toggle')!;

    expect(toggle.textContent?.trim()).toBe('');
    expect(toggle.querySelector('.avatar img')).not.toBeNull();
    expect(toggle.querySelector('.caret')).not.toBeNull();
    expect(toggle.getAttribute('aria-label')).toBe('Account: Maria Papadopoulou');
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(host.querySelector('.account-list')).toBeNull();
  });

  it('shows the name and both roles at the top of the open menu', () => {
    const { host, click } = render(MARIA);
    click(host.querySelector<HTMLElement>('.account-toggle')!);

    const who = host.querySelector('.account-list .who')!.textContent!;
    expect(who).toContain('Maria Papadopoulou');
    expect(who).toContain('Employer');
    expect(who).toContain('Administrator');
  });

  it('calls a recruiter who is not the Head of HR a recruiter, not an employer', () => {
    const { host, click } = render({ ...MARIA, admin: false, company: { id: 1, name: 'Acme', hr: false } });
    click(host.querySelector<HTMLElement>('.account-toggle')!);
    const role = host.querySelector('.account-list .role')!.textContent!;

    expect(role).toContain('Recruiter');
    expect(role).not.toContain('Employer');
  });

  it('shows the profile picture when there is one', () => {
    const { host } = render({ ...MARIA, avatar: 'a.png' });

    expect(host.querySelector('.avatar img')?.getAttribute('src')).toContain('/images/a.png');
  });

  it('shows the photo, and the astronaut of the account only when there is none', () => {
    const withPhoto = render({ ...MARIA, type: 'CANDIDATE', company: null, avatar: 'me.png' }).host;
    expect(withPhoto.querySelector('.avatar img')?.getAttribute('src')).toMatch(/\/images\/me\.png$/);

    const without = render({ ...MARIA, avatar: null }).host;
    expect(without.querySelector('.avatar img')?.getAttribute('src')).toMatch(/^data:image\/svg\+xml/);
  });

  it('opens on click with my account and log out, and closes with Escape', () => {
    const { host, fixture, click } = render(MARIA);
    click(host.querySelector<HTMLButtonElement>('.account-toggle')!);

    const items = Array.from(host.querySelectorAll<HTMLElement>('.account-list [role="menuitem"]'));
    expect(items.map((item) => item.textContent?.trim())).toEqual(['account_circleMy account', 'logoutLog out']);
    expect(items[0].getAttribute('href')).toBe('/account');

    host.querySelector('.account-menu')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(host.querySelector('.account-list')).toBeNull();
  });

  it('logs out and goes home', () => {
    const { host, click, logout, navigate } = render(MARIA);
    click(host.querySelector<HTMLButtonElement>('.account-toggle')!);
    click(host.querySelectorAll<HTMLElement>('.account-list [role="menuitem"]')[1]);

    expect(logout).toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith(['/']);
  });
});
