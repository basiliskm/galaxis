import { TestBed } from '@angular/core/testing';

import { I18nService } from '../../core/i18n/i18n.service';
import { Loader } from './loader';

describe('Loader', () => {
  function render(inputs: Record<string, unknown> = {}) {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [Loader] });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(Loader);
    Object.entries(inputs).forEach(([name, value]) => fixture.componentRef.setInput(name, value));
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the radar and says what is loading', () => {
    const element = render({ label: 'loader.searching' });

    expect(element.querySelector('[role="status"]')?.textContent).toContain('Searching for jobs…');
    expect(element.querySelector('svg.radar')).toBeTruthy();
    expect(element.querySelectorAll('.blip')).toHaveLength(3);
  });

  it('draws a skeleton row for each row asked, and still names the loading for screen readers', () => {
    const element = render({ kind: 'skeleton', rows: 4 });

    expect(element.querySelectorAll('.skeleton-row')).toHaveLength(4);
    expect(element.querySelector('.radar')).toBeNull();
    expect(element.querySelector('.visually-hidden')?.textContent).toBe('Loading…');
  });
});
