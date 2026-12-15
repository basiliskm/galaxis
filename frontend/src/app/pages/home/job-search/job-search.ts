import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { outputFromObservable } from '@angular/core/rxjs-interop';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { Params, Router, RouterLink } from '@angular/router';

import { AuthService } from '../../../core/auth/auth.service';
import { TranslatePipe, LocalNamePipe } from '../../../core/i18n/i18n.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { CodeListValue } from '../../../shared/interfaces/code-list';
import { Category } from '../../../shared/interfaces/category';
import { CareerMap } from '../career-map/career-map';
import { categoryIcon } from '../../../shared/category-icons';
import { CategoryPicker } from '../category-picker/category-picker';
import { REMOTE, placesOf } from '../places';

@Component({
  selector: 'app-job-search',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, LocalNamePipe, CareerMap, CategoryPicker],
  templateUrl: './job-search.html',
  styleUrl: './job-search.css',
})
export class JobSearch {
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  readonly categories = input<Category[]>([]);
  readonly cities = input<CodeListValue[]>([]);

  protected readonly remote = REMOTE;
  readonly places = computed(() =>
    placesOf(this.cities(), (city) => this.i18n.name(city), this.i18n.t('city.remote')),
  );
  protected readonly icon = categoryIcon;

  readonly form = inject(FormBuilder).nonNullable.group({
    q: '',
    where: '',
  });

  readonly picked = signal<number[]>([]);

  readonly pickedCategories = computed(() => {
    const byId = new Map(this.categories().map((category) => [category.id, category]));
    return this.picked()
      .map((id) => byId.get(id))
      .filter((category) => category !== undefined);
  });

  readonly where = toSignal(this.form.controls.where.valueChanges, { initialValue: this.form.controls.where.value });
  readonly whereChange = outputFromObservable(this.form.controls.where.valueChanges);

  readonly whereLabel = computed(() => this.places().find((place) => place.id === this.where())?.label ?? '');

  readonly goLabel = computed(() => {
    const where = this.where();
    if (!where) {
      return this.i18n.t('home.go');
    }
    return where === REMOTE ? this.i18n.t('home.go.remote') : this.i18n.t('home.go.city', { city: this.whereLabel() });
  });

  private prefilled = false;

  constructor() {
    // Ο υποψήφιος βρίσκει την πόλη και τις ειδικότητες του προφίλ του ήδη επιλεγμένες, μία φορά.
    effect(() => {
      const user = this.auth.user();
      const categories = this.categories();
      const cities = this.cities();
      if (this.prefilled || !user || !categories.length || !cities.length) return;
      this.prefilled = true;
      untracked(() => {
        const mine = categories.filter((category) => user.jobCategories?.includes(category.ucode));
        if (mine.length) this.picked.set(mine.map((category) => category.id));
        const city = cities.find((value) => value.ucode === user.city);
        if (city) this.form.controls.where.setValue(String(city.id));
      });
    });
  }

  pick(place: string): void {
    this.form.controls.where.setValue(this.where() === place ? '' : place);
  }

  unpick(id: number): void {
    this.picked.update((ids) => ids.filter((other) => other !== id));
  }

  search(): void {
    void this.router.navigate(['/jobs'], { queryParams: this.params() });
  }

  params(): Params {
    const { q, where } = this.form.getRawValue();
    const picked = this.picked();
    return {
      q: q.trim() || null,
      categoryId: picked.length ? picked : null,
      cityId: where && where !== REMOTE ? where : null,
      workMode: where === REMOTE ? 'REMOTE' : null,
    };
  }
}
