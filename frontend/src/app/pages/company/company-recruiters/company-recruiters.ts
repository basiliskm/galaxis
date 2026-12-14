import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { apiErrorBody, apiErrorMessage } from '../../../core/http/api-error';
import { TranslatePipe } from '../../../core/i18n/i18n.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages.en';
import { CompanyRecruiter } from '../../../shared/interfaces/company';
import { CompanyService } from '../../../shared/services/company.service';
import { PASSWORD_PATTERN } from '../../../shared/password';
import { USERNAME_PATTERN } from '../../../shared/username';
import { Loader } from '../../../components/loader/loader';
import { Busy } from '../../../shared/busy';

// Οι recruiters μιας εταιρείας: τους βλέπουν τα μέλη της και ο admin· ο Head of HR και ο admin
// φτιάχνουν νέους και δίνουν ή παίρνουν το Head of HR.
@Component({
  selector: 'app-company-recruiters',
  imports: [ReactiveFormsModule, TranslatePipe, Loader, Busy],
  templateUrl: './company-recruiters.html',
  styleUrl: './company-recruiters.css',
})
export class CompanyRecruiters {
  private readonly companyService = inject(CompanyService);
  private readonly auth = inject(AuthService);
  protected readonly i18n = inject(I18nService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly companyId = input.required<number>();
  readonly manage = input(false);
  // Ο Head of HR έδωσε ή πήρε το δικό του δικαίωμα: η σελίδα ξαναδιαβάζει την εταιρεία.
  readonly ownRightChanged = output<void>();

  readonly recruiters = signal<CompanyRecruiter[]>([]);
  readonly loading = signal(true);
  readonly working = signal(false);
  readonly formOpen = signal(false);
  readonly notice = signal<{ key: MessageKey; params?: Record<string, string> } | null>(null);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  readonly form = this.fb.group({
    firstname: ['', [Validators.required, Validators.maxLength(100)]],
    lastname: ['', [Validators.required, Validators.maxLength(100)]],
    username: ['', [Validators.required, Validators.pattern(USERNAME_PATTERN)]],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(150)]],
    password: ['', [Validators.required, Validators.pattern(PASSWORD_PATTERN)]],
  });

  constructor() {
    effect(() => this.load(this.companyId()));
  }

  isMe(recruiter: CompanyRecruiter): boolean {
    return recruiter.uuid === this.auth.user()?.uuid;
  }

  create(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    this.run(
      this.companyService.createRecruiter(this.companyId(), { ...value, email: value.email.trim() }),
      (recruiter) => {
        this.recruiters.update((all) => [...all, recruiter]);
        this.form.reset();
        this.formOpen.set(false);
        this.notice.set({ key: 'recruiters.created', params: { email: recruiter.email } });
      },
    );
  }

  setHr(recruiter: CompanyRecruiter, hr: boolean): void {
    this.run(this.companyService.setHr(this.companyId(), recruiter.uuid, hr), (saved) => {
      this.recruiters.update((all) => all.map((other) => (other.uuid === saved.uuid ? saved : other)));
      const name = saved.firstname + ' ' + saved.lastname;
      this.notice.set({ key: hr ? 'recruiters.hrGranted' : 'recruiters.hrRevoked', params: { name } });
      if (this.isMe(saved)) {
        this.auth.refreshUser();
        this.ownRightChanged.emit();
      }
    });
  }

  private load(id: number): void {
    this.loading.set(true);
    this.companyService.getRecruiters(id).subscribe({
      next: (recruiters) => {
        this.recruiters.set(recruiters);
        this.loading.set(false);
      },
      error: (error: unknown) => {
        this.error.set(error);
        this.loading.set(false);
      },
    });
  }

  private run<T>(request: Observable<T>, done: (result: T) => void): void {
    this.working.set(true);
    this.notice.set(null);
    this.error.set(null);
    request.subscribe({
      next: (result) => {
        this.working.set(false);
        done(result);
      },
      error: (error: unknown) => {
        this.working.set(false);
        this.error.set(error);
        for (const name of Object.keys(apiErrorBody(error)?.errors ?? {})) {
          const control = this.form.get(name);
          control?.setErrors({ server: true });
          control?.markAsTouched();
        }
      },
    });
  }
}
