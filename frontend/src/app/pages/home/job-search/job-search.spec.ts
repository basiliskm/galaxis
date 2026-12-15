import { provideHttpClient } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { AuthService } from '../../../core/auth/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { Category } from '../../../shared/interfaces/category';
import { CodeListValue } from '../../../shared/interfaces/code-list';
import { JobSearch } from './job-search';

const city = (id: number, description: string, descriptionEl: string, x: number | null, y: number | null): CodeListValue => ({
  id,
  ucode: 'CITY_' + description.toUpperCase(),
  description,
  descriptionEl,
  icon: null,
  mapX: x,
  mapY: y,
  groupId: null,
});
const CITIES = [
  city(1, 'Athens', 'Αθήνα', 272, 272),
  city(2, 'Thessaloniki', 'Θεσσαλονίκη', 233, 76),
  city(3, 'Patras', 'Πάτρα', 150, 252),
  city(4, 'Chania', 'Χανιά', null, null),
];

describe('JobSearch', () => {
  function render(categories: Category[] = [{ id: 7, ucode: 'CAT_BACKEND', name: 'Backend', nameEl: null, icon: 'server' }], lang: 'en' | 'el' = 'en') {
    localStorage.clear();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [JobSearch],
      providers: [provideRouter([]), provideHttpClient()],
    });
    TestBed.inject(I18nService).setLang(lang);
    const fixture = TestBed.createComponent(JobSearch);
    fixture.componentRef.setInput('categories', categories);
    fixture.componentRef.setInput('cities', CITIES);
    fixture.detectChanges();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    return { fixture, page: fixture.nativeElement as HTMLElement, navigate };
  }

  function chip(page: HTMLElement, text: string): HTMLButtonElement {
    return [...page.querySelectorAll<HTMLButtonElement>('.chip')].find((b) => b.textContent?.includes(text))!;
  }

  it('starts from the city and the specialties of the candidate profile, once', () => {
    localStorage.clear();
    TestBed.resetTestingModule();
    const user = signal({ jobCategories: ['CAT_BACKEND', 'CAT_DATA'], city: 'CITY_THESSALONIKI' });
    TestBed.configureTestingModule({
      imports: [JobSearch],
      providers: [provideRouter([]), provideHttpClient(), { provide: AuthService, useValue: { user, loggedIn: () => true } }],
    });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(JobSearch);
    const where: string[] = [];
    fixture.componentInstance.whereChange.subscribe((value) => where.push(value));
    fixture.componentRef.setInput('categories', [
      { id: 7, ucode: 'CAT_BACKEND', name: 'Backend', nameEl: null, icon: 'server' },
      { id: 8, ucode: 'CAT_FRONTEND', name: 'Frontend', nameEl: null, icon: null },
    ]);
    fixture.componentRef.setInput('cities', CITIES);
    fixture.detectChanges();

    expect(fixture.componentInstance.params()).toEqual({ q: null, categoryId: [7], cityId: '2', workMode: null });
    // Ο χάρτης της αρχικής φιλτράρει τις εταιρείες με την ίδια πόλη.
    expect(where).toEqual(['2']);

    // Ό,τι βγάλει ο χρήστης μένει βγαλμένο.
    fixture.componentInstance.unpick(7);
    fixture.componentInstance.pick('2');
    fixture.componentRef.setInput('cities', [...CITIES]);
    fixture.detectChanges();
    expect(fixture.componentInstance.params()).toEqual({ q: null, categoryId: null, cityId: null, workMode: null });
  });

  it('opens the job list with the text and the city', () => {
    const { fixture, page, navigate } = render();
    fixture.componentInstance.form.setValue({ q: '  java ', where: '2' });

    page.querySelector('form')!.dispatchEvent(new Event('submit'));

    expect(navigate).toHaveBeenCalledWith(['/jobs'], {
      queryParams: { q: 'java', categoryId: null, cityId: '2', workMode: null },
    });
  });

  it('puts the categories picked on the cards into the one search, together with the text and the city', () => {
    const { fixture, page, navigate } = render([
      { id: 7, ucode: 'CAT_BACKEND', name: 'Backend', nameEl: null, icon: 'server' },
      { id: 9, ucode: 'CAT_FRONTEND', name: 'Frontend', nameEl: null, icon: 'browser' },
      { id: 4, ucode: 'CAT_MOBILE', name: 'Mobile', nameEl: null, icon: 'phone' },
    ]);
    fixture.componentInstance.form.setValue({ q: 'java', where: '2' });
    const cards = page.querySelectorAll<HTMLButtonElement>('.cat');

    cards[2].click();
    cards[0].click();
    fixture.detectChanges();
    expect([...page.querySelectorAll('.search .token')].map((token) => token.textContent?.trim())).toEqual([
      'Mobile',
      'Backend',
    ]);

    page.querySelector('form')!.dispatchEvent(new Event('submit'));

    expect(navigate).toHaveBeenCalledWith(['/jobs'], {
      queryParams: { q: 'java', categoryId: [4, 7], cityId: '2', workMode: null },
    });
  });

  it('takes a category out of the search from its tag, and its card follows', () => {
    const { fixture, page } = render();
    const card = page.querySelector<HTMLButtonElement>('.cat')!;
    card.click();
    fixture.detectChanges();

    const token = page.querySelector<HTMLButtonElement>('.token')!;
    expect(token.getAttribute('aria-label')).toBe('Remove Backend from the search');
    token.click();
    fixture.detectChanges();

    expect(page.querySelector('.token')).toBeNull();
    expect(card.getAttribute('aria-pressed')).toBe('false');
  });

  it('sends remote as a work mode, not as a city', () => {
    const { fixture, page, navigate } = render();
    chip(page, 'Remote').click();
    fixture.detectChanges();

    page.querySelector('form')!.dispatchEvent(new Event('submit'));

    expect(navigate).toHaveBeenCalledWith(['/jobs'], {
      queryParams: { q: null, categoryId: null, cityId: null, workMode: 'REMOTE' },
    });
  });

  it('keeps the chips, the select and the button label in step, and a second press clears the city', () => {
    const { fixture, page } = render();
    const athens = chip(page, 'Athens');

    athens.click();
    fixture.detectChanges();
    expect(athens.getAttribute('aria-pressed')).toBe('true');
    expect(fixture.componentInstance.form.controls.where.value).toBe('1');
    expect(page.querySelector('button[type="submit"]')?.textContent).toContain('Jobs in Athens');

    athens.click();
    fixture.detectChanges();
    expect(athens.getAttribute('aria-pressed')).toBe('false');
    expect(page.querySelector('button[type="submit"]')?.textContent).toContain('Search jobs');
  });

  it('lets a star on the career map choose the city', () => {
    const { fixture, page } = render();
    const patras = [...page.querySelectorAll<HTMLButtonElement>('app-career-map .point')].find((b) =>
      b.textContent?.includes('Patras'),
    )!;

    patras.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.form.controls.where.value).toBe('3');
    expect(patras.getAttribute('aria-pressed')).toBe('true');
    expect(chip(page, 'Patras').getAttribute('aria-pressed')).toBe('true');
  });

  it('puts every city with a place on the map, and lists the rest only in the chips', () => {
    const { page } = render();
    const stars = [...page.querySelectorAll('app-career-map .point')].map((point) => point.textContent?.trim());

    expect(stars).toEqual(['Athens', 'Thessaloniki', 'Patras', 'Remote']);
    expect(chip(page, 'Chania')).toBeDefined();
    expect(page.querySelectorAll('app-career-map .lines')).toHaveLength(2);
  });

  it('names the cities in the language of the screen, and searches by the city id', () => {
    const { fixture, page, navigate } = render(undefined, 'el');

    expect(chip(page, 'Θεσσαλονίκη')).toBeDefined();
    expect(page.querySelector('app-career-map')?.textContent).toContain('Αθήνα');
    chip(page, 'Θεσσαλονίκη').click();
    fixture.detectChanges();
    expect(page.querySelector('button[type="submit"]')?.textContent).toContain('Θέσεις: Θεσσαλονίκη');

    page.querySelector('form')!.dispatchEvent(new Event('submit'));
    expect(navigate).toHaveBeenCalledWith(['/jobs'], {
      queryParams: { q: null, categoryId: null, cityId: '2', workMode: null },
    });
  });
});
