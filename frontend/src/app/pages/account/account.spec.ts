import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { EmailVerification } from '../../components/verification-dialog/email-verification';
import { AuthService } from '../../core/auth/auth.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { CodeListValue } from '../../shared/interfaces/code-list';
import { User } from '../../shared/interfaces/user';
import { LookupService } from '../../shared/services/lookup.service';
import { AccountPage } from './account';

const value = (id: number, ucode: string, description: string): CodeListValue => ({
  id, ucode, description, descriptionEl: null, icon: null, mapX: null, mapY: null, groupId: null,
});
const STATUSES = [value(1, 'EMP_EMPLOYED', 'Employed'), value(2, 'EMP_FREELANCER', 'Freelancer')];
const CATEGORIES = [value(11, 'CAT_BACKEND', 'Backend'), value(12, 'CAT_FRONTEND', 'Frontend')];
const CITIES = [value(31, 'CITY_ATHENS', 'Athens')];
const GROUPS = [value(90, 'TG_LANGUAGE', 'Languages')];
const JAVA = { ...value(91, 'TECH_JAVA', 'Java'), groupId: 90 };
const LISTS: Record<string, CodeListValue[]> = {
  EMPLOYMENT_STATUS: STATUSES, JOB_CATEGORY: CATEGORIES, CITY: CITIES, TECHNOLOGY: [JAVA], TECH_GROUP: GROUPS,
};

const STEF: User = {
  uuid: 'u-2', username: 'stef', email: 'stef@example.com', firstname: 'Stef', lastname: 'Pappa',
  type: 'CANDIDATE', admin: false, active: true, employmentStatus: 'EMP_FREELANCER', jobCategories: ['CAT_FRONTEND'],
  birthDate: '1990-05-01', city: 'CITY_ATHENS', technologies: [{ technology: JAVA, level: 6 }],
  avatar: null,
};

describe('AccountPage', () => {
  function render(user: User, overrides: Partial<Record<keyof AuthService, unknown>> = {}) {
    TestBed.resetTestingModule();
    const auth = {
      user: signal(user),
      updateAccount: vi.fn(() => of(user)),
      changePassword: vi.fn(() => of(user)),
      requestEmailChangeCode: vi.fn(() => of({ verificationId: 'v', expiresAt: '', resendAfterSeconds: 60 })),
      changeEmail: vi.fn(() => of({ ...user, email: 'new@example.com' })),
      uploadAvatar: vi.fn(() => of(user)),
      removeAvatar: vi.fn(() => of(user)),
      ...overrides,
    };
    const verify = vi.fn(() => of('token-1'));
    TestBed.configureTestingModule({
      imports: [AccountPage],
      providers: [
        { provide: AuthService, useValue: auth },
        { provide: LookupService, useValue: { getCodeList: (code: string) => of(LISTS[code] ?? []) } },
      ],
    });
    TestBed.overrideComponent(AccountPage, { set: { providers: [{ provide: EmailVerification, useValue: { verify } }] } });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(AccountPage);
    fixture.detectChanges();
    return { fixture, page: fixture.componentInstance, element: fixture.nativeElement as HTMLElement, auth, verify };
  }

  it('fills in the candidate with the status and specialties by their ids', () => {
    const { page, element } = render(STEF);

    expect(page.profile.getRawValue()).toEqual({
      firstname: 'Stef', lastname: 'Pappa', employmentStatusId: 2, jobCategoryIds: [12],
      birthDate: '1990-05-01', cityId: 31, technologies: [{ technologyId: 91, level: 6 }], githubUsername: '',
    });
    expect((element.querySelector('#username') as HTMLInputElement).disabled).toBe(true);
    expect(element.querySelector('app-category-choice')).toBeTruthy();
  });

  it('puts the CV first for a candidate, and the photo for everyone, with the astronaut until there is one', () => {
    const candidate = render(STEF).element;
    const sections = Array.from(candidate.querySelectorAll('section')).map((section) => section.getAttribute('aria-labelledby'));
    expect(sections.slice(0, 2)).toEqual(['account-cv', 'account-details']);
    expect(candidate.querySelector('app-image-upload img')?.getAttribute('src')).toMatch(/^data:image\/svg\+xml/);

    const recruiter = render({ ...STEF, type: 'RECRUITER' }).element;
    expect(recruiter.querySelector('app-image-upload')).toBeTruthy();
    expect(recruiter.querySelector('#account-cv')).toBeNull();
  });

  it('saves the details, and an employer only the name', () => {
    const candidate = render(STEF);
    candidate.page.profile.controls.firstname.setValue(' Stefania ');
    candidate.page.saveProfile();
    expect(candidate.auth.updateAccount).toHaveBeenCalledWith({
      firstname: 'Stefania', lastname: 'Pappa', employmentStatusId: 2, jobCategoryIds: [12],
      birthDate: '1990-05-01', cityId: 31, technologies: [{ technologyId: 91, level: 6 }], githubUsername: null,
    });
    candidate.fixture.detectChanges();
    expect(candidate.element.querySelector('[role="status"]')?.textContent).toContain('Saved');

    const employer = render({ ...STEF, type: 'RECRUITER', employmentStatus: null, jobCategories: [] });
    expect(employer.element.querySelector('app-category-choice')).toBeNull();
    employer.page.saveProfile();
    expect(employer.auth.updateAccount).toHaveBeenCalledWith({
      firstname: 'Stef', lastname: 'Pappa', employmentStatusId: null, jobCategoryIds: [],
      birthDate: null, cityId: null, technologies: [], githubUsername: null,
    });
    expect(employer.element.querySelector('#githubUsername')).toBeNull();
  });

  it('shows the GitHub account of a candidate and saves a pasted link as the username', () => {
    const { page, element, auth } = render({ ...STEF, githubUsername: 'stef-p' });
    const input = element.querySelector<HTMLInputElement>('#githubUsername')!;
    expect(input.value).toBe('stef-p');

    input.value = 'https://github.com/stefania';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    page.saveProfile();
    expect(auth.updateAccount).toHaveBeenCalledWith(expect.objectContaining({ githubUsername: 'stefania' }));

    page.profile.controls.githubUsername.setValue('');
    page.saveProfile();
    expect(auth.updateAccount).toHaveBeenLastCalledWith(expect.objectContaining({ githubUsername: null }));

    page.profile.controls.githubUsername.setValue('not a username');
    page.saveProfile();
    expect(auth.updateAccount).toHaveBeenCalledTimes(2);
  });

  it('saves a candidate with an empty profile: only the names are needed', () => {
    const { page, auth } = render(STEF);
    page.profile.patchValue({ employmentStatusId: null, jobCategoryIds: [], birthDate: '', cityId: null, technologies: [] });
    page.saveProfile();

    expect(auth.updateAccount).toHaveBeenCalledWith(expect.objectContaining({
      employmentStatusId: null, jobCategoryIds: [], birthDate: null, cityId: null, technologies: [],
    }));

    page.profile.controls.lastname.setValue('');
    page.saveProfile();
    expect(auth.updateAccount).toHaveBeenCalledTimes(1);
  });

  it('changes the email through the code sent to the new address', () => {
    const { page, auth, verify, fixture, element } = render(STEF);

    page.email.setValue('new@example.com');
    fixture.detectChanges();
    const form = element.querySelector('#email')!.closest('form')!;
    const submitted = new Event('submit', { cancelable: true });
    form.dispatchEvent(submitted);
    fixture.detectChanges();

    // η φόρμα δεν φεύγει με τον τρόπο του browser (θα ξαναφόρτωνε τη σελίδα)
    expect(submitted.defaultPrevented).toBe(true);

    expect(verify).toHaveBeenCalledWith('new@example.com', 'signup', expect.any(Function));
    expect(auth.changeEmail).toHaveBeenCalledWith('token-1');
    expect(element.querySelector('[role="status"]')?.textContent).toContain('The email changed');
  });

  it('marks a wrong current password on its field', () => {
    const wrong = () =>
      throwError(() => new HttpErrorResponse({ status: 400, error: { code: 'CurrentPasswordInvalidArgument', description: 'x' } }));
    const { page, fixture, element } = render(STEF, { changePassword: vi.fn(wrong) });

    page.password.setValue({ currentPassword: 'Old#12345', next: { password: 'Newer#1234', confirmPassword: 'Newer#1234' } });
    page.changePassword();
    fixture.detectChanges();

    expect(page.password.controls.currentPassword.hasError('server')).toBe(true);
    expect(element.querySelector('#currentPassword + .invalid-feedback')?.textContent).toContain('The current password is not right');
    expect(element.querySelector('.alert-danger')).toBeNull();
  });

  it('sets the first password of a Google or GitHub account without asking for a current one', () => {
    const user = signal<User>({ ...STEF, hasPassword: false });
    const changePassword = vi.fn(() => {
      user.set({ ...STEF, hasPassword: true });
      return of(user());
    });
    const { page, fixture, element, auth } = render(STEF, { user, changePassword });

    expect(element.querySelector('#account-password')?.textContent).toContain('Set a password');
    expect(element.querySelector('#currentPassword')).toBeNull();
    page.password.controls.next.setValue({ password: 'First#1234', confirmPassword: 'First#1234' });
    page.changePassword();
    fixture.detectChanges();

    expect(auth.changePassword).toHaveBeenCalledWith(null, 'First#1234', 'First#1234');
    expect(element.querySelector('.account-password [role=status]')?.textContent).toContain('Your password is set.');
    // Από εδώ και πέρα ο τωρινός κωδικός ζητείται κανονικά.
    expect(element.querySelector('#account-password')?.textContent).toContain('Password');
    expect(element.querySelector('#currentPassword')).toBeTruthy();
  });

  it('does not send a new password that breaks the rules or does not match', () => {
    const { page, auth } = render(STEF);

    page.password.setValue({ currentPassword: 'Old#12345', next: { password: 'Newer#1234', confirmPassword: 'Other#1234' } });
    page.changePassword();

    expect(auth.changePassword).not.toHaveBeenCalled();
  });

  it('turns the emails off and on for candidates and recruiters, not for the admin', () => {
    const changePreferences = vi.fn((preferences: { emailNotifications?: boolean }) =>
      of({ ...STEF, emailNotifications: preferences.emailNotifications }));
    const { fixture, element } = render({ ...STEF, emailNotifications: true }, { changePreferences });
    const toggle = element.querySelector<HTMLInputElement>('#emailNotifications')!;
    expect(toggle.checked).toBe(true);

    toggle.checked = false;
    toggle.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(changePreferences).toHaveBeenCalledWith({ emailNotifications: false });
    expect(element.querySelector('.account-emails [role="status"]')).toBeTruthy();

    expect(render({ ...STEF, type: null, admin: true }).element.querySelector('#emailNotifications')).toBeNull();
  });
});
