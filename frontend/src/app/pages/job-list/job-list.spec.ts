import { HttpParams, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { I18nService } from '../../core/i18n/i18n.service';
import { Job } from '../../shared/interfaces/job';
import { LookupService } from '../../shared/services/lookup.service';
import { JobList, daysLeft } from './job-list';

const value = (id: number, ucode: string, description: string, groupId: number | null = null) => ({
  id, ucode, description, descriptionEl: null, icon: null, mapX: null, mapY: null, groupId,
});
const LISTS: Record<string, ReturnType<typeof value>[]> = {
  TECH_GROUP: [value(90, 'TG_LANGUAGE', 'Languages')],
  TECHNOLOGY: [value(91, 'TECH_JAVA', 'Java', 90), value(92, 'TECH_KOTLIN', 'Kotlin', 90)],
  CITY: [value(31, 'CITY_ATHENS', 'Athens'), value(32, 'CITY_THESSALONIKI', 'Thessaloniki')],
  SECTOR: [value(41, 'SEC_FINTECH', 'Fintech'), value(42, 'SEC_GAMING', 'Gaming')],
};
const EMPTY = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };

function job(overrides: Partial<Job>): Job {
  return {
    uuid: 'j-1', title: 'Java developer', description: 'D', companyId: 1, companyName: 'Orbit Pay', companyLogo: null,
    categoryId: 1, categoryName: 'Backend', categoryNameEl: null, cityId: 31, cityName: 'Athens', cityNameEl: 'Αθήνα',
    workMode: 'HYBRID', employmentType: 'FULL_TIME', experienceLevel: 'SENIOR', salaryMin: null, salaryMax: null,
    openings: 1, applicationDeadline: null, status: 'OPEN', acceptingApplications: true, managedByYou: false,
    createdBy: null, createdAt: new Date().toISOString(), technologies: [], myApplication: null,
    ...overrides,
  };
}

describe('JobList', () => {
  function render(query: Record<string, string | string[]> = {}) {
    localStorage.clear();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [JobList],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap(query)) } },
        {
          provide: LookupService,
          useValue: {
            getCategories: () =>
              of([
                { id: 1, ucode: 'CAT_BACKEND', name: 'Backend', nameEl: null, icon: 'server' },
                { id: 4, ucode: 'CAT_MOBILE', name: 'Mobile', nameEl: null, icon: 'phone' },
                { id: 6, ucode: 'CAT_QA_TESTING', name: 'QA & Testing', nameEl: null, icon: 'check' },
              ]),
            getCodeList: (code: string) => of(LISTS[code] ?? []),
            getCompanies: () =>
              of([
                { id: 7, name: 'Orbit Pay', description: null, website: null, cityIds: [], logo: null },
                { id: 8, name: 'Comet Health', description: null, website: null, cityIds: [], logo: null },
              ]),
          },
        },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(JobList);
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    const page = fixture.nativeElement as HTMLElement;
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const box = (id: string) => page.querySelector<HTMLInputElement>(`#${id}`)!;
    const jobsRequest = () => http.expectOne((r) => r.url.endsWith('/jobs'));
    return { fixture, page, http, navigate, box, jobsRequest };
  }

  it('shows every posting by default, newest first', () => {
    const { jobsRequest } = render();

    const params: HttpParams = jobsRequest().request.params;
    expect(params.keys().sort()).toEqual(['page', 'size', 'sort']);
    expect(params.get('sort')).toBe('createdAt,desc');
  });

  it('arrives with the city and categories picked on the home page already chosen', () => {
    const { fixture, page, box, jobsRequest } = render({ categoryId: ['1', '4'], cityId: '32' });

    const request = jobsRequest();
    expect(request.request.params.getAll('categoryId')).toEqual(['1', '4']);
    expect(request.request.params.get('cityId')).toBe('32');
    request.flush(EMPTY);
    fixture.detectChanges();

    expect(box('categoryId-1').checked).toBe(true);
    expect(box('categoryId-4').checked).toBe(true);
    expect(box('categoryId-6').checked).toBe(false);
    expect(page.querySelector<HTMLSelectElement>('#where')!.value).toBe('32');
    const chips = [...page.querySelectorAll('.filter-chip')].map((chip) => chip.textContent?.replace('close', '').trim());
    expect(chips).toEqual(['Thessaloniki', 'Backend', 'Mobile']);
  });

  it('applies a ticked filter at once, from the first page', () => {
    const { fixture, box, navigate, jobsRequest } = render({ experienceLevel: 'MID', page: '2' });
    jobsRequest().flush(EMPTY);
    fixture.detectChanges();

    box('experienceLevel-SENIOR').click();
    box('sectorId-41').click();

    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({ queryParams: expect.objectContaining({ experienceLevel: ['MID', 'SENIOR'], page: null }) }),
    );
    expect(navigate).toHaveBeenLastCalledWith(
      [],
      expect.objectContaining({ queryParams: expect.objectContaining({ sectorId: [41] }) }),
    );
  });

  it('sends every filter of the URL, and drops ids and codes it does not know', () => {
    const { jobsRequest } = render({
      categoryId: ['abc', '4', '-2'],
      workMode: ['REMOTE', 'MOON'],
      companyId: '7',
      withSalary: 'true',
      sort: 'salary',
    });

    const params: HttpParams = jobsRequest().request.params;
    expect(params.getAll('categoryId')).toEqual(['4']);
    expect(params.getAll('workMode')).toEqual(['REMOTE']);
    expect(params.get('companyId')).toBe('7');
    expect(params.get('withSalary')).toBe('true');
    expect(params.get('sort')).toBe('salaryMax,desc');
  });

  it('removes a filter from its chip, and the remote choice of the search bar is the remote filter alone', () => {
    const { fixture, page, navigate, jobsRequest } = render({ technologyId: ['91', '92'], q: 'java' });
    jobsRequest().flush(EMPTY);
    fixture.detectChanges();

    const java = [...page.querySelectorAll<HTMLButtonElement>('.filter-chip')].find((b) => b.textContent?.includes('Java'))!;
    java.click();
    expect(navigate).toHaveBeenLastCalledWith(
      [],
      expect.objectContaining({ queryParams: expect.objectContaining({ technologyId: [92], q: 'java' }) }),
    );

    fixture.componentInstance.searchForm.setValue({ q: ' spring ', where: 'remote' });
    page.querySelector('form')!.dispatchEvent(new Event('submit'));
    expect(navigate).toHaveBeenLastCalledWith(
      [],
      expect.objectContaining({ queryParams: expect.objectContaining({ q: 'spring', cityId: null, workMode: ['REMOTE'] }) }),
    );
  });

  it('sorts from the drop-down', () => {
    const { fixture, page, navigate, jobsRequest } = render();
    jobsRequest().flush(EMPTY);
    fixture.detectChanges();

    const sort = page.querySelector<HTMLSelectElement>('#sort')!;
    sort.value = 'deadline';
    sort.dispatchEvent(new Event('change'));

    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({ queryParams: expect.objectContaining({ sort: 'deadline' }) }),
    );
  });

  it('lists each posting on a row with its city, experience and the days left to apply', () => {
    const { fixture, page, jobsRequest } = render({ q: 'java' });
    const inTwoDays = new Date(Date.now() + 2 * 24 * 60 * 60 * 1000).toISOString().slice(0, 10);
    jobsRequest().flush({
      ...EMPTY,
      totalElements: 2,
      totalPages: 1,
      content: [
        job({ applicationDeadline: inTwoDays }),
        job({ uuid: 'j-2', title: 'DevOps', cityId: null, cityName: null, cityNameEl: null, workMode: 'REMOTE' }),
      ],
    });
    fixture.detectChanges();

    expect(page.querySelector('.results-heading')?.textContent?.trim()).toBe('2 available jobs - java');
    const rows = [...page.querySelectorAll('.job-row')].map((row) => row.textContent?.replace(/\s+/g, ' '));
    expect(rows[0]).toContain('Orbit Pay');
    expect(rows[0]).toContain('Athens');
    expect(rows[0]).toContain('Senior');
    expect(rows[0]).toMatch(/[12] days? left to apply/);
    expect(rows[0]).toContain('today');
    expect(rows[1]).toContain('Remote');
    expect(rows[1]).not.toContain('left to apply');
    expect(page.querySelector('.company-logo.initials')?.textContent).toBe('OP');
  });
});

describe('daysLeft', () => {
  it('counts the days to the deadline from the date in Greece', () => {
    expect(daysLeft('2026-12-20', '2026-12-14')).toBe(6);
    expect(daysLeft('2026-12-14', '2026-12-14')).toBe(0);
  });
});
