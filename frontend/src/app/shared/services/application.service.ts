import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { environment } from '../../../environments/environment';
import {
  ApplicationAction,
  ApplicationDetail,
  ApplicationStatus,
  ApplicationSummary,
  InterviewRequest,
  JobStats,
} from '../interfaces/application';
import { Page } from '../interfaces/page';

const ACTION_PATHS: Record<Exclude<ApplicationAction, 'SCHEDULE_INTERVIEW'>, string> = {
  SCREEN: 'screen',
  MAKE_OFFER: 'offer',
  REJECT: 'reject',
  ACCEPT_OFFER: 'accept-offer',
  DECLINE_OFFER: 'decline-offer',
  WITHDRAW: 'withdraw',
};

@Injectable({ providedIn: 'root' })
export class ApplicationService {
  private readonly http = inject(HttpClient);
  private readonly apiUrl = environment.apiUrl;

  // Χωρίς αρχείο ο server παίρνει το βιογραφικό του λογαριασμού.
  apply(jobUuid: string, cv: File | null, coverLetter: string): Observable<ApplicationDetail> {
    const form = new FormData();
    if (cv) {
      form.append('cv', cv, cv.name);
    }
    if (coverLetter.trim()) {
      form.append('coverLetter', coverLetter.trim());
    }
    return this.http.post<ApplicationDetail>(`${this.apiUrl}/jobs/${jobUuid}/applications`, form);
  }

  getMine(page = 0, size = 20): Observable<Page<ApplicationSummary>> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http.get<Page<ApplicationSummary>>(`${this.apiUrl}/applications/mine`, { params });
  }

  getForJob(jobUuid: string, status: ApplicationStatus | null, page = 0, size = 50): Observable<Page<ApplicationSummary>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (status) {
      params = params.set('status', status);
    }
    return this.http.get<Page<ApplicationSummary>>(`${this.apiUrl}/jobs/${jobUuid}/applications`, { params });
  }

  getStats(jobUuid: string): Observable<JobStats> {
    return this.http.get<JobStats>(`${this.apiUrl}/jobs/${jobUuid}/stats`);
  }

  get(uuid: string): Observable<ApplicationDetail> {
    return this.http.get<ApplicationDetail>(`${this.apiUrl}/applications/${uuid}`);
  }

  downloadCv(uuid: string): Observable<Blob> {
    return this.http.get(`${this.apiUrl}/applications/${uuid}/cv`, { responseType: 'blob' });
  }

  act(uuid: string, action: Exclude<ApplicationAction, 'SCHEDULE_INTERVIEW'>, comment: string | null): Observable<ApplicationDetail> {
    const body = comment?.trim() ? { comment: comment.trim() } : {};
    return this.http.post<ApplicationDetail>(`${this.apiUrl}/applications/${uuid}/${ACTION_PATHS[action]}`, body);
  }

  scheduleInterview(uuid: string, request: InterviewRequest): Observable<ApplicationDetail> {
    return this.http.post<ApplicationDetail>(`${this.apiUrl}/applications/${uuid}/interviews`, request);
  }
}
