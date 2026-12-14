import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { apiErrorMessage } from '../../core/http/api-error';
import { LocalDatePipe, TranslatePipe, LocalNamePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/messages.en';
import {
  APPLICATION_STATUSES,
  ApplicationStatus,
  ApplicationSummary,
  JobStats,
} from '../../shared/interfaces/application';
import { Job } from '../../shared/interfaces/job';
import { matchingIds } from '../../shared/interfaces/technology';
import { TechnologyBadges } from '../../components/technology-badges/technology-badges';
import { Page } from '../../shared/interfaces/page';
import { ApplicationService } from '../../shared/services/application.service';
import { JobService } from '../../shared/services/job.service';
import { SalaryService } from '../../shared/services/salary.service';
import { SalaryNet } from '../../shared/interfaces/salary';
import { NetSalary } from '../../components/net-salary/net-salary';
import { todayInGreece } from '../../shared/today';
import { cvProblem, fileSize } from '../../shared/cv';
import { Loader } from '../../components/loader/loader';
import { RocketLaunch } from '../../components/rocket-launch/rocket-launch';
import { Busy } from '../../shared/busy';

export const MAX_COVER_LETTER = 5000;

@Component({
  selector: 'app-job-detail',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, LocalNamePipe, LocalDatePipe, TechnologyBadges, NetSalary, Loader, Busy, RocketLaunch],
  templateUrl: './job-detail.html',
  styleUrl: './job-detail.css',
})
export class JobDetail {
  private readonly jobService = inject(JobService);
  private readonly applicationService = inject(ApplicationService);
  private readonly router = inject(Router);
  protected readonly auth = inject(AuthService);
  protected readonly i18n = inject(I18nService);

  readonly uuid = input.required<string>();

  readonly job = signal<Job | null>(null);
  readonly nets = signal<SalaryNet[]>([]);
  private readonly salaryService = inject(SalaryService);
  readonly loading = signal(true);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  // αίτηση (υποψήφιος)
  readonly cv = signal<File | null>(null);
  readonly cvError = signal<MessageKey | null>(null);
  // Το βιογραφικό του λογαριασμού προτείνεται· «άλλο αρχείο» μόνο για αυτή την αίτηση.
  readonly accountCv = computed(() => {
    const user = this.auth.user();
    return user?.cvFileName ? { name: user.cvFileName, size: fileSize(user.cvSizeBytes ?? 0, this.i18n.lang()) } : null;
  });
  readonly otherCv = signal(false);
  readonly usesAccountCv = computed(() => this.accountCv() !== null && !this.otherCv());
  readonly coverLetter = new FormControl('', { nonNullable: true, validators: Validators.maxLength(MAX_COVER_LETTER) });
  readonly sending = signal(false);
  // Η αίτηση στάλθηκε: παίζει ο πύραυλος και μετά πάμε στην αρχική.
  readonly launched = signal(false);
  private readonly applyError = signal<unknown>(null);
  readonly applyErrorMessage = computed(() =>
    this.applyError() ? apiErrorMessage(this.applyError(), this.i18n) : null,
  );
  protected readonly maxCoverLetter = MAX_COVER_LETTER;

  // Μόνο για τον υποψήφιο: ποιες από όσες ζητά η αγγελία ξέρει ήδη.
  readonly myMatches = computed(() => {
    const job = this.job();
    const me = this.auth.user();
    return job && me?.type === 'CANDIDATE' ? matchingIds(job.technologies ?? [], me.technologies ?? []) : null;
  });

  readonly canApply = computed(() => {
    const job = this.job();
    return this.auth.hasRole('CANDIDATE') && !!job && job.acceptingApplications && !job.myApplication;
  });

  // αιτήσεις (recruiter της εταιρείας)
  protected readonly stages = APPLICATION_STATUSES;
  readonly stats = signal<JobStats | null>(null);
  readonly applications = signal<Page<ApplicationSummary> | null>(null);
  readonly stage = signal<ApplicationStatus | null>(null);

  // διαχείριση (recruiter της εταιρείας)
  readonly confirming = signal<'close' | 'delete' | null>(null);
  readonly managing = signal(false);
  readonly managed = signal<MessageKey | null>(null);
  private readonly manageError = signal<unknown>(null);
  readonly manageErrorMessage = computed(() =>
    this.manageError() ? apiErrorMessage(this.manageError(), this.i18n) : null,
  );
  readonly deadlinePassed = computed(() => {
    const deadline = this.job()?.applicationDeadline;
    return !!deadline && deadline < todayInGreece();
  });
  readonly canClose = computed(() => {
    const job = this.job();
    return job?.status === 'OPEN' && (job.managedByYou || this.auth.hasRole('ADMIN'));
  });

  constructor() {
    effect(() => {
      const uuid = this.uuid();
      untracked(() => this.load(uuid));
    });
  }

  publish(): void {
    this.manage(this.jobService.publish(this.uuid()), 'manage.published');
  }

  close(): void {
    this.manage(this.jobService.close(this.uuid()), 'manage.closed');
  }

  remove(): void {
    this.managing.set(true);
    this.manageError.set(null);
    this.jobService.delete(this.uuid()).subscribe({
      next: () => void this.router.navigate(['/jobs'], { queryParams: { mine: true } }),
      error: (error: unknown) => {
        this.manageError.set(error);
        this.managing.set(false);
      },
    });
  }

  private manage(request: Observable<Job>, done: MessageKey): void {
    this.managing.set(true);
    this.managed.set(null);
    this.manageError.set(null);
    request.subscribe({
      next: (job) => {
        this.job.set(job);
        this.confirming.set(null);
        this.managed.set(done);
        this.managing.set(false);
        if (job.managedByYou) {
          this.applicationService.getStats(job.uuid).subscribe((stats) => this.stats.set(stats));
        }
      },
      error: (error: unknown) => {
        this.manageError.set(error);
        this.confirming.set(null);
        this.managing.set(false);
      },
    });
  }

  onFileSelected(event: Event): void {
    const file = (event.target as HTMLInputElement).files?.[0] ?? null;
    this.cv.set(file);
    this.cvError.set(file ? cvProblem(file) : null);
  }

  apply(): void {
    const job = this.job();
    const problem = this.usesAccountCv() ? null : cvProblem(this.cv());
    if (!job || problem || this.coverLetter.invalid) {
      this.cvError.set(problem);
      this.coverLetter.markAsTouched();
      return;
    }
    this.sending.set(true);
    this.applyError.set(null);
    this.applicationService.apply(job.uuid, this.usesAccountCv() ? null : this.cv(), this.coverLetter.value).subscribe({
      next: () => this.launched.set(true),
      error: (error: unknown) => {
        this.applyError.set(error);
        this.sending.set(false);
      },
    });
  }

  landed(): void {
    void this.router.navigate(['/']);
  }

  showStage(stage: ApplicationStatus | null): void {
    this.stage.set(stage);
    this.loadApplications(this.uuid());
  }

  private load(uuid: string): void {
    this.loading.set(true);
    this.error.set(null);
    this.jobService.getJob(uuid).subscribe({
      next: (job) => {
        this.job.set(job);
        this.loading.set(false);
        this.salaryService
          .estimateNet([job.salaryMin, job.salaryMax])
          .subscribe({ next: (nets) => this.nets.set(nets), error: () => this.nets.set([]) });
        if (job.managedByYou) {
          this.applicationService.getStats(uuid).subscribe((stats) => this.stats.set(stats));
          this.loadApplications(uuid);
        }
      },
      error: (error: unknown) => {
        this.error.set(error);
        this.loading.set(false);
      },
    });
  }

  private loadApplications(uuid: string): void {
    this.applicationService.getForJob(uuid, this.stage()).subscribe((page) => this.applications.set(page));
  }
}
