import { Component, inject, input, signal } from '@angular/core';

import { AuthService } from '../../core/auth/auth.service';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { MessageKey } from '../../core/i18n/messages.en';
import { OAuthProvider } from '../../shared/interfaces/user';
import { keepEmployer, keepReturnUrl } from '../../shared/oauth';

const LABELS: Record<OAuthProvider, MessageKey> = { google: 'oauth.google', github: 'oauth.github' };

// «Συνέχεια με Google / GitHub», στο login και στην εγγραφή. Δείχνει μόνο όσους πάροχους έχει ανοιχτούς
// το backend· χωρίς κανέναν δεν δείχνει τίποτα. Το κουμπί είναι απλός σύνδεσμος: ο browser πάει στο
// backend, και από εκεί στον πάροχο.
@Component({
  selector: 'app-oauth-buttons',
  imports: [TranslatePipe],
  templateUrl: './oauth-buttons.html',
  styleUrl: './oauth-buttons.css',
})
export class OAuthButtons {
  private readonly auth = inject(AuthService);

  // Πού γυρίζει ο χρήστης μετά το login (το returnUrl της οθόνης login).
  readonly returnUrl = input<string | null>(null);
  readonly asEmployer = input(false);

  readonly providers = signal<OAuthProvider[]>([]);

  constructor() {
    this.auth.providers().subscribe({
      next: (providers) => this.providers.set(providers.filter((provider) => provider in LABELS)),
      error: () => this.providers.set([]),
    });
  }

  url(provider: OAuthProvider): string {
    return this.auth.providerUrl(provider);
  }

  label(provider: OAuthProvider): MessageKey {
    return LABELS[provider];
  }

  remember(): void {
    keepReturnUrl(this.returnUrl());
    keepEmployer(this.asEmployer());
  }
}
