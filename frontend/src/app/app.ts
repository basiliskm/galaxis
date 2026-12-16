import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { ChatDock } from './components/chat-dock/chat-dock';
import { Navbar } from './components/navbar/navbar';
import { AuthService } from './core/auth/auth.service';
import { ChatEventsService } from './core/chat/chat-events.service';
import { LanguageSyncService } from './core/i18n/language-sync.service';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, Navbar, ChatDock],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
export class App {
  constructor() {
    inject(AuthService).refreshUser();
    inject(ChatEventsService).start();
    inject(LanguageSyncService).start();
  }
}
