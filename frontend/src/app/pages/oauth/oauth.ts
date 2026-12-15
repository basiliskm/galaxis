import { Component, computed, inject, signal } from '@angular/core';
import { Location } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { Loader } from '../../components/loader/loader';
import { AuthService } from '../../core/auth/auth.service';
import { apiErrorMessage } from '../../core/http/api-error';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/messages.en';
import { OAuthProvider } from '../../shared/interfaces/user';
import { keepSignup, providerName, takeEmployer, takeReturnUrl } from '../../shared/oauth';

// Η επιστροφή από το Google / GitHub (docs/02 §23). Το backend φέρνει εδώ τον browser με #ticket=… ή
// #error=…: το εισιτήριο ανταλλάσσεται αμέσως· ο νέος υποψήφιος μπαίνει κατευθείαν, ο εργοδότης πάει στη φόρμα.
@Component({
  selector: 'app-oauth',
  imports: [RouterLink, TranslatePipe, Loader],
  template: `
    <div class="row justify-content-center">
      <div class="col-sm-10 col-md-7 col-lg-5">
        @if (message(); as text) {
          <div class="alert alert-danger" role="alert">{{ text }}</div>
          <div class="d-flex flex-wrap gap-2">
            @if (retry(); as provider) {
              <a class="btn btn-gx" [href]="retryUrl(provider)">{{ 'oauth.retry' | t: { provider: name(provider) } }}</a>
            }
            <a class="btn" [class.btn-gx]="!retry()" [class.btn-outline-gx]="retry()" routerLink="/login">
              {{ 'oauth.backToLogin' | t }}
            </a>
          </div>
        } @else {
          <app-loader class="mt-5" label="oauth.signingIn" />
        }
      </div>
    </div>
  `,
})
export class OAuthLanding {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nService);

  private readonly problem = signal<MessageKey | null>(null);
  private readonly error = signal<unknown>(null);
  // Ο πάροχος μιας επιστροφής που απέτυχε: το ίδιο κουμπί ξανά, με το returnUrl της αρχικής προσπάθειας.
  readonly retry = signal<OAuthProvider | null>(null);
  readonly message = computed(() => {
    const problem = this.problem();
    return problem ? this.i18n.t(problem) : this.error() ? apiErrorMessage(this.error(), this.i18n) : null;
  });

  constructor() {
    const params = new URLSearchParams(inject(ActivatedRoute).snapshot.fragment ?? '');
    // Το εισιτήριο δεν μένει στη γραμμή διευθύνσεων ούτε στο ιστορικό.
    inject(Location).replaceState('/oauth');
    const ticket = params.get('ticket');
    if (!ticket) {
      this.problem.set(params.get('error') === 'email' ? 'oauth.noEmail' : 'oauth.failed');
      const provider = params.get('provider');
      if (params.get('error') !== 'email' && (provider === 'google' || provider === 'github')) {
        this.retry.set(provider);
      }
      return;
    }
    const employer = takeEmployer();
    this.auth.exchangeOAuthTicket(ticket, employer, this.i18n.lang()).subscribe({
      next: (result) => {
        if (result.signup) {
          keepSignup(result.signup);
          void this.router.navigate(['/register'], {
            replaceUrl: true,
            queryParams: employer ? { type: 'employer' } : {},
          });
        } else {
          void this.router.navigateByUrl(takeReturnUrl(), { replaceUrl: true });
        }
      },
      error: (error: unknown) => this.error.set(error),
    });
  }

  retryUrl(provider: OAuthProvider): string {
    return this.auth.providerUrl(provider);
  }

  name(provider: OAuthProvider): string {
    return providerName(provider);
  }
}
