import { Component, input } from '@angular/core';

import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { MessageKey } from '../../core/i18n/messages.en';

// Η φόρτωση του GalAxis: ένα ραντάρ που «ψάχνει» (σελίδες), ή σκελετός στη θέση μιας λίστας.
// Με «λιγότερη κίνηση» στο σύστημα, το ραντάρ μένει ακίνητο και ο σκελετός δεν λάμπει.
@Component({
  selector: 'app-loader',
  imports: [TranslatePipe],
  templateUrl: './loader.html',
  styleUrl: './loader.css',
})
export class Loader {
  readonly label = input<MessageKey>('common.loading');
  readonly kind = input<'radar' | 'skeleton'>('radar');
  // Πόσες γραμμές δείχνει ο σκελετός.
  readonly rows = input(3);

  protected rowList(): number[] {
    return Array.from({ length: this.rows() }, (_, i) => i);
  }
}
