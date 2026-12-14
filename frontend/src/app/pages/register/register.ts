import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize, forkJoin, switchMap } from 'rxjs';

import { CategoryChoice, CategoryOption } from '../../components/category-choice/category-choice';
import { CvUpload } from '../../components/cv-upload/cv-upload';
import { DateInput } from '../../components/date-input/date-input';
import { TechnologyPicker } from '../../components/technology-picker/technology-picker';
import { EmailVerification } from '../../components/verification-dialog/email-verification';
import { NewPasswordFields } from '../../components/new-password-fields/new-password-fields';
import { AuthService } from '../../core/auth/auth.service';
import { apiErrorBody, apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/messages.en';
import { adultBirthDate, birthDateBounds } from '../../shared/birth-date';
import { githubUsername, githubValue, toGithubUsername } from '../../shared/github';
import { CodeListValue } from '../../shared/interfaces/code-list';
import {
  MAX_CANDIDATE_TECHNOLOGIES,
  TechnologyPick,
  candidateTechnologies,
} from '../../shared/interfaces/technology';
import { LookupService } from '../../shared/services/lookup.service';
import { PASSWORD_PATTERN, passwordsMatch } from '../../shared/password';
import { VAT_PATTERN, validVat } from '../../shared/vat';
import { USERNAME_PATTERN } from '../../shared/username';
import { Busy } from '../../shared/busy';
import { OAuthButtons } from '../../components/oauth-buttons/oauth-buttons';
import { OAuthSignup } from '../../shared/interfaces/user';
import { forgetSignup, pendingSignup, providerName, takeReturnUrl } from '../../shared/oauth';

type DetailsField =
  | 'username'
  | 'firstname'
  | 'lastname'
  | 'email'
  | 'employmentStatusId'
  | 'jobCategoryIds'
  | 'birthDate'
  | 'technologies'
  | 'githubUsername'
  | 'companyName'
  | 'vatNumber'
  | 'cityId'
  | 'website';

export type AccountKind = 'candidate' | 'employer';

// Η πόλη ζητείται και από τους δύο: του υποψηφίου είναι το σπίτι του, του εργοδότη η έδρα.
const CANDIDATE_FIELDS: DetailsField[] = ['employmentStatusId', 'jobCategoryIds', 'birthDate', 'technologies', 'githubUsername'];
const EMPLOYER_FIELDS: DetailsField[] = ['companyName', 'vatNumber', 'website'];

const MAX_CATEGORIES = 3;

const SERVER_FIELDS: Record<string, DetailsField> = {
  Username: 'username',
  Email: 'email',
  EmploymentStatus: 'employmentStatusId',
  JobCategory: 'jobCategoryIds',
  BirthDate: 'birthDate',
  Technology: 'technologies',
  SkillLevel: 'technologies',
  Company: 'companyName',
  VatNumber: 'vatNumber',
  City: 'cityId',
};

const PASSWORD_FIELDS: Record<string, 'password' | 'confirmPassword'> = {
  password: 'password',
  confirmPassword: 'confirmPassword',
  passwordConfirmed: 'confirmPassword',
};

@Component({
  selector: 'app-register',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, NewPasswordFields, CategoryChoice, TechnologyPicker, DateInput, CvUpload, Busy, OAuthButtons],
  providers: [EmailVerification],
  templateUrl: './register.html',
  styleUrl: './register.css',
})
export class Register implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly lookup = inject(LookupService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly i18n = inject(I18nService);
  private readonly verification = inject(EmailVerification);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly form = this.fb.group({
    username: ['', [Validators.required, Validators.pattern(USERNAME_PATTERN)]],
    firstname: ['', [Validators.required, Validators.maxLength(100)]],
    lastname: ['', [Validators.required, Validators.maxLength(100)]],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(150)]],
    employmentStatusId: [null as number | null, Validators.required],
    jobCategoryIds: [[] as number[], [Validators.required, Validators.maxLength(MAX_CATEGORIES)]],
    birthDate: ['', [Validators.required, adultBirthDate]],
    technologies: this.fb.control<TechnologyPick[]>([], candidateTechnologies),
    githubUsername: ['', githubUsername],
    companyName: ['', [Validators.required, Validators.maxLength(150)]],
    vatNumber: ['', [Validators.required, Validators.pattern(VAT_PATTERN), validVat]],
    cityId: [null as number | null, Validators.required],
    website: ['', [Validators.maxLength(255), Validators.pattern(/^https?:\/\/\S+$/)]],
  });

  readonly kind = signal<AccountKind>('candidate');

  readonly passwordForm = this.fb.group(
    {
      password: ['', [Validators.required, Validators.pattern(PASSWORD_PATTERN)]],
      confirmPassword: ['', Validators.required],
    },
    { validators: passwordsMatch },
  );

  readonly step = signal<'details' | 'password'>('details');
  // Προαιρετικό: ανεβαίνει μαζί με τον λογαριασμό, στο τελευταίο βήμα.
  readonly cv = signal<File | null>(null);
  readonly verifiedEmail = signal<string | null>(null);
  private token: string | null = null;

  // Ήρθε από Google / GitHub με νέο email (docs/02 §23): το email είναι ήδη επιβεβαιωμένο και κλειδωμένο,
  // και δεν ζητείται ούτε κωδικός στο email ούτε κωδικός πρόσβασης.
  readonly identity = signal<OAuthSignup | null>(pendingSignup());
  readonly identityNotice = computed(() => {
    const identity = this.identity();
    return identity ? { provider: providerName(identity.provider), email: identity.email } : null;
  });

  readonly employmentStatuses = signal<CodeListValue[]>([]);
  readonly jobCategories = signal<CodeListValue[]>([]);
  readonly cities = signal<CodeListValue[]>([]);
  readonly technologyList = signal<CodeListValue[]>([]);
  readonly technologyGroups = signal<CodeListValue[]>([]);
  readonly maxTechnologies = MAX_CANDIDATE_TECHNOLOGIES;
  readonly birthBounds = birthDateBounds();
  // Το URL επικολλάται ολόκληρο: το όριο του username μπαίνει μόνο στον έλεγχο, όχι στο πεδίο.
  readonly githubMax = 100;
  readonly maxCategories = MAX_CATEGORIES;
  readonly categoryOptions = computed<CategoryOption[]>(() =>
    this.jobCategories().map((value) => ({ id: value.id, label: this.label(value), icon: value.icon })),
  );

  readonly submitting = signal(false);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  ngOnInit(): void {
    this.choose(this.route.snapshot.queryParamMap.get('type') === 'employer' ? 'employer' : 'candidate');
    const identity = this.identity();
    if (identity) {
      this.form.patchValue({
        email: identity.email,
        firstname: identity.firstname ?? '',
        lastname: identity.lastname ?? '',
        githubUsername: identity.githubUsername ?? '',
      });
      this.form.controls.email.disable();
    }
    forkJoin({
      statuses: this.lookup.getCodeList('EMPLOYMENT_STATUS'),
      categories: this.lookup.getCodeList('JOB_CATEGORY'),
      cities: this.lookup.getCodeList('CITY'),
      technologies: this.lookup.getCodeList('TECHNOLOGY'),
      groups: this.lookup.getCodeList('TECH_GROUP'),
    }).subscribe({
      next: ({ statuses, categories, cities, technologies, groups }) => {
        this.employmentStatuses.set(statuses);
        this.jobCategories.set(categories);
        this.cities.set(cities);
        this.technologyList.set(technologies);
        this.technologyGroups.set(groups);
      },
      error: (error: unknown) => this.error.set(error),
    });
  }

  label(value: CodeListValue): string {
    return this.i18n.name(value);
  }

  // Τα πεδία του άλλου τύπου απενεργοποιούνται, ώστε να μη μετρούν στην εγκυρότητα.
  choose(kind: AccountKind): void {
    this.kind.set(kind);
    this.error.set(null);
    for (const name of CANDIDATE_FIELDS) {
      const control = this.form.controls[name];
      if (kind === 'candidate') control.enable();
      else control.disable();
    }
    for (const name of EMPLOYER_FIELDS) {
      const control = this.form.controls[name];
      if (kind === 'employer') control.enable();
      else control.disable();
    }
  }

  // «Με άλλο email»: πίσω στην κανονική εγγραφή.
  dropIdentity(): void {
    forgetSignup();
    this.identity.set(null);
    this.form.controls.email.enable();
    this.form.controls.email.setValue('');
  }

  continue(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.identity()) {
      this.registerWithIdentity();
      return;
    }
    const details = this.details();
    const email = details.email.toLowerCase();
    if (this.token && this.verifiedEmail() === email) {
      this.error.set(null);
      this.step.set('password');
      return;
    }
    this.token = null;
    this.submitting.set(true);
    this.error.set(null);
    this.verification
      .verify(email, 'signup', () =>
        this.kind() === 'employer'
          ? this.auth.requestEmployerSignupCode({ ...this.employer(), language: this.i18n.lang() })
          : this.auth.requestSignupCode({ ...details, language: this.i18n.lang() }),
      )
      .pipe(finalize(() => this.submitting.set(false)))
      .subscribe({
        next: (token) => {
          this.token = token;
          this.verifiedEmail.set(email);
          this.step.set('password');
        },
        error: (error: unknown) => {
          this.error.set(error);
          this.markServerErrors(error);
        },
      });
  }

  submit(): void {
    if (this.passwordForm.invalid || !this.token) {
      this.passwordForm.markAllAsTouched();
      return;
    }
    this.submitting.set(true);
    this.error.set(null);
    const details = this.details();
    const { password, confirmPassword } = this.passwordForm.getRawValue();
    const secret = { password, confirmPassword, verificationToken: this.token, language: this.i18n.lang() };
    const employer = this.kind() === 'employer';
    (employer
      ? this.auth.registerEmployer({ ...this.employer(), ...secret })
      : this.auth.register({ ...details, ...secret }, this.cv())
    )
      .pipe(finalize(() => this.submitting.set(false)))
      .subscribe({
        next: () =>
          void this.router.navigate(['/login'], {
            queryParams: { registered: employer ? 'employer' : 1 },
            state: { username: details.username },
          }),
        error: (error: unknown) => this.registrationFailed(error),
      });
  }

  // Με Google / GitHub: ο λογαριασμός γράφεται κατευθείαν, και το ίδιο εισιτήριο φέρνει μετά το login.
  private registerWithIdentity(): void {
    const identityToken = this.identity()!.identityToken;
    this.submitting.set(true);
    this.error.set(null);
    const proof = { identityToken, language: this.i18n.lang() };
    (this.kind() === 'employer'
      ? this.auth.registerEmployer({ ...this.employer(), ...proof })
      : this.auth.register({ ...this.details(), ...proof }, this.cv())
    )
      .pipe(
        switchMap(() => this.auth.exchangeOAuthTicket(identityToken)),
        finalize(() => this.submitting.set(false)),
      )
      .subscribe({
        next: () => {
          forgetSignup();
          void this.router.navigateByUrl(takeReturnUrl());
        },
        error: (error: unknown) => {
          this.error.set(error);
          if (apiErrorBody(error)?.code === 'OAUTH_TICKET_INVALID') {
            this.dropIdentity();
            return;
          }
          this.markServerErrors(error);
        },
      });
  }

  back(): void {
    this.error.set(null);
    this.step.set('details');
  }

  pickCategories(ids: number[]): void {
    this.form.controls.jobCategoryIds.setValue(ids);
  }

  pickTechnologies(picks: TechnologyPick[]): void {
    this.form.controls.technologies.setValue(picks);
  }

  technologyError(): MessageKey {
    const control = this.form.controls.technologies;
    return control.hasError('level') ? 'technology.levelRequired' : 'technology.required';
  }

  // Ένα επικολλημένο https://github.com/... γίνεται σκέτο username μόλις φύγει ο κέρσορας.
  tidyGithub(): void {
    const control = this.form.controls.githubUsername;
    const username = toGithubUsername(control.value);
    if (username !== control.value) control.setValue(username);
  }

  invalid(name: DetailsField): boolean {
    const control = this.form.controls[name];
    return control.touched && control.invalid;
  }

  private details() {
    const { username, firstname, lastname, email, employmentStatusId, jobCategoryIds, birthDate, cityId, technologies,
      githubUsername } = this.form.getRawValue();
    return {
      username,
      firstname,
      lastname,
      email,
      employmentStatusId: employmentStatusId!,
      jobCategoryIds,
      birthDate,
      cityId: cityId!,
      technologies,
      githubUsername: githubValue(githubUsername),
    };
  }

  private employer() {
    const { username, firstname, lastname, email, companyName, vatNumber, cityId, website } = this.form.getRawValue();
    return {
      username,
      firstname,
      lastname,
      email,
      companyName: companyName.trim(),
      vatNumber: vatNumber.trim(),
      cityId: cityId!,
      website: website.trim(),
    };
  }

  private registrationFailed(error: unknown): void {
    this.error.set(error);
    const body = apiErrorBody(error);
    if (body?.code === 'VERIFICATION_TOKEN_INVALID') {
      this.token = null;
      this.verifiedEmail.set(null);
      this.verification.forget();
      this.step.set('details');
      return;
    }
    for (const name of Object.keys(body?.errors ?? {}).filter((field) => field in PASSWORD_FIELDS)) {
      const control = this.passwordForm.controls[PASSWORD_FIELDS[name]];
      control.setErrors({ server: true });
      control.markAsTouched();
    }
    if (this.markServerErrors(error)) {
      this.step.set('details');
    }
  }

  private markServerErrors(error: unknown): boolean {
    const body = apiErrorBody(error);
    const names: string[] = Object.keys(body?.errors ?? {}).filter((name) => name in this.form.controls);
    const match = /^(\w+?)(AlreadyExists|InvalidArgument)$/.exec(body?.code ?? '');
    if (match && SERVER_FIELDS[match[1]]) {
      names.push(SERVER_FIELDS[match[1]]);
    }
    for (const name of names) {
      const control = this.form.get(name);
      control?.setErrors({ server: true });
      control?.markAsTouched();
    }
    return names.length > 0;
  }
}
