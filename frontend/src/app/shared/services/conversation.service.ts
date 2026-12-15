import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { environment } from '../../../environments/environment';
import { ChatMessage, Conversation } from '../interfaces/conversation';

@Injectable({ providedIn: 'root' })
export class ConversationService {
  private readonly http = inject(HttpClient);
  private readonly apiUrl = `${environment.apiUrl}/conversations`;

  // Μόνο ο recruiter, από την αίτηση· αν υπάρχει ήδη, την ίδια.
  start(applicationUuid: string): Observable<Conversation> {
    return this.http.post<Conversation>(this.apiUrl, { applicationUuid });
  }

  list(): Observable<Conversation[]> {
    return this.http.get<Conversation[]>(this.apiUrl);
  }

  get(uuid: string): Observable<Conversation> {
    return this.http.get<Conversation>(`${this.apiUrl}/${uuid}`);
  }

  unread(): Observable<number> {
    return this.http.get<{ count: number }>(`${this.apiUrl}/unread`).pipe(map((response) => response.count));
  }

  // Τα πιο πρόσφατα, ή όσα είναι πριν από το before· πάντα από το παλιότερο στο νεότερο.
  messages(uuid: string, before?: number): Observable<ChatMessage[]> {
    let params = new HttpParams();
    if (before) {
      params = params.set('before', before);
    }
    return this.http.get<ChatMessage[]>(`${this.apiUrl}/${uuid}/messages`, { params });
  }

  send(uuid: string, body: string, file: File | null): Observable<ChatMessage> {
    const form = new FormData();
    if (body.trim()) {
      form.append('body', body);
    }
    if (file) {
      form.append('file', file, file.name);
    }
    return this.http.post<ChatMessage>(`${this.apiUrl}/${uuid}/messages`, form);
  }

  file(uuid: string, messageId: number): Observable<Blob> {
    return this.http.get(`${this.apiUrl}/${uuid}/messages/${messageId}/file`, { responseType: 'blob' });
  }

  markRead(uuid: string): Observable<void> {
    return this.http.post<void>(`${this.apiUrl}/${uuid}/read`, null);
  }

  mute(uuid: string, muted: boolean): Observable<Conversation> {
    return this.http.put<Conversation>(`${this.apiUrl}/${uuid}/mute`, { muted });
  }

  // Μόνο για τον χρήστη· όταν τη διαγράψουν και οι δύο, σβήνεται.
  remove(uuid: string): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/${uuid}`);
  }
}
