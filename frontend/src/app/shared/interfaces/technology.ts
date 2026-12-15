import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

import { CodeListValue } from './code-list';

// Βαθμός 1–10. Μια νέα επιλογή του υποψηφίου ξεκινά από τη μέση.
export const MIN_LEVEL = 1;
export const MAX_LEVEL = 10;
export const START_LEVEL = 5;

export const MAX_CANDIDATE_TECHNOLOGIES = 20;
export const MAX_COMPANY_TECHNOLOGIES = 30;
export const MAX_POSTING_TECHNOLOGIES = 10;

export interface TechnologySkill {
  technology: CodeListValue;
  level: number | null;
}

export interface TechnologyPick {
  technologyId: number;
  level: number | null;
}

export function levelAtLeast(level: number | null, minimum: number | null): boolean {
  return minimum == null || (level != null && level >= minimum);
}

// Οι τεχνολογίες που ζητά η αγγελία και ο υποψήφιος ξέρει, στον βαθμό που ζητά ή ψηλότερα.
export function matchingIds(asked: readonly TechnologySkill[], known: readonly TechnologySkill[]): number[] {
  return asked
    .filter((need) =>
      known.some((skill) => skill.technology.id === need.technology.id && levelAtLeast(skill.level, need.level)),
    )
    .map((need) => need.technology.id);
}

export function toPicks(skills: readonly TechnologySkill[] | null | undefined): TechnologyPick[] {
  return (skills ?? []).map((skill) => ({ technologyId: skill.technology.id, level: skill.level }));
}

// Του υποψηφίου: τουλάχιστον μία, η καθεμιά με βαθμό.
export function candidateTechnologies(control: AbstractControl<TechnologyPick[]>): ValidationErrors | null {
  const picks = control.value ?? [];
  if (picks.length > MAX_CANDIDATE_TECHNOLOGIES) return { max: true };
  return picks.some((pick) => pick.level == null) ? { level: true } : null;
}

export function atMostTechnologies(max: number): ValidatorFn {
  return (control: AbstractControl) => ((control.value ?? []).length > max ? { max: true } : null);
}
