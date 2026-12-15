import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { environment } from '../../../environments/environment';
import { User } from '../../shared/interfaces/user';
import { fakeToken } from '../../../testing/fake-token';
import { AuthService, PHOTO_RETRY_MS, TOKEN_STORAGE_KEY, USER_STORAGE_KEY } from './auth.service';

const MARIA: User = {
  uuid: 'u-1',
  username: 'maria',
  email: 'maria@example.com',
  firstname: 'Maria',
  lastname: 'P',
  type: 'CANDIDATE',
  admin: false,
  active: true,
};

describe('AuthService', () => {
  function create(): { auth: AuthService; http: HttpTestingController } {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    return { auth: TestBed.inject(AuthService), http: TestBed.inject(HttpTestingController) };
  }

  beforeEach(() => {
    localStorage.clear();
    TestBed.resetTestingModule();
  });

  it('keeps the token and the user after a login', () => {
    const { auth, http } = create();
    const token = fakeToken(3600);

    auth.login('maria', 'secret').subscribe();
    const request = http.expectOne(`${environment.apiUrl}/auth/login`);
    expect(request.request.body).toEqual({ username: 'maria', password: 'secret' });
    request.flush({ token, expiresIn: 3600, user: MARIA });

    expect(auth.loggedIn()).toBe(true);
    expect(auth.hasRole('CANDIDATE')).toBe(true);
    expect(auth.hasRole('RECRUITER', 'ADMIN')).toBe(false);
    expect(auth.token()).toBe(token);
    expect(localStorage.getItem(TOKEN_STORAGE_KEY)).toBe(token);
  });

  it('trades the ticket of Google or GitHub: a login is kept, a sign-up is only handed back', () => {
    const { auth, http } = create();
    const token = fakeToken(3600);
    expect(auth.providerUrl('github')).toBe(`${environment.apiUrl}/auth/oauth2/authorization/github`);

    auth.exchangeOAuthTicket('new-email', true, 'el').subscribe();
    const signup = http.expectOne(`${environment.apiUrl}/auth/oauth/ticket`);
    expect(signup.request.body).toEqual({ ticket: 'new-email', employer: true, language: 'el' });
    signup.flush({ signup: { identityToken: 'id-1', provider: 'google', email: 'maria@gmail.com' } });
    expect(auth.loggedIn()).toBe(false);

    auth.exchangeOAuthTicket('known').subscribe();
    http.expectOne(`${environment.apiUrl}/auth/oauth/ticket`).flush({ login: { token, expiresIn: 3600, user: MARIA } });
    expect(auth.loggedIn()).toBe(true);
    expect(localStorage.getItem(TOKEN_STORAGE_KEY)).toBe(token);
  });

  it('fetches the user again after Google or GitHub until the new photo has arrived', () => {
    vi.useFakeTimers();
    try {
      const { auth, http } = create();
      auth.exchangeOAuthTicket('new').subscribe();
      http.expectOne(`${environment.apiUrl}/auth/oauth/ticket`).flush({ login: { token: fakeToken(3600), expiresIn: 3600, user: MARIA } });

      vi.advanceTimersByTime(PHOTO_RETRY_MS);
      http.expectOne(`${environment.apiUrl}/auth/me`).flush(MARIA);
      expect(auth.user()?.avatar).toBeFalsy();
      vi.advanceTimersByTime(PHOTO_RETRY_MS);
      http.expectOne(`${environment.apiUrl}/auth/me`).flush({ ...MARIA, avatar: 'photo.jpg' });

      expect(auth.user()?.avatar).toBe('photo.jpg');
      vi.advanceTimersByTime(PHOTO_RETRY_MS * 10);
      http.verify();
    } finally {
      vi.useRealTimers();
    }
  });

  it('asks the server for a sign-up code and gives back where it went', () => {
    const { auth, http } = create();
    const started = { verificationId: 'v-1', expiresAt: '2026-12-09T10:10:00Z', resendAfterSeconds: 60 };
    const request = {
      username: 'maria',
      email: 'maria@example.com',
      firstname: 'Maria',
      lastname: 'P',
      employmentStatusId: 1,
      jobCategoryIds: [2, 5],
      birthDate: '1990-05-01',
      cityId: 3,
      technologies: [{ technologyId: 7, level: 6 }],
      language: 'el' as const,
    };
    const result = vi.fn();

    auth.requestSignupCode(request).subscribe(result);
    const call = http.expectOne(`${environment.apiUrl}/auth/register/code`);
    expect(call.request.body).toEqual(request);
    call.flush(started, { status: 202, statusText: 'Accepted' });

    expect(result).toHaveBeenCalledWith(started);
  });

  it('turns a right code into the token, and posts the new password with it', () => {
    const { auth, http } = create();
    const token = vi.fn();

    auth.verifyCode('v-1', '48213').subscribe(token);
    const verify = http.expectOne(`${environment.apiUrl}/auth/verifications/v-1`);
    expect(verify.request.body).toEqual({ code: '48213' });
    verify.flush({ verificationToken: 'one-time' });
    expect(token).toHaveBeenCalledWith('one-time');

    auth.requestPasswordResetCode('maria@example.com', 'en').subscribe();
    expect(http.expectOne(`${environment.apiUrl}/auth/password-reset/code`).request.body).toEqual({
      email: 'maria@example.com',
      language: 'en',
    });

    auth.resetPassword('one-time', 'Newer#456', 'Newer#456').subscribe();
    expect(http.expectOne(`${environment.apiUrl}/auth/password-reset`).request.body).toEqual({
      verificationToken: 'one-time',
      password: 'Newer#456',
      confirmPassword: 'Newer#456',
    });
    expect(auth.loggedIn()).toBe(false);
  });

  it('registers as JSON, or as multipart when there is a CV', async () => {
    const { auth, http } = create();
    const request = { username: 'maria' } as never;

    auth.register(request).subscribe();
    expect(http.expectOne(`${environment.apiUrl}/auth/register`).request.body).toEqual(request);

    const cv = new File(['%PDF-1.7'], 'maria.pdf', { type: 'application/pdf' });
    auth.register(request, cv).subscribe();
    const body = http.expectOne(`${environment.apiUrl}/auth/register`).request.body as FormData;
    expect(JSON.parse(await (body.get('data') as Blob).text())).toEqual(request);
    expect((body.get('cv') as File).name).toBe('maria.pdf');
  });

  it('restores a valid session on start', () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, fakeToken(3600));
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(MARIA));

    expect(create().auth.user()?.email).toBe('maria@example.com');
  });

  it('tells the type from the admin right, and the admin right sits beside a type', () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, fakeToken(3600));
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify({ ...MARIA, type: 'RECRUITER', admin: true }));
    const { auth } = create();

    expect(auth.hasRole('RECRUITER')).toBe(true);
    expect(auth.hasRole('ADMIN')).toBe(true);
    expect(auth.hasRole('CANDIDATE')).toBe(false);
  });

  it('reads a user saved before the type existed, so nobody has to log in again', () => {
    const { type: _type, admin: _admin, ...old } = MARIA;
    localStorage.setItem(TOKEN_STORAGE_KEY, fakeToken(3600));
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify({ ...old, role: 'ADMIN' }));
    const { auth } = create();

    expect(auth.user()).toMatchObject({ type: null, admin: true });
    expect(auth.hasRole('ADMIN')).toBe(true);
  });

  it('forgets an expired session on start', () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, fakeToken(-10));
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(MARIA));

    const { auth } = create();

    expect(auth.loggedIn()).toBe(false);
    expect(auth.token()).toBeNull();
    expect(localStorage.getItem(USER_STORAGE_KEY)).toBeNull();
  });

  it('logs out here at once and tells the server, with the token of the session', () => {
    const token = fakeToken(3600);
    localStorage.setItem(TOKEN_STORAGE_KEY, token);
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(MARIA));
    const { auth, http } = create();

    auth.logout();

    expect(auth.loggedIn()).toBe(false);
    expect(localStorage.length).toBe(0);
    const request = http.expectOne(`${environment.apiUrl}/auth/logout`);
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    request.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('stays logged out even if the server does not answer the logout', () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, fakeToken(3600));
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(MARIA));
    const { auth, http } = create();

    auth.logout();
    http.expectOne(`${environment.apiUrl}/auth/logout`).error(new ProgressEvent('offline'));

    expect(auth.loggedIn()).toBe(false);
  });

  it('does not call the server when there is no session to end', () => {
    const { auth, http } = create();

    auth.logout();

    http.expectNone(`${environment.apiUrl}/auth/logout`);
    expect(auth.loggedIn()).toBe(false);
  });

  it('clears only the local session when the server has already refused the token', () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, fakeToken(3600));
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(MARIA));
    const { auth, http } = create();

    auth.clearSession();

    http.expectNone(`${environment.apiUrl}/auth/logout`);
    expect(auth.loggedIn()).toBe(false);
  });
});
