import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { Busy } from './busy';

@Component({
  imports: [Busy],
  template: `<button type="submit" [disabled]="saving()" [gxBusy]="saving()">Save</button>`,
})
class Host {
  readonly saving = signal(false);
}

describe('Busy', () => {
  it('shows the comet and aria-busy only while the button waits', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const button = (fixture.nativeElement as HTMLElement).querySelector('button')!;
    expect(button.classList).not.toContain('gx-busy');
    expect(button.hasAttribute('aria-busy')).toBe(false);

    fixture.componentInstance.saving.set(true);
    fixture.detectChanges();
    expect(button.classList).toContain('gx-busy');
    expect(button.getAttribute('aria-busy')).toBe('true');
  });
});
