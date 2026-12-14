import { Component, DestroyRef, ElementRef, afterNextRender, inject, output } from '@angular/core';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';

// Μετά από μια επιτυχημένη αίτηση: ο πύραυλος τρέμει, απογειώνεται μέσα σε καπνούς, και ο ουρανός γράφει
// ότι η αίτηση στάλθηκε. Στο τέλος (ή με κλικ, Escape, «Συνέχεια») βγάζει το done.
// Με «λιγότερη κίνηση» στο σύστημα δεν πετά: μένει μόνο το μήνυμα, για λιγότερη ώρα.
@Component({
  selector: 'app-rocket-launch',
  imports: [TranslatePipe],
  templateUrl: './rocket-launch.html',
  styleUrl: './rocket-launch.css',
  host: { '(document:keydown.escape)': 'finish()' },
})
export class RocketLaunch {
  static readonly FLIGHT_MS = 2800;
  static readonly STILL_MS = 1800;

  readonly done = output<void>();

  // Οι καπνοί: θέση, μέγεθος και καθυστέρηση, σταθερά για να μη «χορεύουν» σε κάθε αλλαγή.
  protected readonly puffs = Array.from({ length: 14 }, (_, i) => ({
    x: ((i * 37) % 64) - 32,
    size: 1.4 + ((i * 13) % 9) / 6,
    delay: 0.25 + ((i * 7) % 10) / 16,
  }));

  private finished = false;
  private timer?: ReturnType<typeof setTimeout>;

  constructor() {
    const host = inject<ElementRef<HTMLElement>>(ElementRef);
    afterNextRender(() => {
      host.nativeElement.querySelector<HTMLElement>('.skip')?.focus();
      const still = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
      this.timer = setTimeout(() => this.finish(), still ? RocketLaunch.STILL_MS : RocketLaunch.FLIGHT_MS);
    });
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
  }

  finish(): void {
    if (this.finished) {
      return;
    }
    this.finished = true;
    clearTimeout(this.timer);
    this.done.emit();
  }
}
