import { Injectable, Injector, effect, inject, untracked } from '@angular/core';

import { AuthService } from '../auth/auth.service';
import { I18nService } from './i18n.service';

// Τα email (V34) φεύγουν στη γλώσσα του χρήστη: η οθόνη τη στέλνει μόνη της στο backend όταν συνδέεται κάποιος
// και κάθε φορά που την αλλάζει. Μία φορά ανά χρήστη και γλώσσα· ο admin δεν παίρνει email.
@Injectable({ providedIn: 'root' })
export class LanguageSyncService {
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly injector = inject(Injector);
  private sent: string | null = null;

  start(): void {
    effect(
      () => {
        const user = this.auth.user();
        const lang = this.i18n.lang();
        if (!user || (user.type !== 'CANDIDATE' && user.type !== 'RECRUITER')) {
          this.sent = null;
          return;
        }
        const key = `${user.uuid}:${lang}`;
        if (key === this.sent) {
          return;
        }
        this.sent = key;
        untracked(() =>
          this.auth.changePreferences({ language: lang }).subscribe({
            // ξαναδοκιμάζει στην επόμενη αλλαγή
            error: () => (this.sent = null),
          }),
        );
      },
      { injector: this.injector },
    );
  }
}
