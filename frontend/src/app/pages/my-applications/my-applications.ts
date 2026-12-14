import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { apiErrorMessage } from '../../core/http/api-error';
import { LocalDatePipe, TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { ApplicationSummary } from '../../shared/interfaces/application';
import { Page } from '../../shared/interfaces/page';
import { ApplicationService } from '../../shared/services/application.service';
import { Loader } from '../../components/loader/loader';

@Component({
  selector: 'app-my-applications',
  imports: [RouterLink, TranslatePipe, LocalDatePipe, Loader],
  templateUrl: './my-applications.html',
})
export class MyApplications implements OnInit {
  private readonly applicationService = inject(ApplicationService);
  private readonly i18n = inject(I18nService);

  readonly results = signal<Page<ApplicationSummary> | null>(null);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  ngOnInit(): void {
    this.goTo(0);
  }

  goTo(page: number): void {
    this.applicationService.getMine(page).subscribe({
      next: (results) => this.results.set(results),
      error: (error: unknown) => this.error.set(error),
    });
  }
}
