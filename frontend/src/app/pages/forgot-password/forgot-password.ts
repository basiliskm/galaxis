import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';

import { NewPasswordFields } from '../../components/new-password-fields/new-password-fields';
import { EmailVerification } from '../../components/verification-dialog/email-verification';
import { AuthService } from '../../core/auth/auth.service';
import { apiErrorBody, apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { PASSWORD_PATTERN, passwordsMatch } from '../../shared/password';
import { Busy } from '../../shared/busy';

@Component({
  selector: 'app-forgot-password',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, NewPasswordFields, Busy],
  providers: [EmailVerification],
  templateUrl: './forgot-password.html',
})
export class ForgotPassword {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nService);
  private readonly verification = inject(EmailVerification);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly emailForm = this.fb.group({
    email: ['', [Validators.required, Validators.email, Validators.maxLength(150)]],
  });

  readonly passwordForm = this.fb.group(
    {
      password: ['', [Validators.required, Validators.pattern(PASSWORD_PATTERN)]],
      confirmPassword: ['', Validators.required],
    },
    { validators: passwordsMatch },
  );

  readonly step = signal<'email' | 'password'>('email');
  readonly verifiedEmail = signal<string | null>(null);
  private token: string | null = null;

  readonly submitting = signal(false);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  sendCode(): void {
    if (this.emailForm.invalid) {
      this.emailForm.markAllAsTouched();
      return;
    }
    const email = this.emailForm.getRawValue().email.trim().toLowerCase();
    this.submitting.set(true);
    this.error.set(null);
    this.verification
      .verify(email, 'reset', () => this.auth.requestPasswordResetCode(email, this.i18n.lang()))
      .pipe(finalize(() => this.submitting.set(false)))
      .subscribe({
        next: (token) => {
          this.token = token;
          this.verifiedEmail.set(email);
          this.step.set('password');
        },
        error: (error: unknown) => this.error.set(error),
      });
  }

  submit(): void {
    if (this.passwordForm.invalid || !this.token) {
      this.passwordForm.markAllAsTouched();
      return;
    }
    this.submitting.set(true);
    this.error.set(null);
    const { password, confirmPassword } = this.passwordForm.getRawValue();
    this.auth
      .resetPassword(this.token, password, confirmPassword)
      .pipe(finalize(() => this.submitting.set(false)))
      .subscribe({
        next: () =>
          void this.router.navigate(['/login'], {
            queryParams: { reset: 1 },
            state: { username: this.verifiedEmail() },
          }),
        error: (error: unknown) => this.resetFailed(error),
      });
  }

  private resetFailed(error: unknown): void {
    this.error.set(error);
    const body = apiErrorBody(error);
    if (body?.code === 'VERIFICATION_TOKEN_INVALID') {
      this.token = null;
      this.verification.forget();
      this.step.set('email');
      return;
    }
    // Το passwordConfirmed του server είναι η επιβεβαίωση.
    const fields: Record<string, 'password' | 'confirmPassword'> = {
      password: 'password',
      confirmPassword: 'confirmPassword',
      passwordConfirmed: 'confirmPassword',
    };
    for (const name of Object.keys(body?.errors ?? {}).filter((field) => field in fields)) {
      const control = this.passwordForm.controls[fields[name]];
      control.setErrors({ server: true });
      control.markAsTouched();
    }
  }
}
