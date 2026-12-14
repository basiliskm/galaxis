import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';
import { Observable, map, of, throwError } from 'rxjs';

import { EmailVerification } from '../../components/verification-dialog/email-verification';
import { AuthService } from '../../core/auth/auth.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { CodeListValue } from '../../shared/interfaces/code-list';
import { OAuthSignup, VerificationStarted } from '../../shared/interfaces/user';
import { LookupService } from '../../shared/services/lookup.service';
import { Register } from './register';

const STATUSES: CodeListValue[] = [
  { id: 11, ucode: 'EMP_FULL_TIME', description: 'Full-time', descriptionEl: null, icon: null, mapX: null, mapY: null, groupId: null },
  { id: 12, ucode: 'EMP_STUDENT', description: 'Student', descriptionEl: null, icon: null, mapX: null, mapY: null, groupId: null },
];
// Τα ονόματα έρχονται από τη βάση, ίδια σε όλες τις γλώσσες (V13).
const CATEGORIES: CodeListValue[] = [
  { id: 21, ucode: 'CAT_BACKEND', description: 'Backend', descriptionEl: null, icon: 'server', mapX: null, mapY: null, groupId: null },
  { id: 22, ucode: 'CAT_GAMES', description: 'Game development', descriptionEl: null, icon: null, mapX: null, mapY: null, groupId: null },
  { id: 23, ucode: 'CAT_FRONTEND', description: 'Frontend', descriptionEl: null, icon: 'browser', mapX: null, mapY: null, groupId: null },
  { id: 24, ucode: 'CAT_MOBILE', description: 'Mobile', descriptionEl: null, icon: 'phone', mapX: null, mapY: null, groupId: null },
];

const CITIES: CodeListValue[] = [
  { id: 31, ucode: 'CITY_ATHENS', description: 'Athens', descriptionEl: 'Αθήνα', icon: null, mapX: 60, mapY: 60, groupId: null },
];

const GROUPS: CodeListValue[] = [
  { id: 40, ucode: 'TG_LANGUAGE', description: 'Languages', descriptionEl: null, icon: null, mapX: null, mapY: null, groupId: null },
];
const TECHNOLOGIES: CodeListValue[] = [
  { id: 41, ucode: 'TECH_JAVA', description: 'Java', descriptionEl: null, icon: null, mapX: null, mapY: null, groupId: 40 },
];
const LISTS: Record<string, CodeListValue[]> = {
  EMPLOYMENT_STATUS: STATUSES, JOB_CATEGORY: CATEGORIES, CITY: CITIES, TECHNOLOGY: TECHNOLOGIES, TECH_GROUP: GROUPS,
};

const VALID = {
  username: 'maria_p',
  firstname: 'Maria',
  lastname: 'P',
  email: 'Maria@Example.com',
  employmentStatusId: 11,
  jobCategoryIds: [22],
  birthDate: '1990-05-01',
  cityId: 31,
  technologies: [{ technologyId: 41, level: 6 }],
};

const STARTED: VerificationStarted = { verificationId: 'v-1', expiresAt: '2099-01-01T00:00:00Z', resendAfterSeconds: 60 };

function apiError(status: number, code: string, errors?: Record<string, string>): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: { code, description: code, errors } });
}

describe('Register', () => {
  function render(
    options: {
      register?: () => Observable<unknown>;
      requestSignupCode?: () => Observable<unknown>;
      requestEmployerSignupCode?: () => Observable<unknown>;
      query?: Record<string, string>;
      identity?: OAuthSignup;
      providers?: string[];
    } = {},
  ) {
    localStorage.clear();
    sessionStorage.clear();
    if (options.identity) {
      sessionStorage.setItem('gx.oauthSignup', JSON.stringify(options.identity));
    }
    const providers = vi.fn(() => of(options.providers ?? []));
    const exchangeOAuthTicket = vi.fn(() => of({ login: { token: 't', expiresIn: 1, user: {} } }));
    TestBed.resetTestingModule();
    const getCodeList = vi.fn((code: string) => of(LISTS[code] ?? []));
    const register = vi.fn(options.register ?? (() => of({})));
    const registerEmployer = vi.fn(() => of({}));
    const requestSignupCode = vi.fn(options.requestSignupCode ?? (() => of(STARTED)));
    const requestEmployerSignupCode = vi.fn(options.requestEmployerSignupCode ?? (() => of(STARTED)));
    const verify = vi.fn((_email: string, _purpose: string, send: () => Observable<VerificationStarted>) =>
      send().pipe(map(() => 'token-1')),
    );
    const forget = vi.fn();
    TestBed.configureTestingModule({
      imports: [Register],
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            register, registerEmployer, requestSignupCode, requestEmployerSignupCode, providers, exchangeOAuthTicket,
            providerUrl: (provider: string) => `/api/auth/oauth2/authorization/${provider}`,
          },
        },
        { provide: LookupService, useValue: { getCodeList } },
      ],
    });
    TestBed.overrideComponent(Register, {
      set: { providers: [{ provide: EmailVerification, useValue: { verify, forget } }] },
    });
    const i18n = TestBed.inject(I18nService);
    i18n.setLang('en');
    if (options.query) {
      TestBed.inject(ActivatedRoute).snapshot.queryParams = options.query;
    }
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const fixture = TestBed.createComponent(Register);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    const page = fixture.componentInstance;
    const options$ = (id: string) =>
      Array.from(element.querySelectorAll<HTMLOptionElement>(`#${id} option`)).map((o) => o.textContent?.trim());
    const toPasswordStep = () => {
      page.form.patchValue(VALID);
      page.continue();
      fixture.detectChanges();
    };
    const setPasswords = (password: string, confirmPassword: string) => {
      page.passwordForm.setValue({ password, confirmPassword });
      page.submit();
      fixture.detectChanges();
    };
    const cards = () => Array.from(element.querySelectorAll<HTMLButtonElement>('app-category-choice .opt'));
    return {
      cards,
      fixture, page, element, i18n, navigate, register, registerEmployer, requestSignupCode, requestEmployerSignupCode,
      verify, forget, getCodeList, exchangeOAuthTicket, navigateByUrl,
      options: options$, toPasswordStep, setPasswords,
    };
  }

  it('fills the dropdown and the category cards from the code lists, translated where a translation exists', () => {
    const { fixture, i18n, getCodeList, options, cards } = render();

    expect(getCodeList).toHaveBeenCalledWith('EMPLOYMENT_STATUS');
    expect(getCodeList).toHaveBeenCalledWith('JOB_CATEGORY');
    expect(options('employmentStatus')).toEqual(['Choose…', 'Full-time', 'Student']);
    expect(cards().map((card) => card.textContent?.trim())).toEqual(['Backend', 'Game development', 'Frontend', 'Mobile']);
    expect(cards().every((card) => card.querySelector('.opt-icon path')?.getAttribute('d'))).toBe(true);

    i18n.setLang('el');
    fixture.detectChanges();
    expect(options('employmentStatus')).toEqual(['Επίλεξε…', 'Full-time', 'Student']);
    expect(cards().map((card) => card.textContent?.trim())).toEqual(['Backend', 'Game development', 'Frontend', 'Mobile']);
  });

  it('sends no code until every field is valid', () => {
    const { page, verify } = render();

    page.continue();
    page.form.patchValue({ ...VALID, username: 'maria@example' });
    page.continue();
    page.form.patchValue({ ...VALID, birthDate: '2015-01-01' });
    page.continue();
    expect(page.form.controls.birthDate.hasError('birthDate')).toBe(true);
    page.form.patchValue({ ...VALID, technologies: [] });
    page.continue();
    page.form.patchValue({ ...VALID, technologies: [{ technologyId: 41, level: null }] });
    page.continue();
    expect(page.form.controls.technologies.hasError('level')).toBe(true);
    page.form.patchValue({ ...VALID, jobCategoryIds: [] });
    page.continue();

    expect(verify).not.toHaveBeenCalled();
    expect(page.invalid('jobCategoryIds')).toBe(true);
  });

  it('picks up to three categories from the cards, then locks the rest until one is dropped', () => {
    const { fixture, page, cards, element } = render();
    const click = (index: number) => {
      cards()[index].click();
      fixture.detectChanges();
    };

    click(3);
    click(0);
    click(2);

    expect(page.form.controls.jobCategoryIds.value).toEqual([24, 21, 23]);
    expect(cards().map((card) => card.getAttribute('aria-pressed'))).toEqual(['true', 'false', 'true', 'true']);
    expect(cards()[1].disabled).toBe(true);
    expect(element.querySelector('.choice-count')?.textContent?.trim()).toBe('3 / 3');

    click(0);
    expect(cards()[1].disabled).toBe(false);
    click(1);
    expect(page.form.controls.jobCategoryIds.value).toEqual([24, 23, 22]);
  });

  it('shows that a category is missing only after the user tried to continue', () => {
    const { fixture, page, element } = render();
    expect(element.querySelector('.choice-error')).toBeNull();

    page.form.patchValue({ ...VALID, jobCategoryIds: [] });
    page.continue();
    fixture.detectChanges();

    expect(element.querySelector('.choice-error')?.textContent).toContain('Pick at least one specialty');
  });

  it('asks for a code with the details and the language of the screen, then asks for the password', () => {
    const { page, element, requestSignupCode, verify, toPasswordStep } = render();

    toPasswordStep();

    expect(verify).toHaveBeenCalledWith('maria@example.com', 'signup', expect.any(Function));
    expect(requestSignupCode).toHaveBeenCalledWith({ ...VALID, githubUsername: null, language: 'en' });
    expect(page.step()).toBe('password');
    expect(element.textContent).toContain('Your email maria@example.com is confirmed.');
    expect(element.querySelector('#confirmPassword')).not.toBeNull();
  });

  it('does not register while the two passwords differ', () => {
    const { register, element, toPasswordStep, setPasswords } = render();
    toPasswordStep();

    setPasswords('Str0ng!pass', 'Str0ng!pasS');

    expect(register).not.toHaveBeenCalled();
    expect(element.querySelector('.invalid-feedback')?.textContent).toContain('The two passwords are not the same.');
  });

  it('registers with the token and goes to the login with the username filled in', () => {
    const { register, navigate, toPasswordStep, setPasswords } = render();
    toPasswordStep();

    setPasswords('Str0ng!pass', 'Str0ng!pass');

    expect(register).toHaveBeenCalledWith({
      ...VALID,
      githubUsername: null,
      password: 'Str0ng!pass',
      confirmPassword: 'Str0ng!pass',
      verificationToken: 'token-1',
      language: 'en',
    }, null);
    expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { registered: 1 }, state: { username: 'maria_p' } });
  });

  it('offers Google and GitHub only when the server has them', () => {
    const none = render().element;
    expect(none.querySelector('app-oauth-buttons a')).toBeNull();

    const { element } = render({ providers: ['google', 'github'] });
    const links = Array.from(element.querySelectorAll<HTMLAnchorElement>('app-oauth-buttons a'));
    expect(links.map((link) => link.textContent?.trim())).toEqual(['Continue with Google', 'Continue with GitHub']);
    expect(links[0].getAttribute('href')).toBe('/api/auth/oauth2/authorization/google');
  });

  it('after Google, locks the email and signs up with no email code and no password, then logs in', () => {
    const identity: OAuthSignup = {
      identityToken: 'id-1', provider: 'google', email: 'maria@gmail.com', firstname: 'Maria', lastname: null,
    };
    const { page, element, fixture, register, requestSignupCode, verify, exchangeOAuthTicket, navigateByUrl } =
      render({ identity, providers: ['google'] });

    expect(element.querySelector('.alert-info')?.textContent).toContain('signing up with Google as maria@gmail.com');
    expect(element.querySelector('app-oauth-buttons')).toBeNull();
    expect(page.form.controls.email.disabled).toBe(true);
    expect(page.form.controls.firstname.value).toBe('Maria');
    expect(element.querySelector('button[type="submit"]')?.textContent?.trim()).toBe('Sign up');

    const { email: _typed, ...rest } = VALID;
    page.form.patchValue(rest);
    page.continue();
    fixture.detectChanges();

    expect(requestSignupCode).not.toHaveBeenCalled();
    expect(verify).not.toHaveBeenCalled();
    expect(register).toHaveBeenCalledWith(
      { ...VALID, email: 'maria@gmail.com', githubUsername: null, identityToken: 'id-1', language: 'en' }, null);
    expect(exchangeOAuthTicket).toHaveBeenCalledWith('id-1');
    expect(navigateByUrl).toHaveBeenCalledWith('/');
    expect(sessionStorage.getItem('gx.oauthSignup')).toBeNull();
  });

  it('takes a pasted GitHub link as the username and refuses what is not one', () => {
    const { page, element, fixture, requestSignupCode } = render();
    const input = element.querySelector<HTMLInputElement>('#githubUsername')!;
    expect(input.closest('.input-group')?.textContent).toContain('github.com/');

    page.form.patchValue({ ...VALID, githubUsername: 'https://gitlab.com/maria' });
    page.continue();
    fixture.detectChanges();
    expect(requestSignupCode).not.toHaveBeenCalled();
    expect(element.querySelector('#githubUsername + .invalid-feedback')?.textContent).toContain('A GitHub username');

    input.value = 'https://github.com/maria-p/';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    expect(page.form.controls.githubUsername.value).toBe('maria-p');
    page.continue();
    expect(requestSignupCode).toHaveBeenCalledWith({ ...VALID, githubUsername: 'maria-p', language: 'en' });
  });

  it('after GitHub, suggests its username for the GitHub field', () => {
    const identity: OAuthSignup = {
      identityToken: 'id-1', provider: 'github', email: 'maria@github.com', githubUsername: 'maria-p',
    };
    const { page } = render({ identity });
    expect(page.form.controls.githubUsername.value).toBe('maria-p');
  });

  it('drops an expired login with Google and goes back to the normal sign-up', () => {
    const identity: OAuthSignup = { identityToken: 'id-1', provider: 'github', email: 'maria@gmail.com' };
    const { page, element, fixture } = render({
      identity, register: () => throwError(() => apiError(400, 'OAUTH_TICKET_INVALID')),
    });
    const { email: _typed, ...rest } = VALID;
    page.form.patchValue(rest);

    page.continue();
    fixture.detectChanges();

    expect(element.querySelector('.alert-danger')?.textContent).toContain('has expired');
    expect(page.identity()).toBeNull();
    expect(page.form.controls.email.enabled).toBe(true);
  });

  it('sends the CV chosen in the details with the registration', () => {
    const { page, register, toPasswordStep, setPasswords } = render();
    const cv = new File(['%PDF-1.7'], 'maria.pdf', { type: 'application/pdf' });
    page.cv.set(cv);
    toPasswordStep();

    setPasswords('Str0ng!pass', 'Str0ng!pass');

    expect(register).toHaveBeenCalledWith(expect.objectContaining({ username: 'maria_p' }), cv);
  });

  it('marks the field the server refused before any code is sent', () => {
    const { page, element, fixture } = render({
      requestSignupCode: () => throwError(() => apiError(409, 'UsernameAlreadyExists')),
    });

    page.form.patchValue(VALID);
    page.continue();
    fixture.detectChanges();

    expect(page.step()).toBe('details');
    expect(element.querySelector('.alert-danger')?.textContent).toContain('This username is already taken.');
    expect(page.form.controls.username.hasError('server')).toBe(true);
    expect(page.form.controls.email.valid).toBe(true);
  });

  it('goes back for a username taken meanwhile, and keeps the confirmed email', () => {
    const { page, verify, toPasswordStep, setPasswords, register } = render({
      register: () => throwError(() => apiError(409, 'UsernameAlreadyExists')),
    });
    toPasswordStep();

    setPasswords('Str0ng!pass', 'Str0ng!pass');
    expect(page.step()).toBe('details');
    expect(page.form.controls.username.hasError('server')).toBe(true);

    page.form.controls.username.setValue('maria_p2');
    page.continue();
    expect(page.step()).toBe('password');
    expect(verify).toHaveBeenCalledOnce();

    setPasswords('Str0ng!pass', 'Str0ng!pass');
    expect(register).toHaveBeenLastCalledWith(expect.objectContaining({ username: 'maria_p2', verificationToken: 'token-1', language: 'en' }), null);
  });

  it('starts again with a new code when the confirmation has expired', () => {
    const { page, element, verify, forget, toPasswordStep, setPasswords } = render({
      register: () => throwError(() => apiError(400, 'VERIFICATION_TOKEN_INVALID')),
    });
    toPasswordStep();

    setPasswords('Str0ng!pass', 'Str0ng!pass');

    expect(page.step()).toBe('details');
    expect(element.querySelector('.alert-danger')?.textContent).toContain('Please start again.');
    expect(forget).toHaveBeenCalled();
    page.continue();
    expect(verify).toHaveBeenCalledTimes(2);
  });

  it('a new email needs a new code', () => {
    const { page, verify, toPasswordStep } = render();
    toPasswordStep();

    page.back();
    page.form.controls.email.setValue('other@example.com');
    page.continue();

    expect(verify).toHaveBeenCalledTimes(2);
    expect(verify).toHaveBeenLastCalledWith('other@example.com', 'signup', expect.any(Function));
  });

  it('switches to an employer: company fields instead of the candidate ones, and only they count', () => {
    const { fixture, page, element, options } = render();
    const kinds = () => Array.from(element.querySelectorAll<HTMLButtonElement>('.kind-option'));

    expect(kinds().map((b) => b.getAttribute('aria-checked'))).toEqual(['true', 'false']);
    kinds()[1].click();
    fixture.detectChanges();

    expect(kinds().map((b) => b.getAttribute('aria-checked'))).toEqual(['false', 'true']);
    expect(element.querySelector('#companyName')).not.toBeNull();
    expect(element.querySelector('#employmentStatus')).toBeNull();
    expect(options('city')).toEqual(['Choose…', 'Athens']);
    expect(page.form.controls.jobCategoryIds.disabled).toBe(true);

    page.form.patchValue({ username: 'eleni', firstname: 'Eleni', lastname: 'M', email: 'e@example.com' });
    page.form.patchValue({ companyName: 'Orbit Labs', vatNumber: '094014201', cityId: 31 });
    expect(page.form.valid).toBe(true);
  });

  it('checks the tax number digit and sends the employer details for the code', () => {
    const { fixture, page, requestEmployerSignupCode, requestSignupCode } = render({ query: { type: 'employer' } });
    expect(page.kind()).toBe('employer');

    page.form.patchValue({ username: 'eleni', firstname: 'Eleni', lastname: 'M', email: 'e@example.com' });
    page.form.patchValue({ companyName: ' Orbit Labs ', vatNumber: '094014202', cityId: 31 });
    expect(page.form.controls.vatNumber.hasError('vat')).toBe(true);

    page.form.patchValue({ vatNumber: '094014201' });
    page.continue();
    fixture.detectChanges();

    expect(requestSignupCode).not.toHaveBeenCalled();
    expect(requestEmployerSignupCode).toHaveBeenCalledWith(
      expect.objectContaining({ companyName: 'Orbit Labs', vatNumber: '094014201', cityId: 31, website: '' }),
    );
    expect(page.step()).toBe('password');
  });

  it('after the employer signs up, the login page greets the Head of HR', () => {
    const { fixture, page, registerEmployer, navigate } = render({ query: { type: 'employer' } });
    page.form.patchValue({ username: 'eleni', firstname: 'Eleni', lastname: 'M', email: 'e@example.com' });
    page.form.patchValue({ companyName: 'Orbit Labs', vatNumber: '094014201', cityId: 31 });
    page.continue();
    page.passwordForm.setValue({ password: 'Secret#123', confirmPassword: 'Secret#123' });
    page.submit();
    fixture.detectChanges();

    expect(registerEmployer).toHaveBeenCalledWith(expect.objectContaining({ verificationToken: 'token-1' }));
    expect(navigate).toHaveBeenCalledWith(['/login'], {
      queryParams: { registered: 'employer' },
      state: { username: 'eleni' },
    });
  });
});
