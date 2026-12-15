import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { todayInGreece } from '../../shared/today';
import { SalaryCalculation, SalaryRateYear } from '../../shared/interfaces/salary';
import { SalaryService } from '../../shared/services/salary.service';
import { SalaryPage } from './salary';

const RATES = {
  taxYear: 2026, employeePct: 13.37, employerPct: 21.79, contributionCeiling: 7761.94,
  sourceUrl: 'https://www.aade.gr', checkedOn: '2026-12-11', active: true, brackets: [], reductions: [],
} as SalaryRateYear;

const RESULT: SalaryCalculation = {
  taxYear: 2026, sourceUrl: 'https://www.aade.gr', checkedOn: '2026-12-11', employeePct: 13.37, employerPct: 21.79,
  payments: 14, grossAnnual: 20000, grossPerPayment: 1428.57, employeeContributions: 2674, taxableIncome: 17326,
  brackets: [
    { from: 0, upTo: 10000, ratePct: 9, taxed: 10000, tax: 900 },
    { from: 10000, upTo: 20000, ratePct: 20, taxed: 7326, tax: 1465.2 },
    { from: 20000, upTo: null, ratePct: 26, taxed: 0, tax: 0 },
  ],
  taxBeforeReduction: 2365.2, taxReduction: 670.48, incomeTax: 1694.72, netAnnual: 15631.28, netPerPayment: 1116.52,
  employerContributions: 4358, employerCost: 24358,
};

describe('SalaryPage', () => {
  afterEach(() => vi.useRealTimers());

  function render(service: Partial<Record<keyof SalaryService, unknown>>, birthDate?: string) {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [SalaryPage],
      providers: [
        provideRouter([]),
        { provide: SalaryService, useValue: service },
        ...(birthDate ? [{ provide: AuthService, useValue: { user: signal({ birthDate }) } }] : []),
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(SalaryPage);
    fixture.detectChanges();
    return { fixture, page: fixture.componentInstance, element: fixture.nativeElement as HTMLElement };
  }

  it('calculates as the user types and says where the rates come from', async () => {
    vi.useFakeTimers();
    const service = { getRates: vi.fn(() => of(RATES)), calculate: vi.fn(() => of(RESULT)) };
    const { fixture, page, element } = render(service);

    page.form.patchValue({ amount: 20000, period: 'ANNUAL' });
    await vi.advanceTimersByTimeAsync(350);
    fixture.detectChanges();

    expect(service.calculate).toHaveBeenLastCalledWith(
      { amount: 20000, basis: 'GROSS', period: 'ANNUAL', payments: 14, children: 0, age: 35 });
    expect(element.querySelector('.figure')?.textContent).toContain('1,116.52');
    expect(element.querySelectorAll('.breakdown .bracket').length).toBe(3);
    expect(element.querySelector('.bracket.unused')?.textContent).toContain('Above');
    expect(page.shares()).toEqual({ net: 78.2, contributions: 13.4, tax: 8.5 });
    const sources = element.querySelector('.sources')!.textContent!;
    expect(sources).toContain('Rates of 2026');
    expect(sources).toContain('11/12/2026');
  });

  it('starts from the age of the logged-in user, from the birth date of the profile', () => {
    const born = `${Number(todayInGreece().slice(0, 4)) - 27}-01-01`;
    const service = { getRates: vi.fn(() => of(RATES)), calculate: vi.fn(() => of(RESULT)) };

    expect(render(service, born).page.form.controls.age.value).toBe(27);
    expect(render(service).page.form.controls.age.value).toBe(35);
  });

  it('says the rates are being updated when no year is active', () => {
    const notFound = new HttpErrorResponse({ status: 404, error: { code: 'SalaryRatesNotFound', description: '' } });
    const service = { getRates: vi.fn(() => throwError(() => notFound)), calculate: vi.fn() };
    const { fixture, element } = render(service);
    fixture.detectChanges();

    expect(element.querySelector('.alert-warning')?.textContent).toContain('being updated');
    expect(element.querySelector('form')).toBeNull();
  });

  it('starts from the gross salary of a job posting', () => {
    const service = { getRates: vi.fn(() => of(RATES)), calculate: vi.fn(() => of(RESULT)) };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [SalaryPage],
      providers: [provideRouter([]), { provide: SalaryService, useValue: service }],
    });
    const fixture = TestBed.createComponent(SalaryPage);
    fixture.componentRef.setInput('amount', '30000');
    fixture.componentRef.setInput('basis', 'GROSS');
    fixture.componentRef.setInput('period', 'ANNUAL');
    fixture.detectChanges();

    expect(fixture.componentInstance.form.getRawValue()).toMatchObject({ amount: 30000, period: 'ANNUAL' });
  });
});
