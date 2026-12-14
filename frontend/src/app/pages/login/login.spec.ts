import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Navigation, Router, convertToParamMap, provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { Login } from './login';

describe('Login', () => {
  function render(
    login: () => Observable<unknown>,
    query: Record<string, string> = {},
    state?: Record<string, unknown>,
  ) {
    localStorage.clear();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [Login],
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: { login, providers: () => of([]) } },
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(query) } } },
      ],
    });
    const i18n = TestBed.inject(I18nService);
    i18n.setLang('en');
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    if (state) {
      vi.spyOn(router, 'currentNavigation').mockReturnValue({ extras: { state } } as unknown as Navigation);
    }
    const fixture = TestBed.createComponent(Login);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;

    const submit = (username: string, password: string) => {
      fixture.componentInstance.form.setValue({ username, password });
      page.querySelector('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    return { fixture, page, i18n, navigate, submit };
  }

  it('does not call the server with an empty form', () => {
    const login = vi.fn(() => of({}));
    const { page, submit } = render(login);

    submit('', '');

    expect(login).not.toHaveBeenCalled();
    expect(page.querySelectorAll('.invalid-feedback').length).toBe(2);
  });

  it('shows the error of the server in the language of the user', () => {
    const wrong = new HttpErrorResponse({ status: 401, error: { code: 'INVALID_CREDENTIALS', description: 'Bad' } });
    const { fixture, page, i18n, submit } = render(() => throwError(() => wrong));

    submit('maria', 'wrong');
    expect(page.querySelector('.alert-danger')?.textContent).toContain(
      'Wrong username or password, or the account is temporarily locked.',
    );

    i18n.setLang('el');
    fixture.detectChanges();
    expect(page.querySelector('.alert-danger')?.textContent).toContain('Λάθος όνομα χρήστη ή κωδικός');
  });

  it('sends a username or an email as typed, without the spaces around it', () => {
    const login = vi.fn(() => of({}));
    const { submit } = render(login);

    submit('  maria  ', 'secret');
    submit('Maria@Example.com', 'secret');

    expect(login).toHaveBeenNthCalledWith(1, 'maria', 'secret');
    expect(login).toHaveBeenNthCalledWith(2, 'Maria@Example.com', 'secret');
  });

  it('links to the forgotten password page', () => {
    const { page } = render(() => of({}));

    const link = Array.from(page.querySelectorAll('a')).find((a) => a.textContent?.includes('Forgot your password?'));
    expect(link?.getAttribute('href')).toBe('/forgot-password');
  });

  it('after the sign-up, says so and has the username filled in', () => {
    const { fixture, page } = render(() => of({}), { registered: '1' }, { username: 'maria_p' });

    expect(page.querySelector('.alert-success')?.textContent).toContain('You are signed up.');
    expect(fixture.componentInstance.form.controls.username.value).toBe('maria_p');
    expect(fixture.componentInstance.form.controls.password.value).toBe('');
  });

  it('after a new password, says so', () => {
    const { page } = render(() => of({}), { reset: '1' }, { username: 'maria@example.com' });

    expect(page.querySelector('.alert-success')?.textContent).toContain('Your password has been changed.');
  });

  it('returns to the page the user came from, but never to another site', () => {
    const first = render(() => of({}), { returnUrl: '/applications/mine' });
    first.submit('maria@example.com', 'secret');
    expect(first.navigate).toHaveBeenCalledWith('/applications/mine');

    const second = render(() => of({}), { returnUrl: '//evil.example' });
    second.submit('maria@example.com', 'secret');
    expect(second.navigate).toHaveBeenCalledWith('/');
  });
});
