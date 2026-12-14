import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { environment } from '../../../environments/environment';
import { Job, JobFilters, JobForm } from '../interfaces/job';
import { Page } from '../interfaces/page';

@Injectable({ providedIn: 'root' })
export class JobService {
  private readonly http = inject(HttpClient);
  private readonly apiUrl = `${environment.apiUrl}/jobs`;

  getJobs(filters: JobFilters, page = 0, size = 12, sort?: string): Observable<Page<Job>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (sort) {
      params = params.set('sort', sort);
    }
    for (const [name, value] of Object.entries(filters)) {
      for (const one of [value].flat()) {
        if (one !== undefined && one !== null && one !== '' && one !== false) {
          params = params.append(name, String(one));
        }
      }
    }
    return this.http.get<Page<Job>>(this.apiUrl, { params });
  }

  getJob(uuid: string): Observable<Job> {
    return this.http.get<Job>(`${this.apiUrl}/${uuid}`);
  }

  // recruiter της εταιρείας

  create(form: JobForm): Observable<Job> {
    return this.http.post<Job>(this.apiUrl, form);
  }

  update(uuid: string, form: JobForm): Observable<Job> {
    return this.http.put<Job>(`${this.apiUrl}/${uuid}`, form);
  }

  publish(uuid: string): Observable<Job> {
    return this.http.post<Job>(`${this.apiUrl}/${uuid}/publish`, null);
  }

  close(uuid: string): Observable<Job> {
    return this.http.post<Job>(`${this.apiUrl}/${uuid}/close`, null);
  }

  delete(uuid: string): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/${uuid}`);
  }
}
