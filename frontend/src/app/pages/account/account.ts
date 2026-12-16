import { DOCUMENT } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { forkJoin, switchMap } from 'rxjs';

import { CategoryChoice, CategoryOption } from '../../components/category-choice/category-choice';
import { DateInput } from '../../components/date-input/date-input';
import { TechnologyPicker } from '../../components/technology-picker/technology-picker';
import { CvUpload } from '../../components/cv-upload/cv-upload';
import { ImageUpload } from '../../components/image-upload/image-upload';
import { NewPasswordFields } from '../../components/new-password-fields/new-password-fields';
import { EmailVerification } from '../../components/verification-dialog/email-verification';
import { AuthService } from '../../core/auth/auth.service';
import { apiErrorBody, apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { avatarDataUrl, defaultAvatar } from '../../shared/avatars';
import { adultBirthDate, birthDateBounds } from '../../shared/birth-date';
import { CodeListValue } from '../../shared/interfaces/code-list';
import { MAX_CANDIDATE_TECHNOLOGIES, TechnologyPick, candidateTechnologies, toPicks } from '../../shared/interfaces/technology';
import { LookupService } from '../../shared/services/lookup.service';
import { PASSWORD_PATTERN, passwordsMatch } from '../../shared/password';
import { saveFile } from '../../shared/cv';
import { githubUsername, githubValue, toGithubUsername } from '../../shared/github';
import { Busy } from '../../shared/busy';

const MAX_CATEGORIES = 3;

type Done = 'profile' | 'email' | 'password' | 'cv' | 'emails' | null;
type Part = 'profile' | 'email' | 'password' | 'avatar' | 'cv' | 'emails';

@Component({
  selector: 'app-account',
  imports: [ReactiveFormsModule, TranslatePipe, CategoryChoice, TechnologyPicker, DateInput, ImageUpload, CvUpload, NewPasswordFields, Busy],
  providers: [EmailVerification],
  templateUrl: './account.html',
  styleUrl: './account.css',
})
export class AccountPage {
  protected readonly auth = inject(AuthService);
  private readonly lookup = inject(LookupService);
  private readonly verification = inject(EmailVerification);
  private readonly document = inject(DOCUMENT);
  protected readonly i18n = inject(I18nService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly maxCategories = MAX_CATEGORIES;
  protected readonly maxTechnologies = MAX_CANDIDATE_TECHNOLOGIES;
  protected readonly birthBounds = birthDateBounds();
  readonly user = this.auth.user;
  readonly candidate = computed(() => this.user()?.type === 'CANDIDATE');
  // Λογαριασμός από Google / GitHub χωρίς κωδικό: δεν υπάρχει τωρινός για να ζητηθεί.
  readonly firstPassword = computed(() => this.user()?.hasPassword === false);
  readonly passwordWasSet = signal(false);
  readonly initials = computed(() => {
    const user = this.user();
    return user ? (user.firstname.charAt(0) + user.lastname.charAt(0)).toLocaleUpperCase() : '';
  });

  readonly statuses = signal<CodeListValue[]>([]);
  private readonly categories = signal<CodeListValue[]>([]);
  readonly cities = signal<CodeListValue[]>([]);
  readonly technologyList = signal<CodeListValue[]>([]);
  readonly technologyGroups = signal<CodeListValue[]>([]);
  readonly categoryOptions = computed<CategoryOption[]>(() =>
    this.categories().map((value) => ({ id: value.id, label: this.i18n.name(value), icon: value.icon })),
  );

  readonly done = signal<Done>(null);
  readonly busy = signal<Part | null>(null);
  private readonly errors = signal<Partial<Record<Part, unknown>>>({});

  readonly profile = this.fb.group({
    firstname: ['', [Validators.required, Validators.maxLength(100)]],
    lastname: ['', [Validators.required, Validators.maxLength(100)]],
    employmentStatusId: [null as number | null],
    jobCategoryIds: [[] as number[]],
    birthDate: ['', adultBirthDate],
    cityId: [null as number | null],
    technologies: this.fb.control<TechnologyPick[]>([], candidateTechnologies),
    githubUsername: ['', githubUsername],
  });
  readonly githubMax = 100;

  readonly emailForm = this.fb.group({
    email: ['', [Validators.required, Validators.email, Validators.maxLength(150)]],
  });
  readonly email = this.emailForm.controls.email;
  private readonly emailValue = toSignal(this.email.valueChanges, { initialValue: '' });
  readonly sameEmail = computed(() => this.emailValue().trim().toLowerCase() === this.user()?.email);

  readonly password = this.fb.group({
    currentPassword: ['', Validators.required],
    next: this.fb.group(
      {
        password: ['', [Validators.required, Validators.pattern(PASSWORD_PATTERN)]],
        confirmPassword: ['', Validators.required],
      },
      { validators: passwordsMatch },
    ),
  });

  constructor() {
    const user = this.user();
    if (user) {
      this.profile.patchValue({ firstname: user.firstname, lastname: user.lastname });
      this.email.setValue(user.email);
    }
    if (!this.candidate()) {
      for (const name of ['birthDate', 'cityId', 'technologies', 'githubUsername'] as const) {
        this.profile.controls[name].disable();
      }
      return;
    }
    forkJoin({
      statuses: this.lookup.getCodeList('EMPLOYMENT_STATUS'),
      categories: this.lookup.getCodeList('JOB_CATEGORY'),
      cities: this.lookup.getCodeList('CITY'),
      technologies: this.lookup.getCodeList('TECHNOLOGY'),
      groups: this.lookup.getCodeList('TECH_GROUP'),
    }).subscribe({
      next: ({ statuses, categories, cities, technologies, groups }) => {
        this.statuses.set(statuses);
        this.categories.set(categories);
        this.cities.set(cities);
        this.technologyGroups.set(groups);
        const current = this.user();
        // Μια ανενεργή τεχνολογία που έχει ήδη ο χρήστης μένει διαθέσιμη, για να μη χαθεί με το Save.
        const mine = (current?.technologies ?? []).map((skill) => skill.technology);
        this.technologyList.set([...technologies, ...mine.filter((value) => !technologies.some((t) => t.id === value.id))]);
        if (current) {
          this.profile.patchValue({
            employmentStatusId: statuses.find((value) => value.ucode === current.employmentStatus)?.id ?? null,
            jobCategoryIds: categories
              .filter((value) => current.jobCategories?.includes(value.ucode))
              .map((value) => value.id),
            birthDate: current.birthDate ?? '',
            cityId: cities.find((value) => value.ucode === current.city)?.id ?? null,
            technologies: toPicks(current.technologies),
            githubUsername: current.githubUsername ?? '',
          });
        }
      },
      error: (error: unknown) => this.fail('profile', error),
    });
  }

  // Email για αιτήσεις, καταστάσεις και μηνύματα (V34): μόνο υποψήφιοι και recruiters· ανοιχτά από προεπιλογή.
  readonly mailable = computed(() => {
    const type = this.auth.user()?.type;
    return type === 'CANDIDATE' || type === 'RECRUITER';
  });
  readonly emailsOn = computed(() => this.auth.user()?.emailNotifications !== false);

  toggleEmails(on: boolean): void {
    this.start('emails');
    this.auth.changePreferences({ emailNotifications: on }).subscribe({
      next: () => this.finish('emails'),
      error: (error) => this.fail('emails', error),
    });
  }

  error(part: Part): string | null {
    const error = this.errors()[part];
    return error ? apiErrorMessage(error, this.i18n) : null;
  }

  invalid(control: { touched: boolean; invalid: boolean }): boolean {
    return control.touched && control.invalid;
  }

  name(value: CodeListValue): string {
    return this.i18n.name(value);
  }


  uploadAvatar(file: File): void {
    this.start('avatar');
    this.auth.uploadAvatar(file).subscribe({ next: () => this.busy.set(null), error: (e: unknown) => this.fail('avatar', e) });
  }

  astronaut(uuid: string): string {
    return avatarDataUrl(defaultAvatar(uuid));
  }

  removeAvatar(): void {
    this.start('avatar');
    this.auth.removeAvatar().subscribe({ next: () => this.busy.set(null), error: (e: unknown) => this.fail('avatar', e) });
  }

  uploadCv(file: File): void {
    this.start('cv');
    this.auth.uploadCv(file).subscribe({ next: () => this.finish('cv'), error: (e: unknown) => this.fail('cv', e) });
  }

  removeCv(): void {
    this.start('cv');
    this.auth.removeCv().subscribe({ next: () => this.busy.set(null), error: (e: unknown) => this.fail('cv', e) });
  }

  downloadCv(): void {
    const name = this.user()?.cvFileName ?? 'cv.pdf';
    this.auth.downloadCv().subscribe({
      next: (blob) => saveFile(blob, name, this.document),
      error: (e: unknown) => this.fail('cv', e),
    });
  }

  tidyGithub(): void {
    const control = this.profile.controls.githubUsername;
    const username = toGithubUsername(control.value);
    if (username !== control.value) control.setValue(username);
  }

  saveProfile(): void {
    const value = this.profile.getRawValue();
    if (this.profile.invalid) {
      this.profile.markAllAsTouched();
      return;
    }
    this.start('profile');
    this.auth
      .updateAccount({
        firstname: value.firstname.trim(),
        lastname: value.lastname.trim(),
        employmentStatusId: this.candidate() ? value.employmentStatusId : null,
        jobCategoryIds: this.candidate() ? value.jobCategoryIds : [],
        birthDate: this.candidate() ? value.birthDate || null : null,
        cityId: this.candidate() ? value.cityId : null,
        technologies: this.candidate() ? value.technologies : [],
        githubUsername: this.candidate() ? githubValue(value.githubUsername) : null,
      })
      .subscribe({
        next: () => this.finish('profile'),
        error: (error: unknown) => {
          this.fail('profile', error);
          for (const field of Object.keys(apiErrorBody(error)?.errors ?? {})) {
            this.profile.get(field)?.setErrors({ server: true });
          }
        },
      });
  }

  changeEmail(): void {
    const address = this.email.value.trim();
    if (this.email.invalid) {
      this.email.markAsTouched();
      return;
    }
    if (this.sameEmail()) {
      return;
    }
    this.start('email');
    this.verification
      .verify(address, 'signup', () => this.auth.requestEmailChangeCode(address, this.i18n.lang()))
      .pipe(switchMap((token) => this.auth.changeEmail(token)))
      .subscribe({
        next: () => this.finish('email'),
        error: (error: unknown) => this.fail('email', error),
        complete: () => this.busy.update((part) => (part === 'email' ? null : part)),
      });
  }

  changePassword(): void {
    const first = this.firstPassword();
    if (first ? this.password.controls.next.invalid : this.password.invalid) {
      this.password.markAllAsTouched();
      return;
    }
    const value = this.password.getRawValue();
    this.start('password');
    this.auth.changePassword(first ? null : value.currentPassword, value.next.password, value.next.confirmPassword).subscribe({
      next: () => {
        this.password.reset();
        this.passwordWasSet.set(first);
        this.finish('password');
      },
      error: (error: unknown) => {
        // Ο λάθος τωρινός κωδικός φαίνεται μόνο κάτω από το πεδίο του.
        if (apiErrorBody(error)?.code === 'CurrentPasswordInvalidArgument') {
          this.busy.set(null);
          this.password.controls.currentPassword.setErrors({ server: true });
          this.password.controls.currentPassword.markAsTouched();
        } else {
          this.fail('password', error);
        }
      },
    });
  }

  private start(part: Part): void {
    this.busy.set(part);
    this.done.set(null);
    this.errors.update((errors) => ({ ...errors, [part]: null }));
  }

  private finish(part: Exclude<Done, null>): void {
    this.busy.set(null);
    this.done.set(part);
  }

  private fail(part: Part, error: unknown): void {
    this.busy.set(null);
    this.errors.update((errors) => ({ ...errors, [part]: error }));
  }
}
