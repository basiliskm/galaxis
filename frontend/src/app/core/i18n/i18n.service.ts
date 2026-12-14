import { DOCUMENT } from '@angular/common';
import { Injectable, computed, inject, signal } from '@angular/core';

import { el } from './messages.el';
import { MessageKey, en } from './messages.en';

export type Lang = 'el' | 'en';

export const LANG_STORAGE_KEY = 'gx.lang';
const DICTIONARIES: Record<Lang, Record<MessageKey, string>> = { el, en };
const LOCALES: Record<Lang, string> = { el: 'el-GR', en: 'en-GB' };
const TIME_ZONE = 'Europe/Athens';

@Injectable({ providedIn: 'root' })
export class I18nService {
  private readonly document = inject(DOCUMENT);

  readonly lang = signal<Lang>(initialLang());
  readonly locale = computed(() => LOCALES[this.lang()]);

  constructor() {
    this.applyToDocument();
  }

  setLang(lang: Lang): void {
    this.lang.set(lang);
    this.applyToDocument();
    try {
      localStorage.setItem(LANG_STORAGE_KEY, lang);
    } catch {
    }
  }

  t(key: MessageKey | string, params?: Record<string, string | number>): string {
    const dictionary = DICTIONARIES[this.lang()] as Record<string, string>;
    const singular = params?.['count'] === 1 ? dictionary[`${key}.one`] : undefined;
    const text = singular ?? dictionary[key] ?? key;
    if (!params) {
      return text;
    }
    return text.replace(/\{(\w+)\}/g, (placeholder, name: string) =>
      name in params ? String(params[name]) : placeholder,
    );
  }

  name(value: { description: string; descriptionEl?: string | null }): string {
    return this.pick(value.description, value.descriptionEl);
  }

  pick(name: string, nameEl?: string | null): string {
    return this.lang() === 'el' && nameEl ? nameEl : name;
  }

  has(key: string): boolean {
    return key in DICTIONARIES[this.lang()];
  }

  date(value: string | null | undefined, withTime = false): string {
    if (!value) {
      return '';
    }
    // Πάντα ηη/μμ/εεεε (και ΩΩ:λλ), σε όποια γλώσσα κι αν είναι η οθόνη.
    const parts = new Intl.DateTimeFormat('en-GB', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: withTime ? '2-digit' : undefined,
      minute: withTime ? '2-digit' : undefined,
      hourCycle: 'h23',
      timeZone: TIME_ZONE,
    }).formatToParts(new Date(value));
    const part = (type: Intl.DateTimeFormatPartTypes) => parts.find((p) => p.type === type)?.value ?? '';
    const date = `${part('day')}/${part('month')}/${part('year')}`;
    return withTime ? `${date} ${part('hour')}:${part('minute')}` : date;
  }

  money(amount: number, decimals = 0): string {
    return new Intl.NumberFormat(this.locale(), {
      style: 'currency',
      currency: 'EUR',
      minimumFractionDigits: decimals,
      maximumFractionDigits: decimals,
    }).format(amount);
  }

  // Ποσοστό χωρίς το σύμβολο: 13,37 στα ελληνικά, 13.37 στα αγγλικά.
  percent(value: number): string {
    return new Intl.NumberFormat(this.locale(), { maximumFractionDigits: 2 }).format(value);
  }

  salary(min: number | null, max: number | null): string {
    if (min != null && max != null) {
      return this.t('salary.range', { min: this.money(min), max: this.money(max) });
    }
    if (min != null) {
      return this.t('salary.from', { min: this.money(min) });
    }
    return max != null ? this.t('salary.upTo', { max: this.money(max) }) : '';
  }

  private applyToDocument(): void {
    this.document.documentElement.lang = this.lang();
    this.document.title = `GalAxis · ${this.t('app.tagline')}`;
  }
}

function initialLang(): Lang {
  try {
    const saved = localStorage.getItem(LANG_STORAGE_KEY);
    if (saved === 'el' || saved === 'en') {
      return saved;
    }
  } catch {
  }
  return typeof navigator !== 'undefined' && navigator.language?.toLowerCase().startsWith('el') ? 'el' : 'en';
}
