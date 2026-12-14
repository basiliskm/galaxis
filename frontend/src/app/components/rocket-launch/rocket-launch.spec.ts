import { TestBed } from '@angular/core/testing';

import { I18nService } from '../../core/i18n/i18n.service';
import { RocketLaunch } from './rocket-launch';

describe('RocketLaunch', () => {
  afterEach(() => vi.useRealTimers());

  function render() {
    vi.useFakeTimers();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [RocketLaunch] });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(RocketLaunch);
    const done = vi.fn();
    fixture.componentInstance.done.subscribe(done);
    fixture.detectChanges();
    TestBed.tick();
    return { fixture, element: fixture.nativeElement as HTMLElement, done };
  }

  it('says the application was sent and lands once, when the flight ends', () => {
    const { element, done } = render();

    expect(element.querySelector('[role="status"]')?.textContent).toContain('Your application is on its way!');
    vi.advanceTimersByTime(RocketLaunch.FLIGHT_MS - 1);
    expect(done).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(done).toHaveBeenCalledTimes(1);
  });

  it('can be skipped with Continue or Escape, and still lands only once', () => {
    const { element, done } = render();

    element.querySelector<HTMLButtonElement>('.skip')!.click();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    vi.advanceTimersByTime(RocketLaunch.FLIGHT_MS);

    expect(done).toHaveBeenCalledTimes(1);
  });
});
