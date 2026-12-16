import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { forkJoin } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { Category } from '../../shared/interfaces/category';
import { CodeListValue } from '../../shared/interfaces/code-list';
import { Company } from '../../shared/interfaces/company';
import { LookupService } from '../../shared/services/lookup.service';
import { CompanyOrbit } from './company-orbit/company-orbit';
import { JobSearch } from './job-search/job-search';
import { NotificationPanel } from './notification-panel/notification-panel';
import { REMOTE } from './places';
import { Loader } from '../../components/loader/loader';

@Component({
  selector: 'app-home',
  imports: [TranslatePipe, JobSearch, CompanyOrbit, Loader, NotificationPanel],
  templateUrl: './home.html',
})
export class Home implements OnInit {
  private readonly lookupService = inject(LookupService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  readonly categories = signal<Category[]>([]);
  readonly companies = signal<Company[]>([]);
  readonly cities = signal<CodeListValue[]>([]);
  readonly loading = signal(true);
  readonly backendDown = signal(false);
  readonly where = signal('');

  // Πόλη στον χάρτη: μόνο οι εταιρείες με έδρα ή γραφείο εκεί. Η τηλεργασία δεν φιλτράρει.
  private readonly cityId = computed(() => {
    const where = this.where();
    return where && where !== REMOTE ? Number(where) : null;
  });
  readonly shownCompanies = computed(() => {
    const cityId = this.cityId();
    return cityId === null ? this.companies() : this.companies().filter((company) => company.cityIds.includes(cityId));
  });
  readonly placeLabel = computed(() => {
    const city = this.cities().find((value) => value.id === this.cityId());
    return city ? this.i18n.name(city) : '';
  });

  ngOnInit(): void {
    forkJoin({
      categories: this.lookupService.getCategories(),
      companies: this.lookupService.getCompanies(),
      cities: this.lookupService.getCodeList('CITY'),
    }).subscribe({
      next: ({ categories, companies, cities }) => {
        this.categories.set(categories);
        this.companies.set(companies);
        this.cities.set(cities);
        this.loading.set(false);
      },
      error: () => {
        this.backendDown.set(true);
        this.loading.set(false);
      },
    });
  }
}
