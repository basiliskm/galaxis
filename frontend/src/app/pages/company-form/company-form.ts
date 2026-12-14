import { Component, computed, inject, input, signal } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Observable, forkJoin, switchMap } from 'rxjs';

import { CategoryChoice, CategoryOption } from '../../components/category-choice/category-choice';
import { ImageUpload } from '../../components/image-upload/image-upload';
import { TechnologyPick, MAX_COMPANY_TECHNOLOGIES } from '../../shared/interfaces/technology';
import { TechnologyPicker } from '../../components/technology-picker/technology-picker';
import { AuthService } from '../../core/auth/auth.service';
import { apiErrorBody, apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { CodeListValue } from '../../shared/interfaces/code-list';
import { CompanyProfile } from '../../shared/interfaces/company';
import { CompanyService } from '../../shared/services/company.service';
import { LookupService } from '../../shared/services/lookup.service';
import { VAT_PATTERN, validVat } from '../../shared/vat';
import { Loader } from '../../components/loader/loader';
import { Busy } from '../../shared/busy';

const MAX_SECTORS = 5;
const PHONE_PATTERN = /^[0-9+ ()-]*$/;

type Field = 'name' | 'vatNumber' | 'website' | 'email' | 'phone' | 'cityId' | 'sizeId';

@Component({
  selector: 'app-company-form',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, CategoryChoice, TechnologyPicker, ImageUpload, Loader, Busy],
  templateUrl: './company-form.html',
})
export class CompanyFormPage {
  private readonly companyService = inject(CompanyService);
  private readonly lookupService = inject(LookupService);
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  protected readonly i18n = inject(I18nService);

  readonly id = input.required<string>();

  protected readonly maxSectors = MAX_SECTORS;
  protected readonly maxTechnologies = MAX_COMPANY_TECHNOLOGIES;
  readonly company = signal<CompanyProfile | null>(null);
  readonly cities = signal<CodeListValue[]>([]);
  readonly sizes = signal<CodeListValue[]>([]);
  private readonly sectorValues = signal<CodeListValue[]>([]);
  private readonly technologyValues = signal<CodeListValue[]>([]);
  readonly technologyGroups = signal<CodeListValue[]>([]);
  readonly technologyList = computed(() => this.withAll(this.technologyValues(), this.company()?.technologies));
  readonly loading = signal(true);
  readonly saving = signal(false);
  readonly logoBusy = signal(false);
  private readonly logoError = signal<unknown>(null);
  readonly logoErrorMessage = computed(() => (this.logoError() ? apiErrorMessage(this.logoError(), this.i18n) : null));
  readonly initial = computed(() => (this.company()?.name ?? '').trim().charAt(0).toLocaleUpperCase());
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  // Ένα ΑΦΜ που υπάρχει το αλλάζει μόνο ο admin.
  readonly vatLocked = computed(() => !!this.company()?.vatNumber && !this.auth.hasRole('ADMIN'));

  readonly form = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(150)]],
    vatNumber: ['', [Validators.pattern(VAT_PATTERN), validVat]],
    description: ['', Validators.maxLength(5000)],
    mission: ['', Validators.maxLength(5000)],
    website: ['', [Validators.maxLength(255), Validators.pattern(/^https?:\/\/\S+$/)]],
    email: ['', [Validators.email, Validators.maxLength(150)]],
    phone: ['', [Validators.maxLength(30), Validators.pattern(PHONE_PATTERN)]],
    address: ['', Validators.maxLength(255)],
    cityId: [null as number | null],
    sizeId: [null as number | null],
    sectorIds: [[] as number[]],
    officeCityIds: [[] as number[]],
    technologies: [[] as TechnologyPick[]],
  });

  readonly sectorOptions = computed<CategoryOption[]>(() => this.options(this.sectorValues(), this.company()?.sectors));
  readonly officeOptions = computed<CategoryOption[]>(() => this.options(this.cities(), this.company()?.offices));
  readonly cityOptions = computed(() => this.withCurrent(this.cities(), this.company()?.city));
  readonly sizeOptions = computed(() => this.withCurrent(this.sizes(), this.company()?.size));

  constructor() {
    toObservable(this.id)
      .pipe(
        switchMap((id) =>
          forkJoin({
            company: this.companyService.getProfile(Number(id)),
            cities: this.lookupService.getCodeList('CITY'),
            sizes: this.lookupService.getCodeList('COMPANY_SIZE'),
            sectors: this.lookupService.getCodeList('SECTOR'),
            technologies: this.lookupService.getCodeList('TECHNOLOGY'),
            groups: this.lookupService.getCodeList('TECH_GROUP'),
          }),
        ),
      )
      .subscribe({
        next: ({ company, cities, sizes, sectors, technologies, groups }) => {
          // Όποιος δεν την επεξεργάζεται βλέπει τη σελίδα της, όχι τη φόρμα.
          if (!company.editable) {
            void this.router.navigate(['/companies', company.id], { replaceUrl: true });
            return;
          }
          this.cities.set(cities);
          this.sizes.set(sizes);
          this.sectorValues.set(sectors);
          this.technologyValues.set(technologies);
          this.technologyGroups.set(groups);
          this.fill(company);
          this.loading.set(false);
        },
        error: (error: unknown) => {
          this.error.set(error);
          this.loading.set(false);
        },
      });
  }

  name(value: CodeListValue): string {
    return this.i18n.name(value);
  }

  invalid(field: Field): boolean {
    const control = this.form.controls[field];
    return control.touched && control.invalid;
  }

  uploadLogo(file: File): void {
    this.changeLogo((id) => this.companyService.uploadLogo(id, file));
  }

  removeLogo(): void {
    this.changeLogo((id) => this.companyService.removeLogo(id));
  }

  private changeLogo(call: (id: number) => Observable<CompanyProfile>): void {
    const company = this.company();
    if (!company) {
      return;
    }
    this.logoBusy.set(true);
    this.logoError.set(null);
    call(company.id).subscribe({
      next: (saved) => {
        this.logoBusy.set(false);
        this.company.update((current) => (current ? { ...current, logo: saved.logo } : current));
      },
      error: (error: unknown) => {
        this.logoBusy.set(false);
        this.logoError.set(error);
      },
    });
  }

  save(): void {
    const company = this.company();
    if (!company || this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    const text = (input: string) => input.trim() || null;
    this.saving.set(true);
    this.error.set(null);
    this.companyService
      .update(company.id, {
        name: value.name.trim(),
        vatNumber: text(value.vatNumber),
        description: text(value.description),
        mission: text(value.mission),
        website: text(value.website),
        email: text(value.email),
        phone: text(value.phone),
        address: text(value.address),
        cityId: value.cityId,
        sizeId: value.sizeId,
        sectorIds: value.sectorIds,
        officeCityIds: value.officeCityIds,
        technologyIds: value.technologies.map((pick) => pick.technologyId),
      })
      .subscribe({
        next: (saved) => {
          this.saving.set(false);
          void this.router.navigate(['/companies', saved.id]);
        },
        error: (error: unknown) => {
          this.saving.set(false);
          this.error.set(error);
          for (const field of Object.keys(apiErrorBody(error)?.errors ?? {})) {
            this.form.get(field)?.setErrors({ server: true });
          }
        },
      });
  }

  private fill(company: CompanyProfile): void {
    this.company.set(company);
    this.form.setValue({
      name: company.name,
      vatNumber: company.vatNumber ?? '',
      description: company.description ?? '',
      mission: company.mission ?? '',
      website: company.website ?? '',
      email: company.email ?? '',
      phone: company.phone ?? '',
      address: company.address ?? '',
      cityId: company.city?.id ?? null,
      sizeId: company.size?.id ?? null,
      sectorIds: company.sectors.map((sector) => sector.id),
      officeCityIds: company.offices.map((office) => office.id),
      technologies: company.technologies.map((value) => ({ technologyId: value.id, level: null })),
    });
    if (this.vatLocked()) {
      this.form.controls.vatNumber.disable();
    }
  }

  // Μια τιμή που έγινε ανενεργή μένει διαθέσιμη, αν την έχει ήδη η εταιρεία.
  private withCurrent(active: CodeListValue[], current: CodeListValue | null | undefined): CodeListValue[] {
    return current && !active.some((value) => value.id === current.id) ? [...active, current] : active;
  }

  private options(active: CodeListValue[], current: CodeListValue[] | undefined): CategoryOption[] {
    return this.withAll(active, current).map((value) => ({ id: value.id, label: this.i18n.name(value), icon: value.icon }));
  }

  private withAll(active: CodeListValue[], current: CodeListValue[] | undefined): CodeListValue[] {
    return [...active, ...(current ?? []).filter((value) => !active.some((other) => other.id === value.id))];
  }
}
