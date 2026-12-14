import { Directive, input } from '@angular/core';

// Κουμπί που περιμένει τον server: ένας μικρός κομήτης περνά κάτω από το κείμενο (.gx-busy στο styles.css).
@Directive({
  selector: '[gxBusy]',
  host: {
    '[class.gx-busy]': 'gxBusy()',
    '[attr.aria-busy]': 'gxBusy() || null',
  },
})
export class Busy {
  readonly gxBusy = input(false);
}
