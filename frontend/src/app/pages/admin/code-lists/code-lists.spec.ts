import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { I18nService } from '../../../core/i18n/i18n.service';
import { CodeList, CodeListValueAdmin } from '../../../shared/interfaces/code-list';
import { AdminService } from '../../../shared/services/admin.service';
import { CodeLists } from './code-lists';

const LISTS: CodeList[] = [
  { code: 'APP_ROLES', description: 'Application roles', editable: false, groupList: null, values: 3 },
  { code: 'CITY', description: 'Cities', editable: true, groupList: null, values: 3 },
  { code: 'JOB_CATEGORY', description: 'Job categories', editable: true, groupList: null, values: 11 },
  { code: 'TECHNOLOGY', description: 'Technologies', editable: true, groupList: 'TECH_GROUP', values: 1 },
];
const NONE = { descriptionEl: null, icon: null, mapX: null, mapY: null, groupId: null };
const CITIES: CodeListValueAdmin[] = [
  { id: 1, ucode: 'CITY_ATHENS', description: 'Athens', descriptionEl: 'Αθήνα', icon: null, mapX: 272, mapY: 272, groupId: null, displayOrder: 10, active: true, uses: 4 },
  { id: 2, ucode: 'CITY_PATRAS', description: 'Patras', descriptionEl: 'Πάτρα', icon: null, mapX: 150, mapY: 252, groupId: null, displayOrder: 20, active: true, uses: 0 },
  { id: 3, ucode: 'CITY_VOLOS', description: 'Volos', ...NONE, displayOrder: 30, active: false, uses: 0 },
];
const ROLES: CodeListValueAdmin[] = [
  { id: 9, ucode: 'ROLE_ADMIN', description: 'Administrator', ...NONE, displayOrder: 10, active: true, uses: 1 },
];
const GROUPS: CodeListValueAdmin[] = [
  { id: 60, ucode: 'TG_LANGUAGE', description: 'Languages', ...NONE, displayOrder: 10, active: true, uses: 1 },
  { id: 61, ucode: 'TG_TOOL', description: 'Tools', ...NONE, displayOrder: 20, active: false, uses: 0 },
];
const TECHNOLOGIES: CodeListValueAdmin[] = [
  { id: 70, ucode: 'TECH_JAVA', description: 'Java', ...NONE, groupId: 60, displayOrder: 10, active: true, uses: 0 },
  { id: 71, ucode: 'TECH_DOCKER', description: 'Docker', ...NONE, groupId: 61, displayOrder: 20, active: true, uses: 0 },
  { id: 72, ucode: 'TECH_KOTLIN', description: 'Kotlin', ...NONE, groupId: 60, displayOrder: 30, active: true, uses: 0 },
];
const CATEGORIES: CodeListValueAdmin[] = [
  { id: 21, ucode: 'CAT_BACKEND', description: 'Backend', ...NONE, icon: 'server', displayOrder: 10, active: true, uses: 2 },
];

describe('CodeLists', () => {
  function render(values: CodeListValueAdmin[] = CITIES) {
    localStorage.clear();
    TestBed.resetTestingModule();
    const admin = {
      getCodeLists: vi.fn(() => of(LISTS)),
      getCodeListValues: vi.fn((code: string) =>
        of(
          ({ APP_ROLES: ROLES, JOB_CATEGORY: CATEGORIES, TECH_GROUP: GROUPS, TECHNOLOGY: TECHNOLOGIES } as Record<string, CodeListValueAdmin[]>)[
            code
          ] ?? values,
        ),
      ),
      addCodeListValue: vi.fn(() =>
        of({ id: 4, ucode: 'CITY_CHANIA', description: 'Chania', ...NONE, displayOrder: 40, active: true, uses: 0 }),
      ),
      renameCodeListValue: vi.fn((code: string, id: number, request: object) =>
        of({ ...[...values, ...CATEGORIES].find((v) => v.id === id)!, ...request }),
      ),
      reorderCodeList: vi.fn((code: string, ids: number[]) => of(ids.map((id) => values.find((v) => v.id === id)!))),
      setCodeListValueActive: vi.fn((code: string, id: number, active: boolean) =>
        of({ ...values.find((v) => v.id === id)!, active }),
      ),
      deleteCodeListValue: vi.fn(() => of(undefined)),
    };
    TestBed.configureTestingModule({ imports: [CodeLists], providers: [{ provide: AdminService, useValue: admin }] });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(CodeLists);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    const row = (name: string) => [...element.querySelectorAll('tbody tr')].find((tr) => tr.textContent?.includes(name))!;
    const button = (tr: Element, text: string) =>
      [...tr.querySelectorAll<HTMLButtonElement>('button')].find(
        (b) => (b.getAttribute('aria-label') ?? b.textContent?.trim()) === text,
      );
    return { fixture, page: fixture.componentInstance, admin, element, row, button };
  }

  it('lists the editable lists first and opens the first one', () => {
    const { element, admin } = render();

    const names = () =>
      [...element.querySelectorAll('.list-group-item:not(.sub-item)')].map((item) => item.textContent?.replace(/\d+/g, '').trim());
    expect(names()).toEqual(['Cities', 'Specialties', 'Technologies']);
    expect(admin.getCodeListValues).toHaveBeenCalledWith('CITY');
    expect(element.querySelector('.list-group-item.active')?.textContent).toContain('Cities');
  });

  it('keeps the locked lists apart, shown only when the admin asks', () => {
    const { fixture, page, element } = render();
    const toggle = element.querySelector<HTMLButtonElement>('.locked-toggle')!;
    expect(toggle.textContent).toContain('Locked lists (1)');
    expect(element.querySelector('.locked-group')).toBeNull();

    toggle.click();
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    const roles = element.querySelector<HTMLButtonElement>('.locked-group .list-group-item')!;
    expect(roles.textContent).toContain('Roles');

    roles.click();
    fixture.detectChanges();
    expect(page.selectedCode()).toBe('APP_ROLES');

    // Κλείνουν ενώ βλέπεις μία: πας στην πρώτη λίστα που αλλάζει.
    toggle.click();
    fixture.detectChanges();
    expect(element.querySelector('.locked-group')).toBeNull();
    expect(page.selectedCode()).toBe('CITY');
  });

  it('shows a list that the code depends on without any action', () => {
    const { fixture, page, element } = render();

    page.select('APP_ROLES');
    fixture.detectChanges();

    expect(element.querySelector('tbody')?.textContent).toContain('Administrator');
    expect(element.querySelector('tbody button')).toBeNull();
    expect(element.querySelector('.add-form')).toBeNull();
  });

  it('offers no delete for a value in use, only deactivation', () => {
    const { row, button } = render();

    expect(row('Athens').textContent).toContain('4 records');
    expect(button(row('Athens'), 'Delete')).toBeUndefined();
    expect(button(row('Athens'), 'Deactivate')!.title).toBe(
      'Deactivate: the forms stop offering it, and the records that use it keep it.',
    );
    expect(button(row('Patras'), 'Delete')).toBeDefined();
    expect(row('Volos').textContent).toContain('Inactive');
    expect(button(row('Volos'), 'Activate')).toBeDefined();
  });

  it('deletes an unused value after a confirmation', () => {
    const { fixture, admin, element, row, button } = render();

    button(row('Patras'), 'Delete')!.click();
    fixture.detectChanges();
    expect(admin.deleteCodeListValue).not.toHaveBeenCalled();
    expect(row('Patras').textContent).toContain('Delete permanently?');

    button(row('Patras'), 'Yes, delete')!.click();
    fixture.detectChanges();

    expect(admin.deleteCodeListValue).toHaveBeenCalledWith('CITY', 2);
    expect(element.querySelector('tbody')?.textContent).not.toContain('Patras');
    expect(element.querySelector('.alert-success')?.textContent).toContain('Patras was deleted');
    expect(element.querySelector('.list-group-item.active')?.textContent).toContain('2');
  });

  it('deactivates a value and keeps the last active one', () => {
    const { fixture, admin, row, button } = render();

    button(row('Patras'), 'Deactivate')!.click();
    fixture.detectChanges();

    expect(admin.setCodeListValueActive).toHaveBeenCalledWith('CITY', 2, false);
    expect(row('Patras').textContent).toContain('Inactive');
    expect(button(row('Athens'), 'Deactivate')!.disabled).toBe(true);
  });

  it('a technology needs a group, chosen among the active groups', () => {
    const { fixture, page, admin, element } = render();
    page.select('TECHNOLOGY');
    fixture.detectChanges();

    expect(admin.getCodeListValues).toHaveBeenCalledWith('TECH_GROUP');
    expect(element.querySelector('tbody')?.textContent).toContain('Languages');
    const options = [...element.querySelectorAll<HTMLOptionElement>('#value-group option')].map((o) => o.textContent?.trim());
    expect(options).toContain('Languages');
    expect(options).not.toContain('Tools');

    page.form.patchValue({ description: 'Kotlin' });
    page.submit();
    expect(admin.addCodeListValue).not.toHaveBeenCalled();
    expect(page.groupMissing()).toBe(true);

    page.form.patchValue({ groupId: 60 });
    page.submit();
    expect(admin.addCodeListValue).toHaveBeenCalledWith('TECHNOLOGY', expect.objectContaining({ description: 'Kotlin', groupId: 60 }));
  });

  it('shows every group of the technologies as a submenu, with only its own values', () => {
    const { fixture, page, admin, element } = render();
    fixture.detectChanges();

    const subItems = () => [...element.querySelectorAll<HTMLButtonElement>('.sub-item')];
    const technologies = [...element.querySelectorAll<HTMLButtonElement>('.list-group-item:not(.sub-item)')]
      .find((b) => b.textContent?.includes('Technologies'))!;
    // Το υπομενού είναι κλειστό, ώσπου να πατηθεί η λίστα.
    expect(subItems()).toHaveLength(0);
    expect(technologies.getAttribute('aria-expanded')).toBe('false');
    technologies.click();
    fixture.detectChanges();
    expect(technologies.getAttribute('aria-expanded')).toBe('true');
    expect(subItems().map((b) => b.textContent?.trim())).toEqual(['Languages', 'Tools']);

    subItems()[0].click();
    fixture.detectChanges();
    const rows = () => [...element.querySelectorAll('tbody tr')].map((r) => r.textContent);
    expect(rows().join()).toContain('Java');
    expect(rows().join()).toContain('Kotlin');
    expect(rows().join()).not.toContain('Docker');
    expect(page.form.controls.groupId.value).toBe(60);

    // Μέσα στην ομάδα, η Kotlin ανεβαίνει πάνω από τη Java, χωρίς να αγγίξει το Docker.
    page.move(TECHNOLOGIES[2], -1);
    expect(admin.reorderCodeList).toHaveBeenCalledWith('TECHNOLOGY', [72, 71, 70]);
  });

  it('adds a city with a trimmed name, a Greek name and a place on the map', () => {
    const { fixture, page, admin, element } = render();

    page.submit();
    expect(admin.addCodeListValue).not.toHaveBeenCalled();

    page.form.patchValue({ description: '  Chania ', descriptionEl: ' Χανιά ' });
    page.place({ x: 250, y: 330 });
    page.submit();
    fixture.detectChanges();

    expect(admin.addCodeListValue).toHaveBeenCalledWith('CITY', {
      description: 'Chania',
      descriptionEl: 'Χανιά',
      icon: null,
      mapX: 250,
      mapY: 330,
      groupId: null,
    });
    expect(element.querySelector('tbody')?.textContent).toContain('Chania');
    expect(element.querySelector('tbody')?.textContent).not.toContain('CITY_');
  });

  it('moves a value one place down with the whole new order', () => {
    const { fixture, page, admin, element } = render();

    page.move(CITIES[0], 1);
    fixture.detectChanges();

    expect(admin.reorderCodeList).toHaveBeenCalledWith('CITY', [2, 1, 3]);
    expect(element.querySelectorAll('tbody tr')[0].textContent).toContain('Patras');
  });

  it('explains a refusal of the server in the language of the screen', () => {
    const { fixture, admin, element, row, button } = render();
    admin.deleteCodeListValue.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 409, error: { code: 'CodeListValueInvalidState', description: '' } })),
    );

    button(row('Patras'), 'Delete')!.click();
    fixture.detectChanges();
    button(row('Patras'), 'Yes, delete')!.click();
    fixture.detectChanges();

    expect(element.querySelector('.alert-danger')?.textContent).toContain('This value is used, so it cannot be deleted');
    // CITY, οι ομάδες του υπομενού (TECH_GROUP), και ξανά CITY μετά την άρνηση.
    expect(admin.getCodeListValues).toHaveBeenCalledTimes(3);
  });

  it('shows the Greek name of a city and places the city with a click on the map', () => {
    const { fixture, page, element } = render();

    expect(element.querySelector('thead')?.textContent).toContain('Name (ENG)');
    expect(element.querySelector('thead')?.textContent).toContain('Name (GR)');
    expect(element.querySelector('tbody')?.textContent).toContain('Αθήνα');
    expect(element.querySelector('.icons')).toBeNull();

    const svg = element.querySelector<SVGSVGElement>('app-city-map-picker svg')!;
    svg.getBoundingClientRect = () => ({ left: 0, top: 0, width: 200, height: 170 }) as DOMRect;
    svg.dispatchEvent(new MouseEvent('click', { clientX: 100, clientY: 85, bubbles: true }));
    fixture.detectChanges();

    expect(page.form.getRawValue()).toMatchObject({ mapX: 200, mapY: 170, groupId: null });
    expect(element.querySelector('app-city-map-picker .here')).toBeTruthy();
    // Οι άλλες πόλεις φαίνονται αχνά, για προσανατολισμό.
    expect(element.querySelectorAll('app-city-map-picker .mark')).toHaveLength(2);
  });

  it('changes the icon of a specialty, and sends no map or Greek name for it', () => {
    const { fixture, page, admin, element, row, button } = render();
    page.select('JOB_CATEGORY');
    fixture.detectChanges();
    expect(element.querySelector('app-city-map-picker')).toBeNull();

    button(row('Backend'), 'Edit')!.click();
    fixture.detectChanges();
    expect(element.querySelector('.add-form h3')?.textContent).toContain('Change a value');
    const toggle = element.querySelector<HTMLButtonElement>('.icon-toggle')!;
    expect(toggle.textContent).toContain('Server');
    expect(element.querySelector('.icon-panel')).toBeNull();

    toggle.click();
    fixture.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect(element.querySelectorAll('.icon-choice')).toHaveLength(22);
    expect(element.querySelector('.icon-choice[aria-pressed="true"]')?.getAttribute('aria-label')).toBe('Server');

    element.querySelector<HTMLButtonElement>('.icon-choice[aria-label="Gamepad"]')!.click();
    fixture.detectChanges();
    expect(element.querySelector('.icon-panel')).toBeNull();
    expect(toggle.textContent).toContain('Gamepad');
    page.submit();
    fixture.detectChanges();

    expect(admin.renameCodeListValue).toHaveBeenCalledWith('JOB_CATEGORY', 21, {
      description: 'Backend',
      descriptionEl: null,
      icon: 'gamepad',
      mapX: null,
      mapY: null, groupId: null,
    });
    expect(element.querySelector('.add-form h3')?.textContent).toContain('New value');
  });

  it('closes the icon picker with Escape and with a click outside it', () => {
    const { fixture, page, element, row, button } = render();
    page.select('JOB_CATEGORY');
    fixture.detectChanges();
    button(row('Backend'), 'Edit')!.click();
    fixture.detectChanges();
    const toggle = element.querySelector<HTMLButtonElement>('.icon-toggle')!;

    toggle.click();
    fixture.detectChanges();
    element.querySelector('.icon-picker')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(element.querySelector('.icon-panel')).toBeNull();

    toggle.click();
    fixture.detectChanges();
    document.body.click();
    fixture.detectChanges();
    expect(element.querySelector('.icon-panel')).toBeNull();
    expect(page.form.controls.icon.value).toBe('server');
  });

  it('gives every list both names, and sends the Greek one too', () => {
    const { fixture, page, admin, element } = render();
    page.select('JOB_CATEGORY');
    fixture.detectChanges();
    expect(element.querySelector('#value-name-el')).toBeTruthy();

    page.form.patchValue({ description: 'Robotics', descriptionEl: 'Ρομποτική' });
    page.submit();

    expect(admin.addCodeListValue).toHaveBeenCalledWith('JOB_CATEGORY', expect.objectContaining({
      description: 'Robotics',
      descriptionEl: 'Ρομποτική',
    }));
  });
});
