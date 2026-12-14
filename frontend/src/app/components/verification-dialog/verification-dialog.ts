import { DIALOG_DATA, DialogRef } from '@angular/cdk/dialog';
import { Component, DestroyRef, HostListener, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { apiErrorBody, apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { VerificationStarted } from '../../shared/interfaces/user';
import { Busy } from '../../shared/busy';

export interface VerificationDialogData {
  email: string;
  started: VerificationStarted;
  purpose: 'signup' | 'reset';
  resend: () => Observable<VerificationStarted>;
  resent?: (started: VerificationStarted) => void;
}

const DEAD_CODE = new Set(['VERIFICATION_BLOCKED', 'VERIFICATION_EXPIRED']);

@Component({
  selector: 'app-verification-dialog',
  imports: [ReactiveFormsModule, TranslatePipe, Busy],
  templateUrl: './verification-dialog.html',
  styleUrl: './verification-dialog.css',
})
export class VerificationDialog {
  readonly data = inject<VerificationDialogData>(DIALOG_DATA);
  private readonly dialogRef = inject<DialogRef<string, VerificationDialog>>(DialogRef);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  readonly code = new FormControl('', {
    nonNullable: true,
    validators: [Validators.required, Validators.pattern(/^[0-9]{5}$/)],
  });
  readonly form = new FormGroup({ code: this.code });

  private readonly started = signal(this.data.started);
  readonly minutes = computed(() =>
    Math.max(1, Math.round((Date.parse(this.started().expiresAt) - Date.now()) / 60_000)),
  );
  readonly secondsLeft = signal(this.data.started.resendAfterSeconds);
  readonly submitting = signal(false);
  readonly resent = signal(false);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  constructor() {
    const timer = setInterval(() => this.secondsLeft.update((seconds) => Math.max(0, seconds - 1)), 1000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));

    this.code.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => {
      const digits = value.replace(/[^0-9]/g, '').slice(0, 5);
      if (digits !== value) {
        this.code.setValue(digits, { emitEvent: false });
      }
    });
  }

  confirm(): void {
    if (this.code.invalid) {
      this.code.markAsTouched();
      return;
    }
    this.submitting.set(true);
    this.error.set(null);
    this.auth.verifyCode(this.started().verificationId, this.code.value).subscribe({
      next: (token) => this.dialogRef.close(token),
      error: (error: unknown) => {
        this.error.set(error);
        this.submitting.set(false);
        this.resent.set(false);
        this.code.setValue('');
        if (!DEAD_CODE.has(apiErrorBody(error)?.code ?? '')) {
          this.code.markAsUntouched();
        }
      },
    });
  }

  resend(): void {
    this.submitting.set(true);
    this.error.set(null);
    this.data.resend().subscribe({
      next: (started) => {
        this.started.set(started);
        this.data.resent?.(started);
        this.secondsLeft.set(started.resendAfterSeconds);
        this.code.reset();
        this.resent.set(true);
        this.submitting.set(false);
      },
      error: (error: unknown) => {
        this.error.set(error);
        this.submitting.set(false);
      },
    });
  }

  @HostListener('keydown.escape')
  cancel(): void {
    this.dialogRef.close();
  }
}
