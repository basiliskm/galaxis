import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { TranslatePipe } from '../../core/i18n/i18n.pipes';
import { AccountMenu } from '../account-menu/account-menu';
import { BrandLogo } from '../brand-logo/brand-logo';
import { LanguageMenu } from '../language-menu/language-menu';
import { NotificationMenu } from '../notification-menu/notification-menu';
import { ThemeToggle } from '../theme-toggle/theme-toggle';

@Component({
  selector: 'app-navbar',
  imports: [RouterLink, RouterLinkActive, TranslatePipe, AccountMenu, BrandLogo, LanguageMenu, NotificationMenu,
    ThemeToggle],
  templateUrl: './navbar.html',
  styleUrl: './navbar.css',
})
export class Navbar {
  protected readonly auth = inject(AuthService);
}
