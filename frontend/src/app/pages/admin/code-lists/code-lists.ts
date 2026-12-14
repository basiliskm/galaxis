import { Component, ElementRef, computed, inject, signal } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable } from 'rxjs';

import { apiErrorMessage } from '../../../core/http/api-error';
import { LocalNamePipe, TranslatePipe } from '../../../core/i18n/i18n.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages.en';
import { CATEGORY_ICON_KEYS, categoryIcon } from '../../../shared/category-icons';
import {
  CodeList,
  CodeListValueAdmin,
  CodeListValueRequest,
  LISTS_ON_THE_MAP,
  LISTS_WITH_ICON,
} from '../../../shared/interfaces/code-list';
import { AdminService } from '../../../shared/services/admin.service';
import { CityMapPicker, MapMark } from './city-map-picker/city-map-picker';
import { Busy } from '../../../shared/busy';

@Component({
  selector: 'app-code-lists',
  imports: [NgTemplateOutlet, ReactiveFormsModule, TranslatePipe, LocalNamePipe, CityMapPicker, Busy],
  host: { '(document:click)': 'closeIconsOutside($event)' },
  templateUrl: './code-lists.html',
  styleUrl: './code-lists.css',
})
export class CodeLists {
  private readonly adminService = inject(AdminService);
  private readonly i18n = inject(I18nService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly lists = signal<CodeList[]>([]);
  readonly selectedCode = signal<string | null>(null);
  readonly selected = computed(() => this.lists().find((list) => list.code === this.selectedCode()) ?? null);
  readonly values = signal<CodeListValueAdmin[]>([]);
  readonly sortedLists = computed(() =>
    [...this.lists()].sort(
      (a, b) =>
        Number(b.editable) - Number(a.editable) ||
        this.listName(a).localeCompare(this.listName(b), this.i18n.locale()),
    ),
  );
  readonly editableLists = computed(() => this.sortedLists().filter((list) => list.editable));
  readonly lockedLists = computed(() => this.sortedLists().filter((list) => !list.editable));
  readonly showLocked = signal(false);
  readonly activeCount = computed(() => this.values().filter((value) => value.active).length);
  readonly hasIcon = computed(() => LISTS_WITH_ICON.includes(this.selectedCode() ?? ''));
  readonly onTheMap = computed(() => LISTS_ON_THE_MAP.includes(this.selectedCode() ?? ''));
  // Λίστα με ομάδες (TECHNOLOGY → TECH_GROUP): κάθε τιμή διαλέγει μία ομάδα.
  readonly groupList = computed(() => this.lists().find((list) => list.code === this.selectedCode())?.groupList ?? null);
  readonly groups = signal<CodeListValueAdmin[]>([]);
  readonly groupOptions = computed(() =>
    this.groups().filter((group) => group.active || group.id === this.form.controls.groupId.value),
  );
  readonly groupMissing = signal(false);
  // Οι ομάδες κάθε λίστας που έχει ομάδες (π.χ. TECHNOLOGY → TECH_GROUP), για το υπομενού.
  readonly subGroups = signal<Record<string, CodeListValueAdmin[]>>({});
  readonly expandedSubGroups = signal<string | null>(null);
  readonly selectedGroupId = signal<number | null>(null);
  readonly shownValues = computed(() => {
    const groupId = this.selectedGroupId();
    return groupId === null ? this.values() : this.values().filter((value) => value.groupId === groupId);
  });

  protected readonly iconKeys = CATEGORY_ICON_KEYS;
  readonly iconsOpen = signal(false);
  protected readonly icon = categoryIcon;

  readonly editingId = signal<number | null>(null);
  readonly confirmingDeleteId = signal<number | null>(null);

  readonly notice = signal<{ key: MessageKey; params?: Record<string, string> } | null>(null);
  private readonly error = signal<unknown>(null);
  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));
  readonly working = signal(false);

  readonly form = this.fb.group({
    description: ['', [Validators.required, Validators.maxLength(200)]],
    descriptionEl: ['', Validators.maxLength(200)],
    icon: '',
    mapX: this.fb.control<number | null>(null),
    mapY: this.fb.control<number | null>(null),
    groupId: this.fb.control<number | null>(null),
  });
  readonly position = signal<{ x: number; y: number } | null>(null);
  readonly marks = computed<MapMark[]>(() =>
    this.values()
      .filter((value) => value.id !== this.editingId() && value.mapX !== null && value.mapY !== null)
      .map((value) => ({ x: value.mapX!, y: value.mapY!, label: this.i18n.name(value) })),
  );

  constructor() {
    this.adminService.getCodeLists().subscribe({
      next: (lists) => {
        this.lists.set(lists);
        this.loadSubGroups();
        const first = this.sortedLists()[0];
        if (first) {
          this.select(first.code);
        }
      },
      error: (error: unknown) => this.error.set(error),
    });
  }

  listName(list: CodeList): string {
    const key = 'codeLists.name.' + list.code;
    return this.i18n.has(key) ? this.i18n.t(key) : list.description;
  }

  toggleLocked(): void {
    this.showLocked.update((show) => !show);
    if (!this.showLocked() && this.selected() && !this.selected()!.editable) {
      const first = this.editableLists()[0];
      if (first) {
        this.select(first.code);
      }
    }
  }

  isCurrent(code: string, groupId: number | null): boolean {
    return code === this.selectedCode() && groupId === this.selectedGroupId();
  }

  groupCount(groupId: number): number {
    return this.values().filter((value) => value.groupId === groupId).length;
  }

  select(code: string, groupId: number | null = null): void {
    if (code !== this.selectedCode()) {
      this.expandedSubGroups.set(null);
    }
    if (groupId !== null) {
      this.expandedSubGroups.set(code);
    }
    this.selectedGroupId.set(groupId);
    if (code === this.selectedCode() && this.values().length) {
      this.cancelEdit();
      this.confirmingDeleteId.set(null);
      this.notice.set(null);
      this.error.set(null);
      return;
    }
    this.selectedCode.set(code);
    this.values.set([]);
    this.cancelEdit();
    this.confirmingDeleteId.set(null);
    this.notice.set(null);
    this.error.set(null);
    this.loadValues();
  }

  toggleList(list: CodeList): void {
    if (list.groupList) {
      this.expandedSubGroups.update((code) => {
        if (code !== list.code) return list.code;
        if (this.selectedCode() === list.code && this.selectedGroupId() !== null) return code;
        return null;
      });
      return;
    }
    this.select(list.code);
  }

  // νέα τιμή, αλλαγή

  submit(): void {
    const code = this.selectedCode();
    this.groupMissing.set(!!this.groupList() && this.form.controls.groupId.value === null);
    if (!code || this.form.invalid || this.groupMissing()) {
      this.form.markAllAsTouched();
      return;
    }
    const request = this.request();
    const editing = this.values().find((value) => value.id === this.editingId());
    if (editing) {
      this.run(this.adminService.renameCodeListValue(code, editing.id, request), (saved) => {
        this.replace(saved);
        this.cancelEdit();
        this.notice.set({ key: 'codeLists.renamed', params: { name: this.i18n.name(saved) } });
      });
      return;
    }
    this.run(this.adminService.addCodeListValue(code, request), (value) => {
      this.values.update((values) => [...values, value]);
      this.cancelEdit();
      this.changeCount(code, +1);
      this.notice.set({ key: 'codeLists.added', params: { name: this.i18n.name(value) } });
    });
  }

  edit(value: CodeListValueAdmin): void {
    this.confirmingDeleteId.set(null);
    this.iconsOpen.set(false);
    this.editingId.set(value.id);
    this.form.setValue({
      description: value.description,
      descriptionEl: value.descriptionEl ?? '',
      icon: value.icon ?? '',
      mapX: value.mapX,
      mapY: value.mapY,
      groupId: value.groupId,
    });
    this.groupMissing.set(false);
    this.position.set(value.mapX !== null && value.mapY !== null ? { x: value.mapX, y: value.mapY } : null);
    // Η φόρμα είναι κάτω από τον πίνακα: να φαίνεται ότι πήρε την τιμή.
    this.host.nativeElement.querySelector('.add-form')?.scrollIntoView?.({ behavior: 'smooth', block: 'nearest' });
  }

  cancelEdit(): void {
    this.iconsOpen.set(false);
    this.editingId.set(null);
    this.form.reset();
    // Νέα τιμή μέσα από ομάδα του υπομενού: η ομάδα είναι ήδη διαλεγμένη.
    this.form.controls.groupId.setValue(this.groupList() ? this.selectedGroupId() : null);
    this.position.set(null);
  }

  pickIcon(key: string): void {
    this.form.controls.icon.setValue(this.form.controls.icon.value === key ? '' : key);
    this.iconsOpen.set(false);
  }

  closeIcons(toggle: HTMLElement): void {
    if (this.iconsOpen()) {
      this.iconsOpen.set(false);
      toggle.focus();
    }
  }

  closeIconsOutside(event: Event): void {
    if (this.iconsOpen() && !(event.target as Element | null)?.closest?.('.icon-picker')) {
      this.iconsOpen.set(false);
    }
  }

  place(position: { x: number; y: number }): void {
    this.form.patchValue({ mapX: position.x, mapY: position.y });
    this.position.set(position);
  }

  clearPlace(): void {
    this.form.patchValue({ mapX: null, mapY: null });
    this.position.set(null);
  }

  // σειρά, κατάσταση, διαγραφή

  // Μέσα σε ομάδα ανταλλάσσει θέση με τη γειτονική τιμή της ίδιας ομάδας.
  move(value: CodeListValueAdmin, step: -1 | 1): void {
    const code = this.selectedCode();
    const shown = this.shownValues();
    const neighbour = shown[shown.indexOf(value) + step];
    if (!code || !neighbour) {
      return;
    }
    const ids = this.values().map((other) => other.id);
    const from = ids.indexOf(value.id);
    const to = ids.indexOf(neighbour.id);
    [ids[from], ids[to]] = [ids[to], ids[from]];
    this.run(this.adminService.reorderCodeList(code, ids), (values) => this.values.set(values));
  }

  setActive(value: CodeListValueAdmin, active: boolean): void {
    const code = this.selectedCode();
    if (!code) {
      return;
    }
    this.run(this.adminService.setCodeListValueActive(code, value.id, active), (saved) => {
      this.replace(saved);
      this.notice.set({
        key: active ? 'codeLists.activated' : 'codeLists.deactivated',
        params: { name: this.i18n.name(saved) },
      });
    });
  }

  isLastActive(value: CodeListValueAdmin): boolean {
    return value.active && this.activeCount() <= 1;
  }

  askDelete(value: CodeListValueAdmin): void {
    this.cancelEdit();
    this.confirmingDeleteId.set(value.id);
  }

  delete(value: CodeListValueAdmin): void {
    const code = this.selectedCode();
    if (!code) {
      return;
    }
    this.run(this.adminService.deleteCodeListValue(code, value.id), () => {
      this.values.update((values) => values.filter((other) => other.id !== value.id));
      this.confirmingDeleteId.set(null);
      this.changeCount(code, -1);
      this.notice.set({ key: 'codeLists.deleted', params: { name: this.i18n.name(value) } });
    });
  }

  groupName(id: number | null): string {
    const group = this.groups().find((other) => other.id === id);
    return group ? this.i18n.name(group) : '—';
  }

  // βοηθητικά

  private loadValues(): void {
    const code = this.selectedCode();
    if (!code) {
      return;
    }
    this.adminService.getCodeListValues(code).subscribe({
      next: (values) => {
        if (this.selectedCode() === code) {
          this.values.set(values);
        }
      },
      error: (error: unknown) => this.error.set(error),
    });
    const groupList = this.groupList();
    this.groups.set([]);
    if (groupList) {
      this.adminService.getCodeListValues(groupList).subscribe({
        next: (groups) => this.groups.set(groups),
        error: (error: unknown) => this.error.set(error),
      });
    }
  }

  // Ξανά μετά από κάθε αλλαγή σε λίστα ομάδων, ώστε μια νέα ομάδα να φανεί αμέσως στο υπομενού.
  private loadSubGroups(): void {
    for (const list of this.lists().filter((other) => other.groupList)) {
      this.adminService.getCodeListValues(list.groupList!).subscribe({
        next: (groups) => this.subGroups.update((all) => ({ ...all, [list.code]: groups })),
        error: (error: unknown) => this.error.set(error),
      });
    }
  }

  private request(): CodeListValueRequest {
    const raw = this.form.getRawValue();
    const onTheMap = this.onTheMap();
    return {
      description: raw.description.trim(),
      descriptionEl: raw.descriptionEl.trim() || null,
      icon: this.hasIcon() ? raw.icon || null : null,
      mapX: onTheMap ? raw.mapX : null,
      mapY: onTheMap ? raw.mapY : null,
      groupId: this.groupList() ? raw.groupId : null,
    };
  }

  private replace(saved: CodeListValueAdmin): void {
    this.values.update((values) => values.map((value) => (value.id === saved.id ? saved : value)));
  }

  private changeCount(code: string, step: number): void {
    this.lists.update((lists) => lists.map((list) => (list.code === code ? { ...list, values: list.values + step } : list)));
  }

  private run<T>(request: Observable<T>, done: (result: T) => void): void {
    this.working.set(true);
    this.notice.set(null);
    this.error.set(null);
    request.subscribe({
      next: (result) => {
        this.working.set(false);
        done(result);
        if (this.lists().some((list) => list.groupList === this.selectedCode())) {
          this.loadSubGroups();
        }
      },
      error: (error: unknown) => {
        this.working.set(false);
        this.error.set(error);
        this.loadValues();
      },
    });
  }
}
