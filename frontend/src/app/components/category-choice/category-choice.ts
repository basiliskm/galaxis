import { Component, computed, input, model, output } from '@angular/core';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { MessageKey } from '../../core/i18n/messages.en';
import { categoryIcon } from '../../shared/category-icons';

export interface CategoryOption {
  id: number;
  label: string;
  icon: string | null;
}

@Component({
  selector: 'app-category-choice',
  imports: [TranslatePipe],
  templateUrl: './category-choice.html',
  styleUrl: './category-choice.css',
})
export class CategoryChoice {
  readonly options = input.required<CategoryOption[]>();
  readonly max = input(3);
  readonly invalid = input(false);
  readonly legendId = input('category-choice');
  readonly label = input<MessageKey>('register.jobCategories');
  readonly showIcons = input(true);
  readonly hideLabel = input(false);
  readonly selected = model<number[]>([]);
  readonly touched = output<void>();

  protected readonly icon = categoryIcon;
  protected readonly full = computed(() => this.selected().length >= this.max());
  protected readonly pickedNames = computed(() =>
    this.options()
      .filter((option) => this.selected().includes(option.id))
      .map((option) => option.label)
      .join(', '),
  );

  protected isOn(id: number): boolean {
    return this.selected().includes(id);
  }

  protected toggle(id: number): void {
    const now = this.selected();
    if (now.includes(id)) {
      this.selected.set(now.filter((picked) => picked !== id));
    } else if (!this.full()) {
      this.selected.set([...now, id]);
    }
    this.touched.emit();
  }
}
