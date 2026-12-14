import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { CompanyProfile } from '../../shared/interfaces/company';
import { CompanyService } from '../../shared/services/company.service';
import { CompanyPage } from './company';

const ATHENS = { id: 31, ucode: 'CITY_ATHENS', description: 'Athens', descriptionEl: 'Αθήνα', icon: null, mapX: 1, mapY: 1, groupId: null };
const PROFILE: CompanyProfile = {
  id: 7,
  name: 'Orbit Labs',
  description: 'Developer tools',
  mission: 'Tools for developers',
  website: 'https://www.orbit.example',
  email: 'hello@orbit.example',
  phone: null,
  address: null,
  vatNumber: '094014201',
  city: ATHENS,
  size: { id: 41, ucode: 'SIZE_11_50', description: '11-50 employees', descriptionEl: '11-50 εργαζόμενοι', icon: null, mapX: null, mapY: null, groupId: null },
  sectors: [{ id: 51, ucode: 'SEC_SOFTWARE', description: 'Software & SaaS', descriptionEl: 'Λογισμικό & SaaS', icon: null, mapX: null, mapY: null, groupId: null }],
  offices: [{ ...ATHENS, id: 32, ucode: 'CITY_PATRAS', description: 'Patras', descriptionEl: 'Πάτρα' }],
  technologies: [],
  editable: false,
  manageRecruiters: false,
  logo: null,
  openJobs: [{ uuid: 'j-1', title: 'Go Developer', cityName: 'Athens', cityNameEl: 'Αθήνα', workMode: 'REMOTE', employmentType: 'FULL_TIME' }],
};

describe('CompanyPage', () => {
  function render(profile: CompanyProfile | HttpErrorResponse, lang: 'el' | 'en' = 'en', companyOfUser: number | null = null) {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [CompanyPage],
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            loggedIn: () => true,
            hasRole: () => false,
            user: () => ({ uuid: 'u-1', company: companyOfUser === null ? null : { id: companyOfUser, name: 'Orbit Labs', hr: true } }),
          },
        },
        {
          provide: CompanyService,
          useValue: {
            getProfile: () => (profile instanceof HttpErrorResponse ? throwError(() => profile) : of(profile)),
            getRecruiters: () => of([{ uuid: 'u-1', firstname: 'Eleni', lastname: 'Markou', email: 'eleni@orbit.example',
              registered: '2026-12-10T09:00:00Z', hr: true, active: true }]),
          },
        },
      ],
    });
    TestBed.inject(I18nService).setLang(lang);
    const fixture = TestBed.createComponent(CompanyPage);
    fixture.componentRef.setInput('id', '7');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the profile in the screen language, with the open jobs and no edit button for visitors', () => {
    const page = render(PROFILE, 'el');

    expect(page.querySelector('h1')?.textContent).toContain('Orbit Labs');
    expect(page.textContent).toContain('Tools for developers');
    expect(page.textContent).toContain('11-50 εργαζόμενοι');
    expect(page.textContent).toContain('Λογισμικό & SaaS');
    expect(page.textContent).toContain('Πάτρα');
    expect(page.querySelector('a[href="/jobs/j-1"]')?.textContent).toContain('Go Developer');
    expect(page.querySelector('a[href="/companies/7/edit"]')).toBeNull();
  });

  it('offers editing to the recruiters of the company', () => {
    const page = render({ ...PROFILE, editable: true, openJobs: [] });

    expect(page.querySelector('a[href="/companies/7/edit"]')).toBeTruthy();
    expect(page.textContent).toContain('No open jobs right now.');
  });

  it('lists the recruiters only to the recruiters of the company', () => {
    expect(render(PROFILE).querySelector('app-company-recruiters')).toBeNull();
    expect(render(PROFILE, 'en', 8).querySelector('app-company-recruiters')).toBeNull();

    const page = render({ ...PROFILE, editable: true, manageRecruiters: true }, 'en', 7);
    expect(page.querySelector('app-company-recruiters')?.textContent).toContain('eleni@orbit.example');
    expect(page.textContent).toContain('joined on 10/12/2026');
  });

  it('says so when the company does not exist', () => {
    const page = render(new HttpErrorResponse({ status: 404, error: { code: 'CompanyNotFound' } }));

    expect(page.querySelector('.alert-warning')?.textContent).toContain('This company does not exist.');
  });
});
