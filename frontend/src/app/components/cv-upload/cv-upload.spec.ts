import { TestBed } from '@angular/core/testing';

import { I18nService } from '../../core/i18n/i18n.service';
import { CvUpload } from './cv-upload';

describe('CvUpload', () => {
  function render(fileName: string | null = null, sizeBytes: number | null = null, downloadable = true) {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [CvUpload] });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(CvUpload);
    fixture.componentRef.setInput('fileName', fileName);
    fixture.componentRef.setInput('sizeBytes', sizeBytes);
    fixture.componentRef.setInput('downloadable', downloadable);
    fixture.detectChanges();
    const chosen = vi.fn();
    const removed = vi.fn();
    fixture.componentInstance.chosen.subscribe(chosen);
    fixture.componentInstance.removed.subscribe(removed);
    return { fixture, element: fixture.nativeElement as HTMLElement, chosen, removed };
  }

  function choose(element: HTMLElement, file: File) {
    const field = element.querySelector('input[type="file"]') as HTMLInputElement;
    Object.defineProperty(field, 'files', { value: [file], configurable: true });
    field.dispatchEvent(new Event('change'));
  }

  const buttons = (element: HTMLElement) => [...element.querySelectorAll('button')].map((b) => b.textContent?.trim());

  it('offers an upload until there is a CV', () => {
    const { element } = render();

    expect(element.textContent).toContain('No CV yet');
    expect(buttons(element)).toEqual(['uploadUpload']);
  });

  it('shows the file with its size, and change, download and remove', () => {
    const { element, removed } = render('maria.pdf', 240 * 1024);

    expect(element.textContent).toContain('maria.pdf');
    expect(element.textContent).toContain('PDF · 240 KB');
    expect(buttons(element)).toEqual(['uploadChange', 'downloadDownload', 'deleteRemove']);
    (element.querySelectorAll('button')[2] as HTMLButtonElement).click();
    expect(removed).toHaveBeenCalled();
  });

  it('has no download for a file that is not uploaded yet', () => {
    const { element } = render('maria.pdf', 1024, false);

    expect(buttons(element)).toEqual(['uploadChange', 'deleteRemove']);
  });

  it('lets only a PDF of up to 5 MB through', () => {
    const { fixture, element, chosen } = render();

    choose(element, new File(['x'], 'cv.docx', { type: 'application/msword' }));
    fixture.detectChanges();
    expect(chosen).not.toHaveBeenCalled();
    expect(element.querySelector('[role="alert"]')?.textContent).toContain('The CV must be a PDF file.');

    const pdf = new File(['%PDF-1.7'], 'cv.pdf', { type: 'application/pdf' });
    choose(element, pdf);
    fixture.detectChanges();
    expect(chosen).toHaveBeenCalledWith(pdf);
    expect(element.querySelector('[role="alert"]')).toBeNull();
  });
});
