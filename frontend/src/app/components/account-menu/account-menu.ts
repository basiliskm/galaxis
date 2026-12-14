import { Component, ElementRef, computed, inject, signal, viewChild, viewChildren } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { profilePicture } from '../../shared/avatars';

@Component({
  selector: 'app-account-menu',
  imports: [RouterLink, TranslatePipe],
  templateUrl: './account-menu.html',
  styleUrl: './account-menu.css',
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(keydown.escape)': 'close(true)',
    '(focusout)': 'onFocusOut($event)',
  },
})
export class AccountMenu {
  protected readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly open = signal(false);
  protected readonly avatar = computed(() => {
    const user = this.auth.user();
    return user ? profilePicture(user) : null;
  });
  protected readonly initials = computed(() => {
    const user = this.auth.user();
    return user ? (user.firstname.charAt(0) + user.lastname.charAt(0)).toLocaleUpperCase() : '';
  });

  // Εργοδότης είναι ο Head of HR· ο απλός recruiter της εταιρείας λέγεται Υπεύθυνος Προσλήψεων.
  protected readonly roleKey = computed(() => {
    const user = this.auth.user();
    if (!user?.type) return 'role.ADMIN';
    return user.type === 'RECRUITER' && !user.company?.hr ? 'role.RECRUITER_MEMBER' : 'role.' + user.type;
  });

  private readonly button = viewChild.required<ElementRef<HTMLButtonElement>>('button');
  private readonly items = viewChildren<ElementRef<HTMLElement>>('item');

  toggle(): void {
    if (this.open()) {
      this.close(false);
    } else {
      this.show(0);
    }
  }

  logout(): void {
    this.open.set(false);
    this.auth.logout();
    void this.router.navigate(['/']);
  }

  close(focusButton: boolean): void {
    if (!this.open()) {
      return;
    }
    this.open.set(false);
    if (focusButton) {
      this.button().nativeElement.focus();
    }
  }

  onButtonKey(event: KeyboardEvent): void {
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault();
      this.show(event.key === 'ArrowDown' ? 0 : this.items().length - 1);
    }
  }

  onItemKey(event: KeyboardEvent, index: number): void {
    const last = this.items().length - 1;
    const next: Record<string, number> = {
      ArrowDown: index === last ? 0 : index + 1,
      ArrowUp: index === 0 ? last : index - 1,
      Home: 0,
      End: last,
    };
    if (event.key in next) {
      event.preventDefault();
      this.items()[next[event.key]]?.nativeElement.focus();
    }
  }

  onDocumentClick(event: MouseEvent): void {
    if (this.open() && !this.host.nativeElement.contains(event.target as Node)) {
      this.close(false);
    }
  }

  onFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (next && !this.host.nativeElement.contains(next)) {
      this.close(false);
    }
  }

  private show(index: number): void {
    this.open.set(true);
    setTimeout(() => this.items()[index]?.nativeElement.focus());
  }
}
