import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18nService } from '../../core/i18n/i18n.service';
import { EMOJI_GROUPS, EmojiPicker } from './emoji-picker';

describe('EmojiPicker', () => {
  let fixture: ComponentFixture<EmojiPicker>;

  function render(lang: 'en' | 'el' = 'en'): HTMLElement {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [EmojiPicker] });
    TestBed.inject(I18nService).setLang(lang);
    fixture = TestBed.createComponent(EmojiPicker);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('opens the emoji, changes group and sends the one picked', () => {
    const host = render();
    const picked = vi.fn();
    fixture.componentInstance.picked.subscribe(picked);

    expect(host.querySelector('.emoji-panel')).toBeNull();
    host.querySelector<HTMLButtonElement>('.emoji-toggle')?.click();
    fixture.detectChanges();

    expect(host.querySelector('.emoji-toggle')?.getAttribute('aria-expanded')).toBe('true');
    expect(host.querySelectorAll('.emoji').length).toBe(EMOJI_GROUPS[0].emojis.length);

    host.querySelector<HTMLButtonElement>('.emoji-tab[aria-label="Work"]')?.click();
    fixture.detectChanges();
    host.querySelector<HTMLButtonElement>('.emoji')?.click();

    expect(picked).toHaveBeenCalledWith('💼');
    expect(host.querySelector('.emoji-panel')).not.toBeNull();
  });

  it('closes with Escape and with a click outside', () => {
    const host = render('el');
    host.querySelector<HTMLButtonElement>('.emoji-toggle')?.click();
    fixture.detectChanges();
    expect(host.querySelector('.emoji-tab')?.getAttribute('aria-label')).toBe('Φατσούλες');

    host.querySelector('.emoji-panel')?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(host.querySelector('.emoji-panel')).toBeNull();
    expect(document.activeElement).toBe(host.querySelector('.emoji-toggle'));

    host.querySelector<HTMLButtonElement>('.emoji-toggle')?.click();
    fixture.detectChanges();
    document.body.click();
    fixture.detectChanges();
    expect(host.querySelector('.emoji-panel')).toBeNull();
  });
});
