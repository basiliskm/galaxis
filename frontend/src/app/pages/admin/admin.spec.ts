import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { User } from '../../shared/interfaces/user';
import { AdminService } from '../../shared/services/admin.service';
import { LookupService } from '../../shared/services/lookup.service';
import { AdminPage } from './admin';

const ME: User = {
  uuid: 'admin-1',
  username: 'admin',
  email: 'admin@example.com',
  firstname: 'Ada',
  lastname: 'Admin',
  type: null,
  admin: true,
  active: true,
};
const MARIA: User = {
  uuid: 'u-2',
  username: 'maria',
  email: 'maria@example.com',
  firstname: 'Maria',
  lastname: 'P',
  type: 'CANDIDATE',
  admin: false,
  active: true,
};

describe('AdminPage', () => {
  function render() {
    localStorage.clear();
    TestBed.resetTestingModule();
    const admin = {
      getUsers: vi.fn(() => of({ content: [ME, MARIA], page: 0, size: 20, totalElements: 2, totalPages: 1 })),
      setActive: vi.fn((uuid: string, active: boolean) => of({ ...MARIA, active })),
      setAdmin: vi.fn((uuid: string, admin: boolean) => of({ ...MARIA, admin })),
      createRecruiter: vi.fn(() => of({ ...MARIA, uuid: 'u-3', email: 'anna@acme.example', type: 'RECRUITER' })),
      getCodeLists: vi.fn(() => of([])),
      deleteUser: vi.fn(() => of(undefined)),
    };
    TestBed.configureTestingModule({
      imports: [AdminPage],
      providers: [
        provideRouter([]),
        { provide: AdminService, useValue: admin },
        { provide: AuthService, useValue: { user: () => ME, hasRole: () => true } },
        {
          provide: LookupService,
          useValue: {
            getCompanies: () => of([{ id: 7, name: 'Acme', description: null, website: null, cityIds: [], logo: null }]),
            getCodeList: () => of([]),
          },
        },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(AdminPage);
    fixture.detectChanges();
    return { fixture, page: fixture.componentInstance, admin, element: fixture.nativeElement as HTMLElement };
  }

  it('never offers the admin to deactivate their own account', () => {
    const { element } = render();
    const rows = Array.from(element.querySelectorAll('tbody tr'));

    expect(rows[1].querySelectorAll('td')[1].textContent?.trim()).toBe('maria');
    expect(rows[0].textContent).toContain('This is you');
    expect(rows[0].querySelector('button')).toBeNull();
    expect(rows[1].querySelector('button[title="Deactivate"]')?.getAttribute('aria-label')).toBe('Deactivate: Maria P');
  });

  it('deactivates an account and shows it at once', () => {
    const { element, admin, fixture } = render();

    element.querySelectorAll('tbody tr')[1].querySelector<HTMLButtonElement>('button[title="Deactivate"]')!.click();
    fixture.detectChanges();

    expect(admin.setActive).toHaveBeenCalledWith('u-2', false);
    expect(element.querySelectorAll('tbody tr')[1].textContent).toContain('Deactivated');
    expect(element.querySelector('.alert-success')?.textContent).toContain('Maria P can no longer log in');
  });

  it('offers to delete an account only after it is deactivated, and asks first', () => {
    const { element, admin, fixture } = render();
    const row = () => element.querySelectorAll('tbody tr')[1];
    const deleteButton = () => row().querySelector<HTMLButtonElement>('button[aria-label="Delete account: Maria P"]');

    expect(deleteButton()).toBeNull();
    row().querySelector<HTMLButtonElement>('button[title="Deactivate"]')!.click();
    fixture.detectChanges();
    expect(deleteButton()?.title).toContain('Delete permanently');

    deleteButton()!.click();
    fixture.detectChanges();
    expect(admin.deleteUser).not.toHaveBeenCalled();
    expect(row().querySelector('button[title="Yes, delete permanently"]')?.getAttribute('aria-label')).toBe('Yes, delete permanently: Maria P');
    row().querySelector<HTMLButtonElement>('button[title="Cancel"]')!.click();
    fixture.detectChanges();
    expect(deleteButton()).not.toBeNull();

    deleteButton()!.click();
    fixture.detectChanges();
    row().querySelector<HTMLButtonElement>('button[title="Yes, delete permanently"]')!.click();
    fixture.detectChanges();

    expect(admin.deleteUser).toHaveBeenCalledWith('u-2');
    expect(element.querySelectorAll('tbody tr')).toHaveLength(1);
    expect(element.querySelector('.alert-success')?.textContent).toContain('The account of Maria P was deleted');
  });

  it('gives the admin right and offers to take it back, never to an admin without a type', () => {
    const { element, admin, fixture } = render();
    const rows = () => element.querySelectorAll('tbody tr');

    rows()[1].querySelector<HTMLButtonElement>('button[title="Make administrator"]')!.click();
    fixture.detectChanges();

    expect(admin.setAdmin).toHaveBeenCalledWith('u-2', true);
    expect(rows()[1].textContent).toContain('Administrator');
    expect(rows()[1].querySelector('button[title="Remove the administrator right"]')).not.toBeNull();
    expect(element.querySelector('.alert-success')?.textContent).toContain('Maria P is now an administrator');
  });

  it('searches the accounts as the admin types', async () => {
    vi.useFakeTimers();
    try {
      const { page, admin } = render();
      page.search.setValue('  maria ');
      vi.advanceTimersByTime(300);

      expect(admin.getUsers).toHaveBeenLastCalledWith(null, 0, 'maria');
    } finally {
      vi.useRealTimers();
    }
  });

  it('creates a recruiter only with a valid form', () => {
    const { page, admin } = render();

    page.createRecruiter();
    expect(admin.createRecruiter).not.toHaveBeenCalled();

    page.recruiterForm.setValue({
      firstname: 'Anna',
      lastname: 'R',
      username: 'anna@acme',
      email: 'anna@acme.example',
      password: 'weak',
      companyId: 7,
    });
    page.createRecruiter();
    expect(admin.createRecruiter).not.toHaveBeenCalled();

    page.recruiterForm.controls.password.setValue('Str0ng!pass');
    page.createRecruiter();
    expect(admin.createRecruiter).not.toHaveBeenCalled(); // «@» δεν επιτρέπεται σε username

    page.recruiterForm.controls.username.setValue('anna.r');
    page.createRecruiter();
    expect(admin.createRecruiter).toHaveBeenCalledWith(
      expect.objectContaining({ username: 'anna.r', email: 'anna@acme.example', companyId: 7 }),
    );
    expect(page.notice()?.key).toBe('admin.recruiterCreated');
  });

  it('edits the value lists in their own tab, instead of a new-category form', () => {
    const { fixture, element, admin } = render();
    const tab = (name: string) => [...element.querySelectorAll<HTMLButtonElement>('.nav-link')].find((b) => b.textContent?.trim() === name)!;

    tab('Companies').click();
    fixture.detectChanges();
    expect(element.querySelector('#cat-name')).toBeNull();
    expect(element.querySelector('a[href="/companies/7"]')?.textContent).toContain('Acme');
    expect(element.querySelector('#c-vat')).not.toBeNull();

    tab('Lists').click();
    fixture.detectChanges();
    expect(element.querySelector('app-code-lists')).not.toBeNull();
    expect(admin.getCodeLists).toHaveBeenCalled();
  });
});
