import { Dialog } from '@angular/cdk/dialog';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';

import { I18nService } from '../../core/i18n/i18n.service';
import { AvatarPicker } from '../avatar-picker/avatar-picker';
import { ImageUpload } from './image-upload';

describe('ImageUpload', () => {
  function render(image: string | null = null, kind: 'avatar' | 'logo' = 'logo') {
    const open = vi.fn(() => ({ closed: of(undefined) }));
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [ImageUpload], providers: [{ provide: Dialog, useValue: { open } }] });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(ImageUpload);
    fixture.componentRef.setInput('label', 'companyForm.logo');
    fixture.componentRef.setInput('image', image);
    fixture.componentRef.setInput('initial', 'O');
    fixture.componentRef.setInput('kind', kind);
    fixture.detectChanges();
    const chosen = vi.fn();
    const removed = vi.fn();
    fixture.componentInstance.chosen.subscribe(chosen);
    fixture.componentInstance.removed.subscribe(removed);
    return { fixture, element: fixture.nativeElement as HTMLElement, chosen, removed, open };
  }

  function choose(element: HTMLElement, file: File) {
    const field = element.querySelector('input[type="file"]') as HTMLInputElement;
    Object.defineProperty(field, 'files', { value: [file], configurable: true });
    field.dispatchEvent(new Event('change'));
  }

  it('shows the initial and an upload button until there is an image', () => {
    const { element } = render();

    expect(element.querySelector('.initial')?.textContent).toBe('O');
    expect(element.querySelector('button')?.textContent).toContain('Upload');
    expect(element.querySelectorAll('button')).toHaveLength(1);
  });

  it('offers the ready-made avatars only for a profile picture', () => {
    const { element, open, chosen } = render(null, 'avatar');
    const buttons = Array.from(element.querySelectorAll('button'));

    expect(buttons.map((button) => button.textContent?.trim())).toEqual(['uploadUpload', 'faceAvatar']);
    buttons[1].click();
    expect(open).toHaveBeenCalledWith(AvatarPicker, expect.objectContaining({ ariaLabelledBy: 'avatar-picker-title' }));
    // ακύρωση: τίποτα δεν ανεβαίνει
    expect(chosen).not.toHaveBeenCalled();
  });

  it('shows the image with change and remove', () => {
    const { element, removed } = render('a.png');

    expect(element.querySelector('img')?.getAttribute('src')).toContain('/images/a.png');
    const [change, remove] = Array.from(element.querySelectorAll('button'));
    expect(change.textContent).toContain('Change');
    remove.click();
    expect(removed).toHaveBeenCalled();
  });

  it('sends on an image and stops other files or large ones before the upload', () => {
    const { fixture, element, chosen } = render();

    choose(element, new File(['%PDF'], 'cv.pdf', { type: 'application/pdf' }));
    fixture.detectChanges();
    expect(element.querySelector('[role="alert"]')?.textContent).toContain('PNG, JPG or WebP only');

    choose(element, new File([new Uint8Array(2 * 1024 * 1024 + 1)], 'big.png', { type: 'image/png' }));
    fixture.detectChanges();
    expect(element.querySelector('[role="alert"]')?.textContent).toContain('2 MB');
    expect(chosen).not.toHaveBeenCalled();

    const image = new File([new Uint8Array(10)], 'logo.webp', { type: 'image/webp' });
    choose(element, image);
    fixture.detectChanges();
    expect(chosen).toHaveBeenCalledWith(image);
    expect(element.querySelector('[role="alert"]')).toBeNull();
  });
});
