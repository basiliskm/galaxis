import { HttpClient, HttpContext, HttpContextToken } from '@angular/common/http';
import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { jwtDecode } from 'jwt-decode';
import { Observable, filter, map, switchMap, take, takeWhile, tap, timer } from 'rxjs';

import { environment } from '../../../environments/environment';
import {
  AccountPreferences,
  AccountUpdate,
  AuthResponse,
  EmployerRegisterRequest,
  EmployerSignupRequest,
  OAuthProvider,
  OAuthResult,
  RegisterRequest,
  Role,
  SignupRequest,
  User,
  VerificationStarted,
} from '../../shared/interfaces/user';

export const TOKEN_STORAGE_KEY = 'gx.token';
export const USER_STORAGE_KEY = 'gx.user';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);
  private readonly apiUrl = `${environment.apiUrl}/auth`;
  private readonly accountUrl = `${environment.apiUrl}/account`;

  private readonly currentUser = signal<User | null>(restoreUser());

  readonly user = this.currentUser.asReadonly();
  readonly loggedIn = computed(() => this.currentUser() !== null);
  // Ο recruiter δημοσιεύει για την εταιρεία του, χωρίς έγκριση.
  readonly canPublish = computed(() => !!this.currentUser()?.company);

  token(): string | null {
    const token = read(TOKEN_STORAGE_KEY);
    return token && !isExpired(token) ? token : null;
  }

  hasRole(...roles: Role[]): boolean {
    const user = this.currentUser();
    return !!user && roles.some((role) => (role === 'ADMIN' ? user.admin : user.type === role));
  }

  login(username: string, password: string): Observable<User> {
    return this.http.post<AuthResponse>(`${this.apiUrl}/login`, { username, password }).pipe(
      tap((response) => this.signIn(response)),
      map((response) => response.user),
    );
  }

  // Google / GitHub (docs/02 §23): όσοι πάροχοι είναι ανοιχτοί στο backend.
  providers(): Observable<OAuthProvider[]> {
    return this.http.get<OAuthProvider[]>(`${this.apiUrl}/providers`);
  }

  // Εδώ πηγαίνει ο browser (όχι XHR): το backend τον στέλνει στον πάροχο.
  providerUrl(provider: OAuthProvider): string {
    return `${this.apiUrl}/oauth2/authorization/${provider}`;
  }

  // Το εισιτήριο της επιστροφής: γνωστός ή νέος υποψήφιος → συνδέεται εδώ· εργοδότης ή χωρίς πλήρες όνομα → η φόρμα.
  exchangeOAuthTicket(ticket: string, employer = false, language?: 'el' | 'en'): Observable<OAuthResult> {
    return this.http.post<OAuthResult>(`${this.apiUrl}/oauth/ticket`, { ticket, employer, language }).pipe(
      tap((result) => {
        if (result.login) {
          this.signIn(result.login);
          this.awaitPhoto(result.login.user);
        }
      }),
    );
  }

  requestSignupCode(request: SignupRequest): Observable<VerificationStarted> {
    return this.http.post<VerificationStarted>(`${this.apiUrl}/register/code`, request);
  }

  requestEmployerSignupCode(request: EmployerSignupRequest): Observable<VerificationStarted> {
    return this.http.post<VerificationStarted>(`${this.apiUrl}/register/employer/code`, request);
  }

  registerEmployer(request: EmployerRegisterRequest): Observable<User> {
    return this.http.post<User>(`${this.apiUrl}/register/employer`, request);
  }

  updateAccount(request: AccountUpdate): Observable<User> {
    return this.http.put<User>(`${this.accountUrl}`, request).pipe(tap((user) => this.store(user)));
  }

  // Η γλώσσα των email και ο διακόπτης τους· ό,τι λείπει μένει όπως είναι.
  changePreferences(preferences: AccountPreferences): Observable<User> {
    return this.http.put<User>(`${this.accountUrl}/preferences`, preferences).pipe(tap((user) => this.store(user)));
  }

  uploadAvatar(file: File): Observable<User> {
    const body = new FormData();
    body.append('file', file);
    return this.http.put<User>(`${this.accountUrl}/avatar`, body).pipe(tap((user) => this.store(user)));
  }

  removeAvatar(): Observable<User> {
    return this.http.delete<User>(`${this.accountUrl}/avatar`).pipe(tap((user) => this.store(user)));
  }

  uploadCv(file: File): Observable<User> {
    const body = new FormData();
    body.append('file', file, file.name);
    return this.http.put<User>(`${this.accountUrl}/cv`, body).pipe(tap((user) => this.store(user)));
  }

  removeCv(): Observable<User> {
    return this.http.delete<User>(`${this.accountUrl}/cv`).pipe(tap((user) => this.store(user)));
  }

  downloadCv(): Observable<Blob> {
    return this.http.get(`${this.accountUrl}/cv`, { responseType: 'blob' });
  }

  // Οι άλλες συσκευές αποσυνδέονται· αυτή κρατά το νέο token.
  changePassword(currentPassword: string | null, password: string, confirmPassword: string): Observable<User> {
    return this.http
      .put<AuthResponse>(`${this.accountUrl}/password`, { currentPassword, password, confirmPassword })
      .pipe(
        tap((response) => {
          localStorage.setItem(TOKEN_STORAGE_KEY, response.token);
          this.store(response.user);
        }),
        map((response) => response.user),
      );
  }

  requestEmailChangeCode(email: string, language: 'el' | 'en'): Observable<VerificationStarted> {
    return this.http.post<VerificationStarted>(`${this.accountUrl}/email/code`, { email, language });
  }

  changeEmail(verificationToken: string): Observable<User> {
    return this.http.put<User>(`${this.accountUrl}/email`, { verificationToken }).pipe(tap((user) => this.store(user)));
  }

  private signIn(response: AuthResponse): void {
    localStorage.setItem(TOKEN_STORAGE_KEY, response.token);
    this.store(response.user);
  }

  private store(user: User): void {
    localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(user));
    this.currentUser.set(user);
  }

  // Η φωτογραφία ενός νέου λογαριασμού κατεβαίνει στον server λίγο μετά τη σύνδεση.
  private awaitPhoto(user: User): void {
    if (user.avatar) {
      return;
    }
    timer(PHOTO_RETRY_MS, PHOTO_RETRY_MS)
      .pipe(
        take(PHOTO_RETRIES),
        filter(() => !!this.token() && this.currentUser()?.uuid === user.uuid),
        switchMap(() => this.http.get<User>(`${this.apiUrl}/me`)),
        takeWhile((fresh) => !fresh.avatar, true),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (fresh) => {
          if (fresh.avatar && this.currentUser()?.uuid === fresh.uuid) {
            this.store(fresh);
          }
        },
        error: () => undefined,
      });
  }

  // Φέρνει ξανά τον χρήστη, π.χ. όταν ο admin εγκρίνει την εταιρεία του.
  refreshUser(): void {
    if (!this.token()) {
      return;
    }
    this.http
      .get<User>(`${this.apiUrl}/me`)
      .subscribe({
        next: (user) => {
          localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(user));
          this.currentUser.set(user);
        },
        error: () => undefined,
      });
  }

  requestPasswordResetCode(email: string, language: 'el' | 'en'): Observable<VerificationStarted> {
    return this.http.post<VerificationStarted>(`${this.apiUrl}/password-reset/code`, { email, language });
  }

  verifyCode(verificationId: string, code: string): Observable<string> {
    return this.http
      .post<{ verificationToken: string }>(`${this.apiUrl}/verifications/${encodeURIComponent(verificationId)}`, {
        code,
      })
      .pipe(map((response) => response.verificationToken));
  }

  // Με βιογραφικό η εγγραφή γίνεται multipart: τα ίδια στοιχεία ως JSON στο μέρος data, και το PDF στο cv.
  register(request: RegisterRequest, cv: File | null = null): Observable<User> {
    if (!cv) {
      return this.http.post<User>(`${this.apiUrl}/register`, request);
    }
    const body = new FormData();
    body.append('data', new Blob([JSON.stringify(request)], { type: 'application/json' }));
    body.append('cv', cv, cv.name);
    return this.http.post<User>(`${this.apiUrl}/register`, body);
  }

  resetPassword(verificationToken: string, password: string, confirmPassword: string): Observable<void> {
    return this.http.post<void>(`${this.apiUrl}/password-reset`, { verificationToken, password, confirmPassword });
  }

  logout(): void {
    const token = this.token();
    if (token) {
      this.http
        .post<void>(`${this.apiUrl}/logout`, null, {
          headers: { Authorization: `Bearer ${token}` },
          context: new HttpContext().set(SESSION_CALL, true),
        })
        .subscribe({ error: () => undefined });
    }
    this.clearSession();
  }

  clearSession(): void {
    clearStorage();
    this.currentUser.set(null);
  }
}

export const PHOTO_RETRY_MS = 1500;
const PHOTO_RETRIES = 5;

export const SESSION_CALL = new HttpContextToken<boolean>(() => false);

function read(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

function clearStorage(): void {
  try {
    localStorage.removeItem(TOKEN_STORAGE_KEY);
    localStorage.removeItem(USER_STORAGE_KEY);
  } catch {
    // τίποτα να καθαριστεί
  }
}

function restoreUser(): User | null {
  const token = read(TOKEN_STORAGE_KEY);
  const user = read(USER_STORAGE_KEY);
  if (!token || !user || isExpired(token)) {
    clearStorage();
    return null;
  }
  try {
    return withType(JSON.parse(user) as StoredUser);
  } catch {
    clearStorage();
    return null;
  }
}

type StoredUser = Omit<User, 'type' | 'admin'> & Partial<Pick<User, 'type' | 'admin'>> & { role?: Role };

function withType(user: StoredUser): User {
  if (user.admin !== undefined) {
    return user as User;
  }
  const { role, ...rest } = user;
  return { ...rest, type: role && role !== 'ADMIN' ? role : null, admin: role === 'ADMIN' };
}

export function isExpired(token: string): boolean {
  try {
    const { exp } = jwtDecode<{ exp?: number }>(token);
    return !exp || exp * 1000 <= Date.now();
  } catch {
    return true;
  }
}
