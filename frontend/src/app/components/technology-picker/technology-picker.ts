import { Component, computed, inject, input, model, output, signal } from '@angular/core';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/messages.en';
import { CodeListValue } from '../../shared/interfaces/code-list';
import { MAX_LEVEL, MIN_LEVEL, START_LEVEL, TechnologyPick } from '../../shared/interfaces/technology';

export type LevelMode = 'required' | 'optional' | 'none';

interface Group {
  id: number | null;
  name: string;
  technologies: CodeListValue[];
}

// Οι τεχνολογίες ανά ομάδα, με αναζήτηση· από κάτω οι επιλεγμένες, με βαθμό 1–10 στην καθεμιά.
// Στην αγγελία ο βαθμός είναι ο ελάχιστος, και το 0 του slider σημαίνει «οποιοσδήποτε».
@Component({
  selector: 'app-technology-picker',
  imports: [TranslatePipe],
  templateUrl: './technology-picker.html',
  styleUrl: './technology-picker.css',
})
export class TechnologyPicker {
  private readonly i18n = inject(I18nService);

  readonly technologies = input.required<CodeListValue[]>();
  readonly groups = input.required<CodeListValue[]>();
  readonly levels = input<LevelMode>('required');
  readonly max = input(20);
  readonly invalid = input(false);
  readonly errorKey = input<MessageKey>('technology.required');
  readonly legendId = input('technologies');
  readonly label = input<MessageKey>('technology.label');
  readonly disabled = input(false);
  readonly hideLabel = input(false);
  readonly picks = model<TechnologyPick[]>([]);
  readonly touched = output<void>();

  protected readonly maxLevel = MAX_LEVEL;
  protected readonly lowestLevel = computed(() => (this.levels() === 'optional' ? 0 : MIN_LEVEL));
  protected readonly query = signal('');
  protected readonly full = computed(() => this.picks().length >= this.max());

  private readonly byId = computed(() => new Map(this.technologies().map((value) => [value.id, value])));

  protected readonly visibleGroups = computed<Group[]>(() => {
    const words = this.query().trim().toLocaleLowerCase();
    const matches = (value: CodeListValue) =>
      !words || this.name(value).toLocaleLowerCase().includes(words) || value.description.toLocaleLowerCase().includes(words);
    const groups: Group[] = this.groups().map((group) => ({ id: group.id, name: this.name(group), technologies: [] }));
    const other: Group = { id: null, name: this.i18n.t('technology.otherGroup'), technologies: [] };
    for (const value of this.technologies().filter(matches)) {
      (groups.find((group) => group.id === value.groupId) ?? other).technologies.push(value);
    }
    return [...groups, other].filter((group) => group.technologies.length > 0);
  });

  // Μια τεχνολογία που ο admin απενεργοποίησε μένει στη λίστα όσο είναι επιλεγμένη.
  protected readonly chosen = computed(() =>
    this.picks().map((pick) => ({ ...pick, name: this.nameOf(pick.technologyId) })),
  );

  protected name(value: CodeListValue): string {
    return this.i18n.name(value);
  }

  protected isOn(id: number): boolean {
    return this.picks().some((pick) => pick.technologyId === id);
  }

  protected toggle(id: number): void {
    if (this.isOn(id)) {
      this.remove(id);
      return;
    }
    if (!this.full()) {
      const level = this.levels() === 'required' ? START_LEVEL : null;
      this.picks.set([...this.picks(), { technologyId: id, level }]);
      this.touched.emit();
    }
  }

  protected remove(id: number): void {
    this.picks.set(this.picks().filter((pick) => pick.technologyId !== id));
    this.touched.emit();
  }

  protected slide(id: number, event: Event): void {
    const value = Number((event.target as HTMLInputElement).value);
    const level = value >= MIN_LEVEL ? value : null;
    this.picks.set(this.picks().map((pick) => (pick.technologyId === id ? { ...pick, level } : pick)));
    this.touched.emit();
  }

  protected levelText(level: number | null): string {
    if (level == null) return this.i18n.t('technology.anyLevel');
    return this.levels() === 'optional' ? `${level}+` : `${level}/${MAX_LEVEL}`;
  }

  protected search(event: Event): void {
    this.query.set((event.target as HTMLInputElement).value);
  }

  private nameOf(id: number): string {
    const value = this.byId().get(id);
    return value ? this.name(value) : `#${id}`;
  }
}
