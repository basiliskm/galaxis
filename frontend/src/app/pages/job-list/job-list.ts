import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, ParamMap, Params, Router, RouterLink, convertToParamMap } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { apiErrorMessage } from '../../core/http/api-error';
import { LocalNamePipe, TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { NetSalary } from '../../components/net-salary/net-salary';
import { TechnologyBadges } from '../../components/technology-badges/technology-badges';
import { imageUrl } from '../../shared/images';
import { Category } from '../../shared/interfaces/category';
import { CodeListValue } from '../../shared/interfaces/code-list';
import { Company } from '../../shared/interfaces/company';
import {
  EMPLOYMENT_TYPES,
  EXPERIENCE_LEVELS,
  EmploymentType,
  ExperienceLevel,
  JOB_SORTS,
  Job,
  JobFilters,
  JobSort,
  WORK_MODES,
  WorkMode,
} from '../../shared/interfaces/job';
import { Page } from '../../shared/interfaces/page';
import { SalaryNet } from '../../shared/interfaces/salary';
import { matchingIds } from '../../shared/interfaces/technology';
import { JobService } from '../../shared/services/job.service';
import { LookupService } from '../../shared/services/lookup.service';
import { SalaryService } from '../../shared/services/salary.service';
import { todayInGreece } from '../../shared/today';
import { Loader } from '../../components/loader/loader';

// Η αναζήτηση όπως τη γράφει το URL: ό,τι φαίνεται στην οθόνη βγαίνει από εδώ, άρα ένας σύνδεσμος
// (ή το «πίσω» του browser) ξαναφέρνει ακριβώς την ίδια λίστα.
export interface JobQuery {
  q: string;
  cityId: number | null;
  categoryId: number[];
  technologyId: number[];
  companyId: number[];
  sectorId: number[];
  workMode: WorkMode[];
  employmentType: EmploymentType[];
  experienceLevel: ExperienceLevel[];
  withSalary: boolean;
  mine: boolean;
  sort: JobSort;
  page: number;
}

type ListKey = 'categoryId' | 'technologyId' | 'companyId' | 'sectorId' | 'workMode' | 'employmentType' | 'experienceLevel';

export interface Option<T> {
  value: T;
  label: string;
}

export interface Chip {
  key: ListKey | 'q' | 'cityId' | 'withSalary' | 'mine';
  value?: string | number;
  label: string;
}

const REMOTE = 'remote';
// Πόσες επιλογές δείχνει μια ομάδα πριν από το «Περισσότερα».
export const SHOWN = 6;
export const PAGE_SIZE = 20;
const DAY = 24 * 60 * 60 * 1000;

function ids(params: ParamMap, name: string): number[] {
  return params
    .getAll(name)
    .map(Number)
    .filter((id) => Number.isInteger(id) && id > 0);
}

function codes<T extends string>(params: ParamMap, name: string, allowed: readonly T[]): T[] {
  return params.getAll(name).filter((value): value is T => (allowed as readonly string[]).includes(value));
}

export function readQuery(params: ParamMap): JobQuery {
  const city = Number(params.get('cityId'));
  const sort = params.get('sort') ?? '';
  return {
    q: params.get('q') ?? '',
    cityId: Number.isInteger(city) && city > 0 ? city : null,
    categoryId: ids(params, 'categoryId'),
    technologyId: ids(params, 'technologyId'),
    companyId: ids(params, 'companyId'),
    sectorId: ids(params, 'sectorId'),
    workMode: codes(params, 'workMode', WORK_MODES),
    employmentType: codes(params, 'employmentType', EMPLOYMENT_TYPES),
    experienceLevel: codes(params, 'experienceLevel', EXPERIENCE_LEVELS),
    withSalary: params.get('withSalary') === 'true',
    mine: params.get('mine') === 'true',
    sort: sort in JOB_SORTS ? (sort as JobSort) : 'newest',
    page: Math.max(0, Number(params.get('page')) || 0),
  };
}

const NO_QUERY = readQuery(convertToParamMap({}));

// Οι ημέρες ως την προθεσμία, με την ημερομηνία της Ελλάδας: 0 = σήμερα είναι η τελευταία.
export function daysLeft(deadline: string, today = todayInGreece()): number {
  return Math.round((Date.parse(deadline) - Date.parse(today)) / DAY);
}

@Component({
  selector: 'app-job-list',
  imports: [NgTemplateOutlet, ReactiveFormsModule, RouterLink, TranslatePipe, LocalNamePipe, TechnologyBadges, NetSalary, Loader],
  templateUrl: './job-list.html',
  styleUrl: './job-list.css',
})
export class JobList {
  private readonly jobService = inject(JobService);
  private readonly lookupService = inject(LookupService);
  private readonly salaryService = inject(SalaryService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  protected readonly auth = inject(AuthService);
  protected readonly i18n = inject(I18nService);

  protected readonly remote = REMOTE;
  protected readonly sorts = Object.keys(JOB_SORTS) as JobSort[];
  protected readonly logo = imageUrl;

  // Η μπάρα αναζήτησης εφαρμόζεται με το κουμπί· τα φίλτρα της πλαϊνής στήλης αμέσως.
  readonly searchForm = inject(FormBuilder).nonNullable.group({ q: '', where: '' });

  readonly query = signal<JobQuery>(NO_QUERY);
  readonly categories = signal<Category[]>([]);
  readonly cities = signal<CodeListValue[]>([]);
  readonly sectors = signal<CodeListValue[]>([]);
  readonly companies = signal<Company[]>([]);
  private readonly technologies = signal<CodeListValue[]>([]);
  private readonly technologyGroupValues = signal<CodeListValue[]>([]);
  readonly expanded = signal<ReadonlySet<string>>(new Set());
  // Στο κινητό τα φίλτρα κρύβονται πίσω από ένα κουμπί.
  readonly filtersOpen = signal(false);

  readonly results = signal<Page<Job> | null>(null);
  readonly nets = signal<SalaryNet[]>([]);
  readonly loading = signal(true);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  readonly technologyGroups = computed(() =>
    this.technologyGroupValues()
      .map((group) => ({
        id: group.id,
        name: this.i18n.name(group),
        items: this.technologies().filter((value) => value.groupId === group.id),
      }))
      .filter((group) => group.items.length > 0),
  );
  readonly myTechnologyIds = computed(() => (this.auth.user()?.technologies ?? []).map((skill) => skill.technology.id));

  readonly categoryOptions = computed<Option<number>[]>(() =>
    this.categories().map((category) => ({ value: category.id, label: this.i18n.pick(category.name, category.nameEl) })),
  );
  readonly sectorOptions = computed<Option<number>[]>(() =>
    this.sectors().map((sector) => ({ value: sector.id, label: this.i18n.name(sector) })),
  );
  readonly companyOptions = computed<Option<number>[]>(() =>
    this.companies()
      .map((company) => ({ value: company.id, label: company.name }))
      .sort((a, b) => a.label.localeCompare(b.label, this.i18n.locale())),
  );
  readonly workModeOptions = computed<Option<WorkMode>[]>(() =>
    WORK_MODES.map((mode) => ({ value: mode, label: this.i18n.t('workMode.' + mode) })),
  );
  readonly employmentOptions = computed<Option<EmploymentType>[]>(() =>
    EMPLOYMENT_TYPES.map((type) => ({ value: type, label: this.i18n.t('employment.' + type) })),
  );
  readonly experienceOptions = computed<Option<ExperienceLevel>[]>(() =>
    EXPERIENCE_LEVELS.map((level) => ({ value: level, label: this.i18n.t('experience.' + level) })),
  );

  readonly chips = computed<Chip[]>(() => {
    const query = this.query();
    const list = <T extends string | number>(key: ListKey, values: T[], options: Option<T>[]): Chip[] =>
      values.map((value) => ({
        key,
        value,
        label: options.find((option) => option.value === value)?.label ?? String(value),
      }));
    const city = this.cities().find((value) => value.id === query.cityId);
    return [
      ...(query.q ? [{ key: 'q' as const, label: `«${query.q}»` }] : []),
      ...(query.cityId ? [{ key: 'cityId' as const, label: city ? this.i18n.name(city) : `#${query.cityId}` }] : []),
      ...list('categoryId', query.categoryId, this.categoryOptions()),
      ...(query.withSalary ? [{ key: 'withSalary' as const, label: this.i18n.t('jobs.filter.withSalary') }] : []),
      ...list('workMode', query.workMode, this.workModeOptions()),
      ...list('employmentType', query.employmentType, this.employmentOptions()),
      ...list('experienceLevel', query.experienceLevel, this.experienceOptions()),
      ...list('sectorId', query.sectorId, this.sectorOptions()),
      ...list('companyId', query.companyId, this.companyOptions()),
      ...query.technologyId.map((id) => ({ key: 'technologyId' as const, value: id, label: this.technologyName(id) })),
      ...(query.mine ? [{ key: 'mine' as const, label: this.i18n.t(this.mineLabel()) }] : []),
    ];
  });

  readonly heading = computed(() => {
    const count = this.i18n.t('jobs.found', { count: this.results()?.totalElements ?? 0 });
    const q = this.query().q;
    return q ? `${count} - ${q}` : count;
  });

  constructor() {
    const quietly = { error: () => undefined };
    this.lookupService.getCategories().subscribe({ next: (values) => this.categories.set(values), ...quietly });
    this.lookupService.getCodeList('CITY').subscribe({ next: (values) => this.cities.set(values), ...quietly });
    this.lookupService.getCodeList('SECTOR').subscribe({ next: (values) => this.sectors.set(values), ...quietly });
    this.lookupService.getCodeList('TECHNOLOGY').subscribe({ next: (values) => this.technologies.set(values), ...quietly });
    this.lookupService
      .getCodeList('TECH_GROUP')
      .subscribe({ next: (values) => this.technologyGroupValues.set(values), ...quietly });
    this.lookupService.getCompanies().subscribe({ next: (values) => this.companies.set(values), ...quietly });
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((params) => {
      const query = readQuery(params);
      this.query.set(query);
      this.searchForm.setValue({ q: query.q, where: this.whereOf(query) });
      this.load(query);
    });
  }

  mineLabel(): string {
    return this.auth.hasRole('RECRUITER') ? 'jobs.mineRecruiter' : 'jobs.mineCandidate';
  }

  // μπάρα αναζήτησης

  search(): void {
    const { q, where } = this.searchForm.getRawValue();
    const query = this.query();
    const remoteOnly = where === REMOTE;
    let workMode = query.workMode;
    if (remoteOnly) {
      workMode = ['REMOTE'];
    } else if (this.whereOf(query) === REMOTE) {
      workMode = [];
    }
    this.go({ ...query, q: q.trim(), cityId: where && !remoteOnly ? Number(where) : null, workMode, page: 0 });
  }

  // Η «Τηλεργασία» της μπάρας είναι το φίλτρο «Εξ αποστάσεως» μόνο του, όπως στην αρχική.
  private whereOf(query: JobQuery): string {
    if (query.cityId) {
      return String(query.cityId);
    }
    return query.workMode.length === 1 && query.workMode[0] === 'REMOTE' ? REMOTE : '';
  }

  // πλαϊνή στήλη

  isPicked(key: ListKey, value: string | number): boolean {
    return (this.query()[key] as (string | number)[]).includes(value);
  }

  toggle(key: ListKey, value: string | number): void {
    const query = this.query();
    const values = query[key] as (string | number)[];
    const next = values.includes(value) ? values.filter((other) => other !== value) : [...values, value];
    this.go({ ...query, [key]: next, page: 0 });
  }

  setFlag(key: 'withSalary' | 'mine', on: boolean): void {
    this.go({ ...this.query(), [key]: on, page: 0 });
  }

  // Μια ομάδα δείχνει τις πρώτες SHOWN επιλογές, και όσες έχουν τσεκαριστεί ακόμα κι αν είναι πιο κάτω.
  visible<T extends string | number>(key: ListKey, options: Option<T>[]): Option<T>[] {
    if (this.expanded().has(key) || options.length <= SHOWN + 1) {
      return options;
    }
    return options.filter((option, index) => index < SHOWN || this.isPicked(key, option.value));
  }

  hidden(key: ListKey, options: Option<string | number>[]): number {
    return options.length - this.visible(key, options).length;
  }

  isExpanded(key: ListKey): boolean {
    return this.expanded().has(key);
  }

  toggleGroup(key: ListKey): void {
    this.expanded.update((groups) => {
      const next = new Set(groups);
      if (!next.delete(key)) {
        next.add(key);
      }
      return next;
    });
  }

  technologyName(id: number): string {
    const value = this.technologies().find((other) => other.id === id);
    return value ? this.i18n.name(value) : `#${id}`;
  }

  addTechnology(event: Event): void {
    const select = event.target as HTMLSelectElement;
    const id = Number(select.value);
    select.value = '';
    if (id && !this.isPicked('technologyId', id)) {
      this.toggle('technologyId', id);
    }
  }

  // Ο υποψήφιος γεμίζει το φίλτρο με όσες έχει δηλώσει στον λογαριασμό του.
  useMyTechnologies(): void {
    this.go({ ...this.query(), technologyId: this.myTechnologyIds(), page: 0 });
  }

  // κεφαλίδα αποτελεσμάτων

  remove(chip: Chip): void {
    const query = this.query();
    switch (chip.key) {
      case 'q':
        this.go({ ...query, q: '', page: 0 });
        return;
      case 'cityId':
        this.go({ ...query, cityId: null, page: 0 });
        return;
      case 'withSalary':
      case 'mine':
        this.setFlag(chip.key, false);
        return;
      default:
        this.toggle(chip.key, chip.value!);
    }
  }

  clearAll(): void {
    this.go({ ...NO_QUERY, sort: this.query().sort });
  }

  sortBy(event: Event): void {
    this.go({ ...this.query(), sort: (event.target as HTMLSelectElement).value as JobSort, page: 0 });
  }

  goTo(page: number): void {
    this.go({ ...this.query(), page });
  }

  // γραμμή αγγελίας

  matches(job: Job): number[] | null {
    const me = this.auth.user();
    return me?.type === 'CANDIDATE' ? matchingIds(job.technologies, me.technologies ?? []) : null;
  }

  daysLeft(job: Job): number | null {
    return job.acceptingApplications && job.applicationDeadline ? daysLeft(job.applicationDeadline) : null;
  }

  // «πριν από 3 ημέρες», «χθες», «σήμερα»: σε ημέρες ως την εβδομάδα, μετά σε εβδομάδες και μήνες.
  ago(createdAt: string): string {
    const days = Math.max(0, Math.floor((Date.now() - Date.parse(createdAt)) / DAY));
    const format = new Intl.RelativeTimeFormat(this.i18n.locale(), { numeric: 'auto' });
    if (days < 7) {
      return format.format(-days, 'day');
    }
    return days < 30 ? format.format(-Math.floor(days / 7), 'week') : format.format(-Math.floor(days / 30), 'month');
  }

  initials(name: string): string {
    return name
      .split(/\s+/)
      .filter(Boolean)
      .slice(0, 2)
      .map((word) => word[0].toUpperCase())
      .join('');
  }

  private go(query: JobQuery): void {
    const list = <T>(values: T[]) => (values.length ? values : null);
    const queryParams: Params = {
      q: query.q || null,
      cityId: query.cityId,
      categoryId: list(query.categoryId),
      technologyId: list(query.technologyId),
      companyId: list(query.companyId),
      sectorId: list(query.sectorId),
      workMode: list(query.workMode),
      employmentType: list(query.employmentType),
      experienceLevel: list(query.experienceLevel),
      withSalary: query.withSalary || null,
      mine: query.mine || null,
      sort: query.sort === 'newest' ? null : query.sort,
      page: query.page || null,
    };
    void this.router.navigate([], { relativeTo: this.route, queryParams });
  }

  private load(query: JobQuery): void {
    const list = <T>(values: T[]) => (values.length ? values : undefined);
    const filters: JobFilters = {
      q: query.q || undefined,
      cityId: query.cityId ?? undefined,
      categoryId: list(query.categoryId),
      technologyId: list(query.technologyId),
      companyId: list(query.companyId),
      sectorId: list(query.sectorId),
      workMode: list(query.workMode),
      employmentType: list(query.employmentType),
      experienceLevel: list(query.experienceLevel),
      withSalary: query.withSalary || undefined,
      mine: query.mine || undefined,
    };
    this.loading.set(true);
    this.error.set(null);
    this.jobService.getJobs(filters, query.page, PAGE_SIZE, JOB_SORTS[query.sort]).subscribe({
      next: (page) => {
        this.results.set(page);
        this.loading.set(false);
        this.salaryService
          .estimateNet(page.content.flatMap((job) => [job.salaryMin, job.salaryMax]))
          .subscribe({ next: (nets) => this.nets.set(nets), error: () => this.nets.set([]) });
      },
      error: (error: unknown) => {
        this.error.set(error);
        this.loading.set(false);
      },
    });
  }
}
