import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { AbstractControl, FormBuilder, FormControl, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { DateInput } from '../../components/date-input/date-input';
import { TechnologyPicker } from '../../components/technology-picker/technology-picker';
import { apiErrorBody, apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe, LocalNamePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { Category } from '../../shared/interfaces/category';
import { CodeListValue } from '../../shared/interfaces/code-list';
import {
  MAX_POSTING_TECHNOLOGIES,
  TechnologyPick,
  atMostTechnologies,
  toPicks,
} from '../../shared/interfaces/technology';
import {
  EMPLOYMENT_TYPES,
  EXPERIENCE_LEVELS,
  EmploymentType,
  ExperienceLevel,
  Job,
  JobForm as JobFormValue,
  WORK_MODES,
  WorkMode,
} from '../../shared/interfaces/job';
import { ApplicationService } from '../../shared/services/application.service';
import { JobService } from '../../shared/services/job.service';
import { LookupService } from '../../shared/services/lookup.service';
import { todayInGreece } from '../../shared/today';
import { Loader } from '../../components/loader/loader';
import { Busy } from '../../shared/busy';

type JobField =
  | 'title'
  | 'categoryId'
  | 'description'
  | 'cityId'
  | 'workMode'
  | 'employmentType'
  | 'experienceLevel'
  | 'salaryMin'
  | 'salaryMax'
  | 'openings'
  | 'applicationDeadline';

export const JOB_LIMITS = { title: 200, description: 10_000, minOpenings: 1, maxOpenings: 100 };

export function salaryRange(group: AbstractControl): ValidationErrors | null {
  const min = group.get('salaryMin')?.value as number | null;
  const max = group.get('salaryMax')?.value as number | null;
  return min != null && max != null && min > max ? { salaryRange: true } : null;
}

// Ίδιος κανόνας με το JobPosting.applyDetails: πόλη χρειάζεται κάθε αγγελία εκτός από την εξ αποστάσεως.
export function cityUnlessRemote(group: AbstractControl): ValidationErrors | null {
  const remote = group.get('workMode')?.value === 'REMOTE';
  return !remote && group.get('cityId')?.value == null ? { cityRequired: true } : null;
}

@Component({
  selector: 'app-job-form',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, LocalNamePipe, TechnologyPicker, DateInput, Loader, Busy],
  templateUrl: './job-form.html',
})
export class JobFormPage {
  private readonly jobService = inject(JobService);
  private readonly applicationService = inject(ApplicationService);
  private readonly lookupService = inject(LookupService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nService);

  readonly uuid = input<string>();
  readonly editing = computed(() => !!this.uuid());

  protected readonly limits = JOB_LIMITS;
  protected readonly workModes: WorkMode[] = WORK_MODES;
  protected readonly employmentTypes: EmploymentType[] = EMPLOYMENT_TYPES;
  protected readonly experienceLevels: ExperienceLevel[] = EXPERIENCE_LEVELS;
  protected readonly today = todayInGreece();

  readonly categories = signal<Category[]>([]);
  private readonly cityValues = signal<CodeListValue[]>([]);
  // Μια πόλη που ο admin απενεργοποίησε μένει διαθέσιμη στην αγγελία που την έχει ήδη.
  readonly cities = computed(() => {
    const active = this.cityValues();
    const job = this.original();
    if (!job?.cityId || active.some((city) => city.id === job.cityId)) {
      return active;
    }
    return [...active, { id: job.cityId, description: job.cityName ?? '', descriptionEl: job.cityNameEl } as CodeListValue];
  });
  protected readonly maxTechnologies = MAX_POSTING_TECHNOLOGIES;
  private readonly technologyValues = signal<CodeListValue[]>([]);
  readonly technologyGroups = signal<CodeListValue[]>([]);
  // Μια τεχνολογία που ο admin απενεργοποίησε μένει στην αγγελία που την έχει ήδη.
  readonly technologyList = computed(() => {
    const active = this.technologyValues();
    const mine = (this.original()?.technologies ?? []).map((skill) => skill.technology);
    return [...active, ...mine.filter((value) => !active.some((other) => other.id === value.id))];
  });
  readonly original = signal<Job | null>(null);
  readonly loading = signal(false);
  readonly saving = signal(false);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));
  readonly finished = computed(() => {
    const status = this.original()?.status;
    return status === 'FILLED' || status === 'CLOSED';
  });
  readonly notYours = computed(() => this.original()?.managedByYou === false);
  readonly locked = computed(() => this.finished() || this.notYours());
  readonly taken = signal(0);
  readonly minOpenings = computed(() => Math.max(JOB_LIMITS.minOpenings, this.taken()));

  readonly form = inject(FormBuilder).group(
    {
      title: ['', [Validators.required, Validators.maxLength(JOB_LIMITS.title)]],
      categoryId: [null as number | null, Validators.required],
      description: ['', [Validators.required, Validators.maxLength(JOB_LIMITS.description)]],
      cityId: [null as number | null],
      workMode: ['ON_SITE' as WorkMode, Validators.required],
      employmentType: ['FULL_TIME' as EmploymentType, Validators.required],
      experienceLevel: [null as ExperienceLevel | null, Validators.required],
      salaryMin: [null as number | null, Validators.min(0)],
      salaryMax: [null as number | null, Validators.min(0)],
      openings: [
        1,
        [Validators.required, Validators.min(JOB_LIMITS.minOpenings), Validators.max(JOB_LIMITS.maxOpenings)],
      ],
      applicationDeadline: [''],
      technologies: new FormControl<TechnologyPick[]>([], {
        nonNullable: true,
        validators: atMostTechnologies(MAX_POSTING_TECHNOLOGIES),
      }),
    },
    { validators: [salaryRange, cityUnlessRemote] },
  );

  constructor() {
    this.lookupService.getCategories().subscribe((categories) => this.categories.set(categories));
    this.lookupService.getCodeList('CITY').subscribe((values) => this.cityValues.set(values));
    this.lookupService.getCodeList('TECHNOLOGY').subscribe((values) => this.technologyValues.set(values));
    this.lookupService.getCodeList('TECH_GROUP').subscribe((values) => this.technologyGroups.set(values));
    effect(() => {
      const uuid = this.uuid();
      if (uuid) {
        untracked(() => this.load(uuid));
      }
    });
  }

  invalid(name: JobField): boolean {
    const control = this.form.controls[name];
    return control.touched && control.invalid;
  }

  save(): void {
    if (this.form.invalid || this.locked()) {
      this.form.markAllAsTouched();
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    const uuid = this.uuid();
    const request = uuid ? this.jobService.update(uuid, this.value()) : this.jobService.create(this.value());
    request.subscribe({
      next: (job) => void this.router.navigate(['/jobs', job.uuid]),
      error: (error: unknown) => {
        this.error.set(error);
        this.markServerErrors(error);
        this.saving.set(false);
      },
    });
  }

  private value(): JobFormValue {
    const raw = this.form.getRawValue();
    return {
      title: raw.title!.trim(),
      description: raw.description!.trim(),
      categoryId: raw.categoryId!,
      cityId: raw.workMode === 'REMOTE' ? (raw.cityId ?? null) : raw.cityId!,
      workMode: raw.workMode!,
      employmentType: raw.employmentType!,
      experienceLevel: raw.experienceLevel!,
      salaryMin: raw.salaryMin ?? null,
      salaryMax: raw.salaryMax ?? null,
      openings: raw.openings!,
      applicationDeadline: raw.applicationDeadline || null,
      technologies: raw.technologies ?? [],
    };
  }

  private load(uuid: string): void {
    this.loading.set(true);
    this.jobService.getJob(uuid).subscribe({
      next: (job) => {
        this.original.set(job);
        this.form.reset({
          title: job.title,
          categoryId: job.categoryId,
          description: job.description,
          cityId: job.cityId,
          workMode: job.workMode,
          employmentType: job.employmentType,
          experienceLevel: job.experienceLevel,
          salaryMin: job.salaryMin,
          salaryMax: job.salaryMax,
          openings: job.openings,
          applicationDeadline: job.applicationDeadline ?? '',
          technologies: toPicks(job.technologies),
        });
        if (this.locked()) {
          this.form.disable();
        } else {
          this.loadTaken(uuid);
        }
        this.loading.set(false);
      },
      error: (error: unknown) => {
        this.error.set(error);
        this.loading.set(false);
      },
    });
  }

  private loadTaken(uuid: string): void {
    this.applicationService.getStats(uuid).subscribe((stats) => {
      this.taken.set(stats.hired + stats.openOffers);
      const openings = this.form.controls.openings;
      openings.setValidators([
        Validators.required,
        Validators.min(this.minOpenings()),
        Validators.max(JOB_LIMITS.maxOpenings),
      ]);
      openings.updateValueAndValidity();
    });
  }

  private markServerErrors(error: unknown): void {
    for (const name of Object.keys(apiErrorBody(error)?.errors ?? {})) {
      const control = this.form.get(name);
      control?.setErrors({ server: true });
      control?.markAsTouched();
    }
  }
}
