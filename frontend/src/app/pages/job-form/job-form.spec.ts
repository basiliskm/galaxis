import { TestBed } from '@angular/core/testing';
import { FormControl, FormGroup } from '@angular/forms';
import { Router, provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { I18nService } from '../../core/i18n/i18n.service';
import { Job, JobForm } from '../../shared/interfaces/job';
import { ApplicationService } from '../../shared/services/application.service';
import { JobService } from '../../shared/services/job.service';
import { LookupService } from '../../shared/services/lookup.service';
import { todayInGreece } from '../../shared/today';
import { JobFormPage, cityUnlessRemote, salaryRange } from './job-form';

const OPEN_JOB = {
  uuid: 'j-1',
  title: 'Java Developer',
  description: 'Spring Boot',
  categoryId: 1,
  cityId: 2,
  cityName: 'Thessaloniki',
  cityNameEl: null,
  workMode: 'HYBRID',
  experienceLevel: 'MID',
  employmentType: 'FULL_TIME',
  salaryMin: null,
  salaryMax: null,
  openings: 3,
  applicationDeadline: null,
  status: 'OPEN',
  managedByYou: true,
  technologies: [],
} as unknown as Job;

describe('cityUnlessRemote', () => {
  const group = (workMode: string, cityId: number | null) =>
    new FormGroup({ workMode: new FormControl(workMode), cityId: new FormControl(cityId) });

  it('asks for a city unless the job is remote', () => {
    expect(cityUnlessRemote(group('HYBRID', null))).toEqual({ cityRequired: true });
    expect(cityUnlessRemote(group('ON_SITE', 2))).toBeNull();
    expect(cityUnlessRemote(group('REMOTE', null))).toBeNull();
  });
});

describe('salaryRange', () => {
  const group = (min: number | null, max: number | null) =>
    new FormGroup({ salaryMin: new FormControl(min), salaryMax: new FormControl(max) });

  it('accepts a range, one end or none', () => {
    expect(salaryRange(group(30000, 42000))).toBeNull();
    expect(salaryRange(group(30000, 30000))).toBeNull();
    expect(salaryRange(group(30000, null))).toBeNull();
    expect(salaryRange(group(null, null))).toBeNull();
  });

  it('rejects a minimum above the maximum', () => {
    expect(salaryRange(group(50000, 42000))).toEqual({ salaryRange: true });
  });
});

describe('todayInGreece', () => {
  it('is already tomorrow in Greece while UTC is still today', () => {
    expect(todayInGreece(new Date('2027-01-31T23:30:00Z'))).toBe('2027-02-01');
    expect(todayInGreece(new Date('2027-01-31T12:00:00Z'))).toBe('2027-01-31');
  });
});

describe('JobFormPage', () => {
  function render(uuid?: string, taken = { hired: 0, openOffers: 0 }, job: Job = OPEN_JOB) {
    localStorage.clear();
    TestBed.resetTestingModule();
    const jobs = {
      create: vi.fn((form: JobForm) => of({ ...OPEN_JOB, ...form, uuid: 'new-1', status: 'DRAFT' })),
      update: vi.fn((id: string, form: JobForm) => of({ ...OPEN_JOB, ...form, uuid: id })),
      getJob: vi.fn(() => of(job)),
    };
    TestBed.configureTestingModule({
      imports: [JobFormPage],
      providers: [
        provideRouter([]),
        { provide: JobService, useValue: jobs },
        {
          provide: LookupService,
          useValue: {
            getCategories: () => of([{ id: 1, ucode: 'CAT_BACKEND', name: 'Backend', nameEl: null, icon: 'server' }]),
            getCodeList: () => of([]),
          },
        },
        { provide: ApplicationService, useValue: { getStats: () => of(taken) } },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(JobFormPage);
    if (uuid) {
      fixture.componentRef.setInput('uuid', uuid);
    }
    fixture.detectChanges();
    return { fixture, page: fixture.componentInstance, jobs, navigate, element: fixture.nativeElement as HTMLElement };
  }

  it('sends a new job as a draft, with empty fields as null', () => {
    const { page, jobs, navigate, fixture } = render();
    page.form.patchValue({ title: '  Java Developer ', categoryId: 1, description: 'Spring Boot', cityId: 2, experienceLevel: 'MID' });

    page.save();
    fixture.detectChanges();

    expect(jobs.create).toHaveBeenCalledWith(
      expect.objectContaining({
        title: 'Java Developer',
        cityId: 2,
        experienceLevel: 'MID',
        salaryMin: null,
        applicationDeadline: null,
        openings: 1,
        technologies: [],
      }),
    );
    expect(navigate).toHaveBeenCalledWith(['/jobs', 'new-1']);
  });

  it('does not send an incomplete form', () => {
    const { page, jobs, element, fixture } = render();

    page.save();
    fixture.detectChanges();

    expect(jobs.create).not.toHaveBeenCalled();
    expect(element.querySelectorAll('.is-invalid').length).toBeGreaterThanOrEqual(3);
  });

  it('keeps the openings at or above the places already taken', () => {
    const { page, element, fixture } = render('j-1', { hired: 1, openOffers: 1 });

    expect(page.form.controls.title.value).toBe('Java Developer');
    expect(element.textContent).toContain('At least 2');

    page.form.controls.openings.setValue(1);
    expect(page.form.controls.openings.hasError('min')).toBe(true);
    page.form.controls.openings.setValue(2);
    expect(page.form.controls.openings.valid).toBe(true);
    fixture.detectChanges();
  });

  it('refuses to edit a closed job', () => {
    const { page, jobs, element } = render('j-1', undefined, { ...OPEN_JOB, status: 'CLOSED' });

    page.save();

    expect(page.form.disabled).toBe(true);
    expect(jobs.update).not.toHaveBeenCalled();
    expect(element.textContent).toContain('can no longer be changed');
  });

  it("refuses to edit another company's job", () => {
    const { page, element } = render('j-1', undefined, { ...OPEN_JOB, managedByYou: false });

    expect(page.form.disabled).toBe(true);
    expect(element.textContent).toContain('Only employers of the company');
  });
});
