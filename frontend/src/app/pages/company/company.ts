import { Component, computed, inject, input, signal } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { switchMap } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { apiErrorMessage } from '../../core/http/api-error';
import { LocalNamePipe, TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { CodeListValue } from '../../shared/interfaces/code-list';
import { Company, CompanyProfile } from '../../shared/interfaces/company';
import { CompanyService } from '../../shared/services/company.service';
import { TechnologySkill } from '../../shared/interfaces/technology';
import { TechnologyBadges } from '../../components/technology-badges/technology-badges';
import { CompanyPlanet, hostOf } from '../home/company-planet/company-planet';
import { CompanyRecruiters } from './company-recruiters/company-recruiters';
import { Loader } from '../../components/loader/loader';

@Component({
  selector: 'app-company-page',
  imports: [RouterLink, TranslatePipe, LocalNamePipe, CompanyPlanet, TechnologyBadges, CompanyRecruiters, Loader],
  templateUrl: './company.html',
  styleUrl: './company.css',
})
export class CompanyPage {
  private readonly companyService = inject(CompanyService);
  protected readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  // από το route (withComponentInputBinding)
  readonly id = input.required<string>();

  readonly company = signal<CompanyProfile | null>(null);
  readonly loading = signal(true);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  readonly planet = computed<Company | null>(() => {
    const company = this.company();
    return company ? { id: company.id, name: company.name, description: null, website: company.website, cityIds: [], logo: company.logo } : null;
  });

  protected readonly host = hostOf;

  // Τους recruiters τους βλέπουν ο admin και οι recruiters της ίδιας εταιρείας.
  readonly showRecruiters = computed(() => {
    const company = this.company();
    return !!company && (this.auth.hasRole('ADMIN') || this.auth.user()?.company?.id === company.id);
  });

  constructor() {
    toObservable(this.id)
      .pipe(switchMap((id) => this.companyService.getProfile(Number(id))))
      .subscribe({
        next: (company) => {
          this.company.set(company);
          this.loading.set(false);
        },
        error: (error: unknown) => {
          this.error.set(error);
          this.loading.set(false);
        },
      });
  }

  reload(): void {
    const company = this.company();
    if (company) {
      this.companyService.getProfile(company.id).subscribe({
        next: (fresh) => this.company.set(fresh),
        error: (error: unknown) => this.error.set(error),
      });
    }
  }

  techSkills(values: CodeListValue[]): TechnologySkill[] {
    return values.map((technology) => ({ technology, level: null }));
  }

  name(value: CodeListValue): string {
    return this.i18n.name(value);
  }

  names(values: CodeListValue[]): string {
    return values.map((value) => this.i18n.name(value)).join(', ');
  }
}
