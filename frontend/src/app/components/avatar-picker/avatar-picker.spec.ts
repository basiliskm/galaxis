import { DialogRef } from '@angular/cdk/dialog';
import { TestBed } from '@angular/core/testing';

import { I18nService } from '../../core/i18n/i18n.service';
import { AVATARS } from '../../shared/avatars';
import { AvatarPicker } from './avatar-picker';

describe('AvatarPicker', () => {
  function render() {
    const close = vi.fn();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [AvatarPicker], providers: [{ provide: DialogRef, useValue: { close } }] });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(AvatarPicker);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    const options = () => Array.from(element.querySelectorAll<HTMLButtonElement>('.avatar-option'));
    const choose = () => element.querySelector<HTMLButtonElement>('.btn-gx')!;
    return { fixture, element, close, options, choose };
  }

  it('shows the 12 avatars, and nothing chosen yet', () => {
    const { options, choose } = render();

    expect(options()).toHaveLength(12);
    expect(options()[0].getAttribute('aria-label')).toBe('Avatar 1');
    expect(choose().disabled).toBe(true);
  });

  it('closes with the avatar that was selected', () => {
    const { fixture, options, choose, close } = render();

    options()[4].click();
    fixture.detectChanges();
    expect(options()[4].getAttribute('aria-checked')).toBe('true');
    choose().click();

    expect(close).toHaveBeenCalledWith(AVATARS[4]);
  });

  it('closes with nothing on cancel', () => {
    const { element, close } = render();

    element.querySelector<HTMLButtonElement>('.btn-outline-secondary')!.click();

    expect(close).toHaveBeenCalledWith();
  });
});
