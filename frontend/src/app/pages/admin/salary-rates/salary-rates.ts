import { Component, computed, inject, signal } from '@angular/core';
import { FormArray, FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable } from 'rxjs';

import { DateInput } from '../../../components/date-input/date-input';
import { apiErrorMessage } from '../../../core/http/api-error';
import { TranslatePipe } from '../../../core/i18n/i18n.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages.en';
import {
  SalaryRateYear,
  SalaryRateYearRequest,
  SalaryTaxBracket,
  SalaryTaxReduction,
  SalaryYearSummary,
} from '../../../shared/interfaces/salary';
import { SalaryService } from '../../../shared/services/salary.service';
import { Busy } from '../../../shared/busy';

const PERCENT = [Validators.required, Validators.min(0), Validators.max(100)];

@Component({
  selector: 'app-salary-rates',
  imports: [ReactiveFormsModule, TranslatePipe, DateInput, Busy],
  templateUrl: './salary-rates.html',
  styleUrl: './salary-rates.css',
})
export class SalaryRates {
  private readonly salaryService = inject(SalaryService);
  private readonly i18n = inject(I18nService);
  private readonly fb = inject(FormBuilder);

  readonly years = signal<SalaryYearSummary[]>([]);
  readonly current = signal<SalaryRateYear | null>(null);
  // Νέο έτος: η φόρμα έχει τα στοιχεία του προηγούμενου, και το Save το δημιουργεί.
  readonly creating = signal(false);
  readonly working = signal(false);
  readonly notice = signal<{ key: MessageKey; params?: Record<string, string | number> } | null>(null);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  readonly form = this.fb.group({
    taxYear: this.fb.control<number | null>(null, [Validators.required, Validators.min(2000), Validators.max(2100)]),
    employeePct: this.fb.control<number | null>(null, PERCENT),
    employerPct: this.fb.control<number | null>(null, PERCENT),
    contributionCeiling: this.fb.control<number | null>(null, [Validators.required, Validators.min(0.01)]),
    sourceUrl: this.fb.control<string | null>(null, [Validators.maxLength(500), Validators.pattern(/^https?:\/\/\S+$/)]),
    checkedOn: this.fb.control<string | null>(null),
    brackets: this.fb.array<FormGroup>([]),
    reductions: this.fb.array<FormGroup>([]),
  });

  constructor() {
    this.loadYears(true);
  }

  get brackets(): FormArray<FormGroup> {
    return this.form.controls.brackets;
  }

  get reductions(): FormArray<FormGroup> {
    return this.form.controls.reductions;
  }

  // Μια νέα κλίμακα ξεκινά όταν αλλάζει η ηλικία ή τα παιδιά: εκεί μπαίνει διαχωριστική γραμμή.
  startsScale(index: number): boolean {
    if (index === 0) return true;
    const [a, b] = [this.brackets.at(index - 1).value, this.brackets.at(index).value];
    return a['maxAge'] !== b['maxAge'] || a['children'] !== b['children'];
  }

  select(taxYear: number): void {
    this.reset();
    this.salaryService.getYear(taxYear).subscribe({
      next: (year) => this.show(year),
      error: (error: unknown) => this.error.set(error),
    });
  }

  newYear(): void {
    const base = this.current();
    if (!base) return;
    const latest = Math.max(...this.years().map((year) => year.taxYear));
    this.reset();
    this.show({ ...base, taxYear: latest + 1, checkedOn: null, active: false });
    this.current.set(null);
    this.creating.set(true);
  }

  addBracket(after?: number): void {
    const source = after != null ? this.brackets.at(after).value : null;
    const row = this.bracketRow({
      maxAge: source?.['maxAge'] ?? null,
      children: source?.['children'] ?? 0,
      upTo: null,
      ratePct: 0,
    });
    if (after == null) this.brackets.push(row);
    else this.brackets.insert(after + 1, row);
    this.form.markAsDirty();
  }

  removeBracket(index: number): void {
    this.brackets.removeAt(index);
    this.form.markAsDirty();
  }

  addReduction(): void {
    const next = Math.max(-1, ...this.reductions.controls.map((row) => Number(row.value['children']))) + 1;
    this.reductions.push(this.reductionRow({ children: next, amount: 0, phaseOutFrom: null, phaseOutPer1000: 0 }));
    this.form.markAsDirty();
  }

  removeReduction(index: number): void {
    this.reductions.removeAt(index);
    this.form.markAsDirty();
  }

  save(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    const request: SalaryRateYearRequest = {
      taxYear: value.taxYear!,
      employeePct: value.employeePct!,
      employerPct: value.employerPct!,
      contributionCeiling: value.contributionCeiling!,
      sourceUrl: value.sourceUrl?.trim() || null,
      checkedOn: value.checkedOn || null,
      brackets: value.brackets as SalaryTaxBracket[],
      reductions: value.reductions as SalaryTaxReduction[],
    };
    const call = this.creating() ? this.salaryService.createYear(request) : this.salaryService.updateYear(request);
    this.run(call, 'salaryAdmin.saved');
  }

  setActive(active: boolean): void {
    const year = this.current();
    if (!year) return;
    this.run(this.salaryService.setActive(year.taxYear, active),
      active ? 'salaryAdmin.activated' : 'salaryAdmin.deactivated');
  }

  private run(call: Observable<SalaryRateYear>, done: MessageKey): void {
    this.working.set(true);
    this.notice.set(null);
    this.error.set(null);
    call.subscribe({
      next: (year) => {
        this.show(year);
        this.notice.set({ key: done, params: { year: year.taxYear } });
        this.working.set(false);
        this.loadYears(false);
      },
      error: (error: unknown) => {
        this.error.set(error);
        this.working.set(false);
      },
    });
  }

  loadYears(openFirst: boolean): void {
    this.salaryService.getYears().subscribe({
      next: (years) => {
        this.years.set(years);
        const first = years.find((year) => year.active) ?? years[0];
        if (openFirst && first) this.select(first.taxYear);
      },
      error: (error: unknown) => this.error.set(error),
    });
  }

  private reset(): void {
    this.notice.set(null);
    this.error.set(null);
    this.creating.set(false);
  }

  private show(year: SalaryRateYear): void {
    this.current.set(year);
    this.creating.set(false);
    this.form.patchValue({
      taxYear: year.taxYear,
      employeePct: year.employeePct,
      employerPct: year.employerPct,
      contributionCeiling: year.contributionCeiling,
      sourceUrl: year.sourceUrl,
      checkedOn: year.checkedOn,
    });
    this.brackets.clear();
    year.brackets.forEach((bracket) => this.brackets.push(this.bracketRow(bracket)));
    this.reductions.clear();
    year.reductions.forEach((reduction) => this.reductions.push(this.reductionRow(reduction)));
    this.form.markAsPristine();
  }

  private bracketRow(bracket: SalaryTaxBracket): FormGroup {
    return this.fb.group({
      maxAge: [bracket.maxAge, [Validators.min(18), Validators.max(100)]],
      children: [bracket.children, [Validators.required, Validators.min(0), Validators.max(20)]],
      upTo: [bracket.upTo, Validators.min(0.01)],
      ratePct: [bracket.ratePct, PERCENT],
    });
  }

  private reductionRow(reduction: SalaryTaxReduction): FormGroup {
    return this.fb.group({
      children: [reduction.children, [Validators.required, Validators.min(0), Validators.max(20)]],
      amount: [reduction.amount, [Validators.required, Validators.min(0)]],
      phaseOutFrom: [reduction.phaseOutFrom, Validators.min(0)],
      phaseOutPer1000: [reduction.phaseOutPer1000 ?? 0, Validators.min(0)],
    });
  }
}
