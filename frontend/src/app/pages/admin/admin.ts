import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Observable, debounceTime, distinctUntilChanged } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { apiErrorBody, apiErrorMessage } from '../../core/http/api-error';
import { LocalNamePipe, TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/messages.en';
import { CodeListValue } from '../../shared/interfaces/code-list';
import { Company } from '../../shared/interfaces/company';
import { Page } from '../../shared/interfaces/page';
import { Role, User } from '../../shared/interfaces/user';
import { AdminService } from '../../shared/services/admin.service';
import { LookupService } from '../../shared/services/lookup.service';
import { PASSWORD_PATTERN } from '../../shared/password';
import { USERNAME_PATTERN } from '../../shared/username';
import { VAT_PATTERN, validVat } from '../../shared/vat';
import { CodeLists } from './code-lists/code-lists';
import { SalaryRates } from './salary-rates/salary-rates';
import { Loader } from '../../components/loader/loader';
import { Busy } from '../../shared/busy';

export type AdminTab = 'users' | 'recruiter' | 'companies' | 'lists' | 'salary';

const ROLES: Role[] = ['CANDIDATE', 'RECRUITER', 'ADMIN'];

@Component({
  selector: 'app-admin',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, LocalNamePipe, CodeLists, SalaryRates, Loader, Busy],
  templateUrl: './admin.html',
  styleUrl: './admin.css',
})
export class AdminPage {
  private readonly adminService = inject(AdminService);
  private readonly lookupService = inject(LookupService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly roles = ROLES;
  readonly tab = signal<AdminTab>('users');
  readonly notice = signal<{ key: MessageKey; params?: Record<string, string> } | null>(null);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));
  readonly working = signal(false);
  readonly confirmingDelete = signal<string | null>(null);

  // λογαριασμοί
  readonly role = signal<Role | null>(null);
  readonly users = signal<Page<User> | null>(null);
  readonly search = inject(FormBuilder).nonNullable.control('');

  // νέος recruiter
  readonly companies = signal<Company[]>([]);
  readonly recruiterForm = this.fb.group({
    firstname: ['', [Validators.required, Validators.maxLength(100)]],
    lastname: ['', [Validators.required, Validators.maxLength(100)]],
    username: ['', [Validators.required, Validators.pattern(USERNAME_PATTERN)]],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(150)]],
    password: ['', [Validators.required, Validators.pattern(PASSWORD_PATTERN)]],
    companyId: [null as number | null, Validators.required],
  });

  // εταιρείες
  readonly cities = signal<CodeListValue[]>([]);
  readonly companyForm = this.fb.group({
    name: ['', [Validators.required, Validators.maxLength(150)]],
    vatNumber: ['', [Validators.required, Validators.pattern(VAT_PATTERN), validVat]],
    cityId: [null as number | null],
    website: ['', [Validators.maxLength(255), Validators.pattern(/^https?:\/\/\S+$/)]],
    description: ['', Validators.maxLength(5000)],
  });

  constructor() {
    this.loadUsers(0);
    this.search.valueChanges
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed())
      .subscribe(() => this.loadUsers(0));
    this.loadLookups();
  }

  show(tab: AdminTab): void {
    this.tab.set(tab);
    this.notice.set(null);
    this.error.set(null);
  }

  // λογαριασμοί

  filter(role: Role | null): void {
    this.role.set(role);
    this.loadUsers(0);
  }

  loadUsers(page: number): void {
    this.adminService.getUsers(this.role(), page, this.search.value.trim()).subscribe({
      next: (users) => this.users.set(users),
      error: (error: unknown) => this.error.set(error),
    });
  }

  isMe(user: User): boolean {
    return this.auth.user()?.uuid === user.uuid;
  }

  setAdmin(user: User, admin: boolean): void {
    this.run(this.adminService.setAdmin(user.uuid, admin), (updated) => {
      this.replace(updated);
      this.notice.set({
        key: admin ? 'admin.adminGranted' : 'admin.adminRevoked',
        params: { name: `${updated.firstname} ${updated.lastname}` },
      });
    });
  }

  private replace(updated: User): void {
    this.users.update((page) =>
      page ? { ...page, content: page.content.map((u) => (u.uuid === updated.uuid ? updated : u)) } : page,
    );
  }

  deleteUser(user: User): void {
    this.run(this.adminService.deleteUser(user.uuid), () => {
      this.confirmingDelete.set(null);
      this.users.update((page) =>
        page
          ? { ...page, content: page.content.filter((u) => u.uuid !== user.uuid), totalElements: page.totalElements - 1 }
          : page,
      );
      this.notice.set({ key: 'admin.deleted', params: { name: `${user.firstname} ${user.lastname}` } });
    });
  }

  setActive(user: User, active: boolean): void {
    this.run(this.adminService.setActive(user.uuid, active), (updated) => {
      this.replace(updated);
      this.notice.set({
        key: active ? 'admin.activated' : 'admin.deactivated',
        params: { name: `${updated.firstname} ${updated.lastname}` },
      });
    });
  }

  // νέος recruiter

  createRecruiter(): void {
    if (this.recruiterForm.invalid) {
      this.recruiterForm.markAllAsTouched();
      return;
    }
    const value = this.recruiterForm.getRawValue();
    this.run(
      this.adminService.createRecruiter({ ...value, companyId: value.companyId! }),
      (user) => {
        this.recruiterForm.reset();
        this.notice.set({ key: 'admin.recruiterCreated', params: { email: user.email } });
        this.loadUsers(this.users()?.page ?? 0);
      },
      this.recruiterForm,
    );
  }

  // εταιρείες

  createCompany(): void {
    if (this.companyForm.invalid) {
      this.companyForm.markAllAsTouched();
      return;
    }
    const { name, vatNumber, cityId, website, description } = this.companyForm.getRawValue();
    this.run(
      this.adminService.createCompany({
        name: name.trim(),
        vatNumber: vatNumber.trim(),
        cityId,
        website: website.trim() || null,
        description: description.trim() || null,
      }),
      (company) => {
        this.companyForm.reset();
        this.notice.set({ key: 'admin.companyCreated', params: { name: company.name } });
        this.loadLookups();
      },
      this.companyForm,
    );
  }

  // βοηθητικά

  private loadLookups(): void {
    this.lookupService.getCompanies().subscribe((companies) => this.companies.set(companies));
    this.lookupService.getCodeList('CITY').subscribe((cities) => this.cities.set(cities));
  }

  private run<T>(
    request: Observable<T>,
    done: (result: T) => void,
    form?: { get(name: string): AbstractControl | null },
  ): void {
    this.working.set(true);
    this.notice.set(null);
    this.error.set(null);
    request.subscribe({
      next: (result) => {
        this.working.set(false);
        done(result);
      },
      error: (error: unknown) => {
        this.working.set(false);
        this.error.set(error);
        for (const name of Object.keys(apiErrorBody(error)?.errors ?? {})) {
          const control = form?.get(name);
          control?.setErrors({ server: true });
          control?.markAsTouched();
        }
      },
    });
  }
}
