import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { Busy } from '../../shared/busy';
import { OAuthButtons } from '../../components/oauth-buttons/oauth-buttons';

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, Busy, OAuthButtons],
  templateUrl: './login.html',
})
export class Login {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly i18n = inject(I18nService);

  readonly form = inject(FormBuilder).nonNullable.group({
    username: [this.arrivedWith('username'), [Validators.required, Validators.maxLength(150)]],
    password: ['', Validators.required],
  });

  readonly submitting = signal(false);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));
  readonly sessionExpired = this.route.snapshot.queryParamMap.get('expired') === 'true';
  readonly notice = this.route.snapshot.queryParamMap.has('registered')
    ? this.route.snapshot.queryParamMap.get('registered') === 'employer'
      ? 'login.registeredEmployer'
      : 'login.registered'
    : this.route.snapshot.queryParamMap.has('reset')
      ? 'login.passwordReset'
      : null;

  submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitting.set(true);
    this.error.set(null);
    const { username, password } = this.form.getRawValue();
    this.auth.login(username.trim(), password).subscribe({
      next: () => void this.router.navigateByUrl(this.returnUrl()),
      error: (error: unknown) => {
        this.error.set(error);
        this.submitting.set(false);
      },
    });
  }

  private arrivedWith(key: string): string {
    const value = this.router.currentNavigation()?.extras.state?.[key];
    return typeof value === 'string' ? value : '';
  }

  returnUrl(): string {
    const url = this.route.snapshot.queryParamMap.get('returnUrl');
    return url && url.startsWith('/') && !url.startsWith('//') ? url : '/';
  }
}
