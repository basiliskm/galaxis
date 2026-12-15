import { HttpErrorResponse } from '@angular/common/http';
import { Location } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { OAuthResult } from '../../shared/interfaces/user';
import { OAuthLanding } from './oauth';

describe('OAuthLanding', () => {
  function render(fragment: string, exchange: () => Observable<OAuthResult> = () => of({})) {
    sessionStorage.clear();
    TestBed.resetTestingModule();
    const exchangeOAuthTicket = vi.fn(exchange);
    TestBed.configureTestingModule({
      imports: [OAuthLanding],
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: { exchangeOAuthTicket, providerUrl: (p: string) => `/api/auth/oauth2/authorization/${p}` } },
        { provide: ActivatedRoute, useValue: { snapshot: { fragment } } },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    const replaceState = vi.spyOn(TestBed.inject(Location), 'replaceState');
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    return { exchangeOAuthTicket, replaceState, navigate, navigateByUrl, start: () => {
      const fixture = TestBed.createComponent(OAuthLanding);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    } };
  }

  it('logs a known or a new candidate in and goes back where the login started, with the ticket off the address bar', () => {
    const page = render('ticket=abc', () => of({ login: { token: 't', expiresIn: 1, user: {} as never } }));
    sessionStorage.setItem('gx.oauthReturn', '/jobs?q=java');
    page.start();

    expect(page.replaceState).toHaveBeenCalledWith('/oauth');
    expect(page.exchangeOAuthTicket).toHaveBeenCalledWith('abc', false, 'en');
    expect(page.navigateByUrl).toHaveBeenCalledWith('/jobs?q=java', { replaceUrl: true });
  });

  it('takes a sign-up that needs the form there, with its details kept', () => {
    const signup = { identityToken: 'id-1', provider: 'google' as const, email: 'maria@gmail.com' };
    const page = render('ticket=abc', () => of({ signup }));
    page.start();

    expect(page.navigate).toHaveBeenCalledWith(['/register'], { replaceUrl: true, queryParams: {} });
    expect(JSON.parse(sessionStorage.getItem('gx.oauthSignup')!)).toEqual(signup);
  });

  it('sends an employer to the employer form, once', () => {
    const signup = { identityToken: 'id-2', provider: 'github' as const, email: 'hr@acme.gr' };
    const page = render('ticket=abc', () => of({ signup }));
    sessionStorage.setItem('gx.oauthEmployer', 'true');
    page.start();

    expect(page.exchangeOAuthTicket).toHaveBeenCalledWith('abc', true, 'en');
    expect(page.navigate).toHaveBeenCalledWith(['/register'], { replaceUrl: true, queryParams: { type: 'employer' } });
    expect(sessionStorage.getItem('gx.oauthEmployer')).toBeNull();
  });

  it('explains a provider without a verified email, a failed login and an expired ticket', () => {
    expect(render('error=email').start().querySelector('.alert-danger')?.textContent).toContain('no verified email');
    expect(render('error=failed').start().querySelector('.alert-danger')?.textContent).toContain('did not complete');
    const expired = new HttpErrorResponse({ status: 400, error: { code: 'OAUTH_TICKET_INVALID', description: 'x' } });
    const page = render('ticket=old', () => throwError(() => expired));
    const element = page.start();
    expect(element.querySelector('.alert-danger')?.textContent).toContain('has expired');
    expect(element.querySelector('a')?.getAttribute('href')).toBe('/login');
  });

  it('offers the same provider again after a failed return, and keeps the return address for it', () => {
    const page = render('error=failed&provider=google');
    sessionStorage.setItem('gx.oauthReturn', '/jobs');
    const links = [...page.start().querySelectorAll('a')];

    expect(links.map((link) => link.textContent?.trim())).toEqual(['Try again with Google', 'Back to login']);
    expect(links[0].getAttribute('href')).toBe('/api/auth/oauth2/authorization/google');
    expect(sessionStorage.getItem('gx.oauthReturn')).toBe('/jobs');
    expect(page.exchangeOAuthTicket).not.toHaveBeenCalled();
    expect(render('error=email&provider=github').start().textContent).not.toContain('Try again with');
    expect(render('error=failed&provider=apple').start().textContent).not.toContain('Try again with');
  });
});
