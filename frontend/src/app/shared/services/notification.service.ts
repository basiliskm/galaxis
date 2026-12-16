import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { environment } from '../../../environments/environment';
import { AppNotification } from '../interfaces/notification';
import { Page } from '../interfaces/page';

@Injectable({ providedIn: 'root' })
export class NotificationService {
  private readonly http = inject(HttpClient);
  private readonly apiUrl = `${environment.apiUrl}/notifications`;

  // Η νεότερη πρώτη.
  list(page = 0, size = 10, unreadOnly = false): Observable<Page<AppNotification>> {
    const params = new HttpParams().set('page', page).set('size', size).set('unread', unreadOnly);
    return this.http.get<Page<AppNotification>>(this.apiUrl, { params });
  }

  unread(): Observable<number> {
    return this.http.get<{ count: number }>(`${this.apiUrl}/unread`).pipe(map((response) => response.count));
  }

  markRead(uuid: string): Observable<AppNotification> {
    return this.http.post<AppNotification>(`${this.apiUrl}/${uuid}/read`, null);
  }

  markAllRead(): Observable<void> {
    return this.http.post<void>(`${this.apiUrl}/read`, null);
  }
}
