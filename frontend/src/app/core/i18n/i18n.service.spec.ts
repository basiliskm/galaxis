import { TestBed } from '@angular/core/testing';

import { el } from './messages.el';
import { en } from './messages.en';
import { I18nService, LANG_STORAGE_KEY } from './i18n.service';

describe('I18nService', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.resetTestingModule();
  });

  function create(): I18nService {
    return TestBed.inject(I18nService);
  }

  it('has a Greek text for every English key', () => {
    expect(Object.keys(el).sort()).toEqual(Object.keys(en).sort());
    expect(Object.values(el).every((text) => text.trim().length > 0)).toBe(true);
  });

  it('switches language at once and remembers the choice', () => {
    const i18n = create();
    i18n.setLang('en');
    expect(i18n.t('nav.jobs')).toBe('Jobs');

    i18n.setLang('el');

    expect(i18n.t('nav.jobs')).toBe('Αγγελίες');
    expect(localStorage.getItem(LANG_STORAGE_KEY)).toBe('el');
    expect(document.documentElement.lang).toBe('el');
    expect(document.title).toBe('GalAxis · Βρες τη θέση σου στο σύμπαν');
  });

  it('starts with the saved language', () => {
    localStorage.setItem(LANG_STORAGE_KEY, 'el');

    expect(create().lang()).toBe('el');
  });

  it('fills in parameters and leaves unknown keys visible', () => {
    const i18n = create();
    i18n.setLang('en');

    expect(i18n.t('jobs.found', { count: 3 })).toBe('3 available jobs');
    expect(i18n.t('no.such.key')).toBe('no.such.key');
  });

  it('uses the singular for exactly one', () => {
    const i18n = create();
    i18n.setLang('el');

    expect(i18n.t('jobs.found', { count: 1 })).toBe('1 διαθέσιμη θέση εργασίας');
    expect(i18n.t('jobs.found', { count: 0 })).toBe('0 διαθέσιμες θέσεις εργασίας');
    // Χωρίς ενικό στο λεξικό μένει το κανονικό κείμενο.
    expect(i18n.t('stats.total')).toBe(i18n.t('stats.total', { count: 1 }));
  });

  it('formats money and dates in the language of the user', () => {
    const i18n = create();
    i18n.setLang('el');
    const greek = i18n.salary(30000, 42000);
    i18n.setLang('en');
    const english = i18n.salary(30000, null);

    expect(greek).toContain('30.000');
    expect(greek).toContain('42.000');
    expect(english).toContain('From');
    expect(english).toContain('30,000');
    expect(i18n.salary(null, null)).toBe('');
    expect(i18n.date('2027-01-31')).toBe('31/01/2027');
    // Η ώρα της Ελλάδας (UTC+2 τον Δεκέμβριο), 24ωρη.
    expect(i18n.date('2026-12-11T21:05:00Z', true)).toBe('11/12/2026 23:05');
  });
});
