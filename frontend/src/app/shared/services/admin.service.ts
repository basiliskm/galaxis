import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { environment } from '../../../environments/environment';
import { CodeList, CodeListValueAdmin, CodeListValueRequest } from '../interfaces/code-list';
import { Company } from '../interfaces/company';
import { Page } from '../interfaces/page';
import { Role, User } from '../interfaces/user';

export interface RecruiterRequest {
  username: string;
  email: string;
  password: string;
  firstname: string;
  lastname: string;
  companyId: number;
}

export interface CompanyRequest {
  name: string;
  vatNumber: string;
  cityId: number | null;
  description: string | null;
  website: string | null;
}

@Injectable({ providedIn: 'root' })
export class AdminService {
  private readonly http = inject(HttpClient);
  private readonly apiUrl = environment.apiUrl;

  getUsers(role: Role | null, page = 0, text = '', size = 20): Observable<Page<User>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (role) {
      params = params.set('role', role);
    }
    if (text) {
      params = params.set('q', text);
    }
    return this.http.get<Page<User>>(`${this.apiUrl}/users`, { params });
  }

  createRecruiter(request: RecruiterRequest): Observable<User> {
    return this.http.post<User>(`${this.apiUrl}/users/recruiters`, request);
  }

  setAdmin(uuid: string, admin: boolean): Observable<User> {
    const url = `${this.apiUrl}/users/${uuid}/admin`;
    return admin ? this.http.put<User>(url, null) : this.http.delete<User>(url);
  }

  setActive(uuid: string, active: boolean): Observable<User> {
    return this.http.put<User>(`${this.apiUrl}/users/${uuid}/${active ? 'activate' : 'deactivate'}`, null);
  }

  deleteUser(uuid: string): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/users/${uuid}`);
  }

  createCompany(request: CompanyRequest): Observable<Company> {
    return this.http.post<Company>(`${this.apiUrl}/companies`, request);
  }

  // λίστες τιμών

  getCodeLists(): Observable<CodeList[]> {
    return this.http.get<CodeList[]>(`${this.apiUrl}/code-lists`);
  }

  getCodeListValues(code: string): Observable<CodeListValueAdmin[]> {
    return this.http.get<CodeListValueAdmin[]>(`${this.apiUrl}/code-lists/${code}/values`);
  }

  addCodeListValue(code: string, request: CodeListValueRequest): Observable<CodeListValueAdmin> {
    return this.http.post<CodeListValueAdmin>(`${this.apiUrl}/code-lists/${code}/values`, request);
  }

  renameCodeListValue(code: string, id: number, request: CodeListValueRequest): Observable<CodeListValueAdmin> {
    return this.http.put<CodeListValueAdmin>(`${this.apiUrl}/code-lists/${code}/values/${id}`, request);
  }

  reorderCodeList(code: string, valueIds: number[]): Observable<CodeListValueAdmin[]> {
    return this.http.put<CodeListValueAdmin[]>(`${this.apiUrl}/code-lists/${code}/order`, { valueIds });
  }

  setCodeListValueActive(code: string, id: number, active: boolean): Observable<CodeListValueAdmin> {
    return this.http.put<CodeListValueAdmin>(
      `${this.apiUrl}/code-lists/${code}/values/${id}/${active ? 'activate' : 'deactivate'}`,
      null,
    );
  }

  deleteCodeListValue(code: string, id: number): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/code-lists/${code}/values/${id}`);
  }
}
