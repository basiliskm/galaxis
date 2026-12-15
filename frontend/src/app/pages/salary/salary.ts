import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { debounceTime, filter, switchMap, catchError, of, tap } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { apiErrorBody, apiErrorMessage } from '../../core/http/api-error';
import { LocalDatePipe, TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import {
  SalaryBasis,
  SalaryCalculation,
  SalaryCalculationRequest,
  SalaryPeriod,
  SalaryRateYear,
} from '../../shared/interfaces/salary';
import { SalaryService } from '../../shared/services/salary.service';
import { ageOn } from '../../shared/birth-date';
import { todayInGreece } from '../../shared/today';

// Η ηλικία από την ημερομηνία γέννησης του προφίλ, όταν υπάρχει.
function myAge(): number | null {
  const birthDate = inject(AuthService).user()?.birthDate;
  const age = birthDate ? ageOn(birthDate, todayInGreece()) : null;
  return age !== null && age >= 15 && age <= 100 ? age : null;
}

export const AADE_URL = 'https://www.aade.gr';
export const EFKA_URL = 'https://www.e-efka.gov.gr/el/misthotoi';

@Component({
  selector: 'app-salary',
  imports: [ReactiveFormsModule, TranslatePipe, LocalDatePipe],
  templateUrl: './salary.html',
  styleUrl: './salary.css',
})
export class SalaryPage {
  private readonly salaryService = inject(SalaryService);
  protected readonly i18n = inject(I18nService);

  // Από τον σύνδεσμο μιας αγγελίας: ?amount=30000&basis=GROSS&period=ANNUAL
  readonly amount = input<string>();
  readonly basis = input<string>();
  readonly period = input<string>();

  protected readonly aadeUrl = AADE_URL;
  protected readonly efkaUrl = EFKA_URL;
  protected readonly childOptions = Array.from({ length: 11 }, (_, i) => i);

  readonly form = inject(FormBuilder).nonNullable.group({
    amount: [1500 as number | null, [Validators.required, Validators.min(1), Validators.max(10_000_000)]],
    basis: ['GROSS' as SalaryBasis],
    period: ['MONTHLY' as SalaryPeriod],
    payments: [14],
    children: [0],
    age: [(myAge() ?? 35) as number | null, [Validators.required, Validators.min(15), Validators.max(100)]],
  });

  readonly rates = signal<SalaryRateYear | null>(null);
  readonly unavailable = signal(false);
  readonly result = signal<SalaryCalculation | null>(null);
  readonly calculating = signal(false);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  // Πού πάει το μικτό: καθαρά, εισφορές, φόρος, σε % του ετήσιου μικτού.
  readonly shares = computed(() => {
    const r = this.result();
    if (!r || r.grossAnnual <= 0) return null;
    const pct = (value: number) => Math.round((value / r.grossAnnual) * 1000) / 10;
    return { net: pct(r.netAnnual), contributions: pct(r.employeeContributions), tax: pct(r.incomeTax) };
  });

  constructor() {
    this.salaryService.getRates().subscribe({
      next: (rates) => this.rates.set(rates),
      error: (error: unknown) => this.unavailable.set(apiErrorBody(error)?.code === 'SalaryRatesNotFound'),
    });

    effect(() => {
      const amount = Number(this.amount());
      const basis = this.basis();
      const period = this.period();
      untracked(() => {
        if (amount > 0) this.form.controls.amount.setValue(amount);
        if (basis === 'GROSS' || basis === 'NET') this.form.controls.basis.setValue(basis);
        if (period === 'MONTHLY' || period === 'ANNUAL') this.form.controls.period.setValue(period);
      });
    });

    this.form.valueChanges
      .pipe(
        debounceTime(300),
        filter(() => this.form.valid && !this.unavailable()),
        tap(() => this.calculating.set(true)),
        switchMap(() =>
          this.salaryService.calculate(this.form.getRawValue() as SalaryCalculationRequest).pipe(
            catchError((error: unknown) => {
              this.unavailable.set(apiErrorBody(error)?.code === 'SalaryRatesNotFound');
              this.error.set(this.unavailable() ? null : error);
              return of(null);
            }),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        if (result) this.error.set(null);
        this.result.set(result);
        this.calculating.set(false);
      });
    // Πρώτος υπολογισμός με τις αρχικές τιμές.
    queueMicrotask(() => this.form.updateValueAndValidity());
  }

  money(value: number): string {
    return this.i18n.money(value, 2);
  }

  pct(value: number): string {
    return this.i18n.percent(value);
  }

  bracketLabel(from: number, upTo: number | null): string {
    return upTo == null
      ? this.i18n.t('salaryCalc.bracketAbove', { from: this.i18n.money(from) })
      : this.i18n.t('salaryCalc.bracketRange', { from: this.i18n.money(from), upTo: this.i18n.money(upTo) });
  }
}
