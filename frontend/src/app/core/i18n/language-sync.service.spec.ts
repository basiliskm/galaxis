import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { User } from '../../shared/interfaces/user';
import { AuthService } from '../auth/auth.service';
import { I18nService } from './i18n.service';
import { LanguageSyncService } from './language-sync.service';

const STEF = { uuid: 'u-1', type: 'CANDIDATE', admin: false } as User;
const ADMIN = { uuid: 'u-0', type: null, admin: true } as User;

describe('LanguageSyncService', () => {
  let user: ReturnType<typeof signal<User | null>>;
  let changePreferences: ReturnType<typeof vi.fn>;

  function setUp(): I18nService {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [{ provide: AuthService, useValue: { user, changePreferences } }],
    });
    const i18n = TestBed.inject(I18nService);
    i18n.setLang('en');
    TestBed.inject(LanguageSyncService).start();
    TestBed.tick();
    return i18n;
  }

  beforeEach(() => {
    user = signal<User | null>(STEF);
    changePreferences = vi.fn(() => of(STEF));
  });

  it('sends the language once at the login and again on every change', () => {
    const i18n = setUp();
    expect(changePreferences).toHaveBeenCalledExactlyOnceWith({ language: 'en' });

    // ο ίδιος χρήστης ξαναγράφεται (π.χ. μετά από αποθήκευση): τίποτα
    user.set({ ...STEF });
    TestBed.tick();
    expect(changePreferences).toHaveBeenCalledTimes(1);

    i18n.setLang('el');
    TestBed.tick();
    expect(changePreferences).toHaveBeenLastCalledWith({ language: 'el' });
  });

  it('does nothing for a visitor or the admin, and tries again after an error', () => {
    user.set(null);
    const i18n = setUp();
    user.set(ADMIN);
    TestBed.tick();
    expect(changePreferences).not.toHaveBeenCalled();

    changePreferences.mockReturnValueOnce(throwError(() => new Error('offline')));
    user.set(STEF);
    TestBed.tick();
    i18n.setLang('el');
    TestBed.tick();
    i18n.setLang('en');
    TestBed.tick();
    expect(changePreferences.mock.calls.map((call) => call[0])).toEqual([
      { language: 'en' }, { language: 'el' }, { language: 'en' },
    ]);
  });
});
